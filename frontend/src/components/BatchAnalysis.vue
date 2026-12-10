<script setup lang="ts">
import { computed, onScopeDispose, ref } from 'vue'
import { request, HttpError } from '../api/http'
import { listImportRows } from '../services/imports'
import { useSessionStore } from '../stores/session'

interface Task { id: string; status: string; result: string | null; failure: string | null; model: string; configVersion: string }
interface SkillTag { term: string; label: string }
interface Entry { id: string; title: string; month: string; state: string; skills: string[]; tags?: SkillTag[]; family: string; model: string; error: string }
const props = defineProps<{ scope: string; batch: string; showReceipt?: boolean }>()
const emit = defineEmits<{ complete: [value: boolean]; finish: []; toggleReceipt: []; elapsed: [seconds: number] }>()
const session = useSessionStore()
const entries = ref<Entry[]>([])
const busy = ref(false)
const loaded = ref(false)
const error = ref('')
const ready = computed(() => loaded.value && entries.value.length > 0 && succeeded.value.length === entries.value.length)
let active = true
onScopeDispose(() => { active = false })
const succeeded = computed(() => entries.value.filter(row => row.state === '已完成'))
const heat = computed(() => {
  const counts = new Map<string, number>()
  for (const row of succeeded.value) for (const term of new Set(row.tags?.map(tag => tag.label) ?? row.skills)) counts.set(term, (counts.get(term) ?? 0) + 1)
  return [...counts].sort((a,b) => b[1] - a[1])
})
const families = computed(() => new Set(succeeded.value.map(row => row.family).filter(Boolean)).size)
const trend = computed(() => {
  const months = new Map<string, number>()
  for (const row of entries.value) if (row.month) months.set(row.month, (months.get(row.month) ?? 0) + 1)
  const keys = [...months.keys()].sort().slice(-3)
  if (keys.length < 3) return '数据不足（需要连续三个月的发布日期）'
  const serial = keys.map(key => Number(key.slice(0,4))*12 + Number(key.slice(5)))
  if (serial[2]-serial[0] !== 2) return '数据不足（月份不连续）'
  const values = keys.map(key => months.get(key)!)
  const estimate = Math.max(0, Math.round(values[2] + (values[2]-values[0])/2))
  return `按本批次最近三个月发布数（${values.join('、')}）线性外推，下月约 ${estimate} 条`
})
async function requestKey(publication: string, retryOf?: string) {
  const bytes = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(`import-analysis/${props.scope}/${props.batch}/${publication}${retryOf ? '/retry/' + retryOf : ''}`))
  const hex = Array.from(new Uint8Array(bytes).slice(0,16), v => v.toString(16).padStart(2,'0')).join('')
  return [hex.slice(0,8),hex.slice(8,12),hex.slice(12,16),hex.slice(16,20),hex.slice(20)].join('-')
}
function temporarilyUnavailable(cause: unknown) {
  return cause instanceof HttpError && (cause.kind === 'network' || [502, 503, 504].includes(cause.status ?? 0))
}
async function analyze(start: boolean, retryFailures = false) {
  let invoked = false
  const startedAt = performance.now()
  const token = session.accessToken
  if (!token || busy.value) return
  busy.value = true; loaded.value = false; error.value = ''; entries.value = []; emit('complete', false)
  const current = () => active && session.accessToken === token
  const url = `/scopes/${props.scope}/analysis-tasks` as const
  try {
    const seen = new Set<string>()
    for (let page = 1; current(); page++) {
      const rows = await listImportRows(props.scope,props.batch,{page,size:100},token)
      if (!current()) return
      for (const row of rows.items) {
        if (!row.publicationId || seen.has(row.publicationId)) continue
        seen.add(row.publicationId)
        entries.value.push({ id:row.publicationId, title:row.fields.jobTitle || `发布 ${row.publicationId}`, month:row.fields.publishedOn?.slice(0,7) ?? '',
          state:'待分析', skills:[], family:'', model:'', error:'' })
      }
      if (page*rows.size >= rows.total || !rows.items.length) break
    }
    for (const row of entries.value) {
      if (!current()) return
      let key = await requestKey(row.id)
      try {
        row.state = '查询中'
        const lookup = () => request<Task[]>(`${url}?requestId=${key}`, {accessToken:token})
        const existing = await lookup()
        if (!current()) return
        let task = existing?.[0]
        if (!task && (!start || retryFailures)) {
          row.state = '待分析'
          continue
        }
        // A failed attempt remains available until the user explicitly requests a retry.
        while (task?.status === 'FAILED' && current()) {
          key = await requestKey(row.id, task.id)
          const next = await lookup()
          if (!next?.length) {
            if (retryFailures) task = undefined
            break
          }
          task = next[0]
        }
        if (!current()) return
        if (!task) {
          row.state = '岗位标准化与技能抽取中'
          invoked = true
          try {
            task = await request<Task>(url,{method:'POST',accessToken:token,body:{publicationId:row.id,requestId:key,purpose:'batchImport'}})
          } catch (cause) {
            if (!temporarilyUnavailable(cause)) throw cause
            if (!current()) return
            row.state = '正在核对任务状态'
            task = (await lookup())?.[0]
          }
        }
        // The POST may finish after its HTTP response times out. Poll only the submitted request ID.
        const deadline = Date.now() + 215_000
        while (current() && task?.status === 'RUNNING' && Date.now() < deadline) {
          row.state = '分析中'
          await new Promise(resolve => setTimeout(resolve, 3000))
          if (!current()) return
          task = (await lookup())?.[0]
        }
        if (!current()) return
        if (!task) {
          row.state = '暂未查到任务'
          row.error = '可稍后查看分析结果'
          continue
        }
        row.model = `${task.model} · 配置版本 ${task.configVersion}`
        if (task.status === 'SUCCEEDED') {
          const summary = JSON.parse(task.result ?? '')
          if (typeof summary.jobFamily !== 'string' || !Array.isArray(summary.skills) || !summary.skills.every((v:unknown) => typeof v === 'string')) throw new Error('模型结果格式无效')
          if (summary.skillTags !== undefined) {
            if (!Array.isArray(summary.skillTags) || !summary.skillTags.every((tag: SkillTag | null) =>
              tag && typeof tag.label === 'string' && tag.label.trim() && summary.skills.includes(tag.term))) {
              throw new Error('模型返回的语义标签格式无效')
            }
            row.tags = summary.skillTags
          }
          row.family = summary.jobFamily; row.skills = summary.skills; row.state = '已完成'
        } else {
          row.state = task.status === 'FAILED' ? '失败' : '分析中'
          row.error = task.failure ?? ''
        }
      } catch (cause) {
        if (cause instanceof HttpError && cause.status === 401) throw cause
        if (!current()) return
        if (temporarilyUnavailable(cause)) {
          row.state = '任务状态待核对'
          row.error = '服务暂不可用，可稍后查看分析结果'
        } else {
          row.state = '失败'
          row.error = cause instanceof Error ? cause.message : '分析失败'
        }
      }
    }
    if (!current()) return
    if (invoked) emit('elapsed', (performance.now() - startedAt) / 1000)
    loaded.value = true
    emit('complete', entries.value.length > 0 && entries.value.every(row => row.state === '已完成'))
  } catch (cause) {
    if (cause instanceof HttpError && cause.status === 401) session.invalidateSession(token)
    error.value = cause instanceof Error ? cause.message : '加载失败'
  } finally { busy.value = false }
}
function exportResult() {
  const summary = { batch: props.batch, skills: Object.fromEntries(heat.value), trend: trend.value,
    publications: succeeded.value.map(({id,title,family,skills,tags}) => ({id,title,family,skills,tags})) }
  const url = URL.createObjectURL(new Blob([JSON.stringify(summary,null,2)], {type:'application/json'}))
  const link = document.createElement('a')
  link.href = url
  link.download = `批次-${props.batch}-分析结果.json`
  try { link.click() } finally { setTimeout(() => URL.revokeObjectURL(url),0) }
}
</script>

<template>
  <section class="batch-analysis">
    <div class="stage-title"><h2>自动分析结果预览</h2><span v-if="ready" class="badge good">分析完成</span></div>
    <p>使用已配置的大模型，从获准的岗位原文匹配技能语义标签。</p>
    <ul class="analysis-flow"><li v-for="label in ['岗位标准化','技能标签匹配','热度计算','趋势预测']" :key="label"><i class="ico" :data-i="ready?'clipboard-check':'clock-3'" />{{label}}</li></ul>
    <p v-if="error" role="alert" class="notice">{{error}}</p>
    <p v-if="busy" role="status">已完成 {{ succeeded.length }} / {{ entries.length }} 个岗位</p>
    <p v-if="loaded && !entries.length">本批次没有可分析的招聘发布。</p>
    <dl class="metrics"><div><dt>识别技能标签</dt><dd>{{loaded || entries.length ? heat.length : '—'}}</dd></div>
      <div><dt>本批次岗位</dt><dd>{{loaded || entries.length ? entries.length : '—'}}</dd></div>
      <div><dt>岗位类别</dt><dd>{{loaded || entries.length ? families : '—'}}</dd></div>
      <div><dt>分析成功</dt><dd class="positive">{{loaded || entries.length ? succeeded.length : '—'}}</dd></div></dl>
    <template v-if="entries.length">
      <div class="heat-panel"><h3>本批次技能热度</h3>
      <details class="analysis-details" :open="entries.some(row=>row.state==='失败')"><summary>查看岗位与标签匹配依据</summary>
        <article v-for="row in entries" :key="row.id"><strong>{{row.title}}</strong> · {{row.state}}
          <p v-if="row.state==='已完成'">{{row.family || '岗位类别依据不足'}} · {{row.skills.join('、') || '未识别到技能'}}</p>
          <ul v-if="row.tags?.length" class="tag-evidence"><li v-for="tag in row.tags" :key="tag.term">{{tag.term}} → {{tag.label}}</li></ul>
          <small>{{row.error || row.model}}</small></article>
      </details>
<div class="heat-grid">
        <div v-for="([term,count]) in heat" :key="term"><span>{{term}}<b>{{count}} 条</b></span><progress :value="count" :max="succeeded.length" :aria-label="term" /></div>
      </div><p v-if="!heat.length">暂无已识别的技能。</p></div>
      <p v-if="succeeded.some(row => row.tags === undefined)" class="aside-note">历史任务按已抽取的原词统计。</p>
      <p class="trend-note"><strong>趋势预测</strong>　{{trend}}</p>
    </template>
    <footer class="task-actions"><button v-if="ready" class="receipt-link" @click="emit('toggleReceipt')">{{showReceipt ? '收起校验结果' : '查看入库回执'}}</button><button v-else :disabled="busy" @click="analyze(false)">查看分析结果</button>
      <button v-if="entries.some(row=>row.state==='失败')" :disabled="busy" @click="analyze(true,true)">重试未完成分析</button>
      <button v-if="!ready" class="primary" :disabled="busy" @click="analyze(true)">开始自动分析</button>
      <template v-else><button @click="exportResult">导出结果</button><button class="primary" @click="emit('finish')">确认并完成导入</button></template>
    </footer>
  </section>
</template>
<style scoped src="../workspace/assets/icons.css"></style>
