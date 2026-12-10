<script setup lang="ts">
import { computed, onScopeDispose, ref, shallowRef, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import type { ImportBatchView } from '../api/types/imports'
import { HttpError } from '../api/http'
import { downloadImportTemplate } from '../services/imports'
import { useSessionStore } from '../stores/session'
import { importBatchStatusLabel } from './import-labels'
import ImportSteps from './ImportSteps.vue'

const props = defineProps<{
  step: number
  batch?: ImportBatchView
  total?: number
  records?: number
  elapsed?: number
  recent?: ImportBatchView[]
  recentError?: string
}>()
const session = useSessionStore()
const route = useRoute()
const list = computed(() => ({ name: 'import-batches', params: { scopeId: route.params.scopeId } }))
const upload = computed(() => ({ ...list.value, hash: '#upload-heading' }))
const templateMenu = ref<HTMLDetailsElement>()
const downloading = ref(false)
const templateError = shallowRef<unknown>()
let version = 0
onScopeDispose(() => { version++ })
watch([() => route.params.scopeId, () => session.accessToken], () => {
  version++
  templateError.value = undefined
  downloading.value = false
}, { flush: 'sync' })
async function download(format?: 'csv') {
  const token = session.accessToken
  if (!token || downloading.value) return
  const current = version
  downloading.value = true
  templateError.value = undefined
  if (templateMenu.value) templateMenu.value.open = false
  try {
    const blob = await downloadImportTemplate(String(route.params.scopeId), token, format)
    if (version !== current || session.accessToken !== token) return
    const a = document.createElement('a')
    a.download = 'import-template.' + (format ?? 'xlsx')
    a.href = URL.createObjectURL(blob)
    try { a.click() } finally { setTimeout(() => URL.revokeObjectURL(a.href), 0) }
  } catch (error) {
    if (error instanceof HttpError && error.status === 401) session.invalidateSession(token)
    if (current === version) templateError.value = error
  } finally {
    if (current === version) downloading.value = false
  }
}
const steps = ['上传文件', '字段映射', '数据校验', '自动分析', '完成']
const rules = [
  ['文件格式与编码', '支持 XLSX 工作簿和 UTF-8 编码的 CSV 文件。'],
  ['必填字段', '企业名称、岗位名称必填。来源渠道、取得时间、原始链接和出处选填。'],
  ['技能字段建议', '保留技能、工具与工程能力的原文，供模型匹配语义标签。'],
  ['数据合规', '仅上传获准使用的招聘数据，移除个人联系方式等敏感信息。'],
]
const cards = computed(() => [
  { label: '导入任务总数', value: props.total?.toLocaleString(), unit: '个', note: '当前授权范围内的导入任务', icon: 'upload-cloud' },
  { label: '本批处理记录', value: props.records?.toLocaleString(), unit: '条', note: props.batch?.fileName || '完成数据校验后统计', icon: 'database' },
  { label: '自动分析耗时', value: props.elapsed === undefined ? undefined : props.elapsed < 0.1 ? '<0.1' : props.elapsed.toLocaleString('zh-CN',{maximumFractionDigits:1}), unit: '秒', note: props.elapsed === undefined ? '发起模型分析后统计本次耗时' : '本次模型分析请求用时', icon: 'clock-3' },
])
</script>

<template>
  <div class="import-ui">
    <header class="import-head">
      <div><div class="eyebrow"><b>数据运营</b> 文件接入 → 字段映射 → 自动分析 → 进入看板</div>
        <h1 :aria-label="route.name === 'import-batches' ? '导入批次' : '批次详情'">数据导入与分析</h1>
        <p>上传招聘数据文件，校验字段与来源，使用 AI 匹配技能标签并查看岗位分析结果。</p></div>
      <div class="head-actions">
        <details ref="templateMenu" class="template-menu" @keydown.esc="templateMenu!.open = false">
          <summary class="ibtn"><i class="ico" data-i="download" />下载导入模板</summary>
          <div><button :disabled="downloading" @click="download()">下载 XLSX 模板</button><button :disabled="downloading" @click="download('csv')">下载 CSV 模板</button></div>
        </details>
        <RouterLink v-if="batch || route.name === 'import-batch'" class="ibtn primary" :to="upload"><i class="ico" data-i="upload-cloud" />新建导入</RouterLink>
        <label v-else class="ibtn primary" for="import-file"><i class="ico" data-i="upload-cloud" />选择文件</label>
      </div>
    </header>
    <p v-if="downloading" role="status">正在下载模板…</p>
    <div v-if="templateError" class="notice" role="alert">
      <strong>{{ templateError instanceof HttpError && templateError.status === 403 ? '权限不足，无法下载模板' : '模板下载失败' }}</strong>
      <p v-if="templateError instanceof Error && !(templateError instanceof HttpError && templateError.status === 403)">{{templateError.message}}</p>
      <p v-if="templateError instanceof HttpError && templateError.requestId">请求标识 {{ templateError.requestId }}</p>
    </div>
    <div class="import-stats">
      <article v-for="card in cards" :key="card.label"><div>{{card.label}}<i class="ico" :data-i="card.icon" /></div>
        <strong>{{ card.value ?? '—' }}</strong><small>{{card.unit}}</small><p>{{card.note}}</p></article>
    </div>
    <div class="import-columns">
      <section class="import-task" aria-label="招聘数据导入任务">
        <header class="task-head"><span class="task-icon"><i class="ico" data-i="upload-cloud" /></span><div>
          <h2>招聘数据导入任务 <small v-if="batch">批次 ID {{ batch.id }}</small></h2>
          <p>当前阶段 · {{ steps[step-1] }} <template v-if="batch"> · {{importBatchStatusLabel[batch.status]}}</template></p>
        </div></header>
        <ImportSteps :current="step" />
        <div class="task-body"><slot /></div>
      </section>
      <aside aria-label="导入辅助信息" class="import-aside">
        <section><h2>导入规范</h2><ol class="rules"><li v-for="([name, note], i) in rules" :key="name">
          <b>0{{ i+1 }}</b><div><strong>{{ name }}</strong><p>{{ note }}</p></div>
        </li></ol><details class="guide"><summary><i class="ico" data-i="clipboard-check" />查看字段映射说明</summary>
          <p>每个目标字段只能选择一次。相同表头按列号区分，无需导入的列可跳过。修改映射后请重新保存并校验。</p></details></section>
        <section id="recent-tasks"><div class="aside-title"><h2>{{ route.name === 'import-batches' ? '最近任务' : '最近导入任务' }}</h2>
          <RouterLink v-if="route.name === 'import-batch'" :to="list">查看全部</RouterLink></div>
          <slot name="recent"><p v-if="recentError">{{ recentError }} <RouterLink :to="list">返回批次列表</RouterLink></p>
            <div v-else-if="recent?.length" class="recent-list"><RouterLink v-for="item in recent" :key="item.id" :to="{name:'import-batch',params:{scopeId:item.scopeId,batchId:item.id}}">
              <span><strong>{{item.fileName ?? '未记录'}}</strong><small>{{ item.processedAt.replace('T',' ').slice(0,16) }} · 批次 {{item.id}}</small></span>
              <b class="badge" :class="{good:item.status==='COMMITTED',warn:item.status==='REJECTED'}">{{importBatchStatusLabel[item.status]}}</b>
            </RouterLink></div><p v-else>{{ recent ? '暂无导入批次。' : '正在加载最近任务…' }}</p></slot>
        </section>
        <section><h2>字段识别说明</h2><div class="recognition">
          <div><b>岗位与来源字段</b><span>同名匹配</span></div>
          <div><b>异名表头</b><span>规则建议 · 人工确认</span></div>
          <div><b>技能与工具</b><span>AI 语义标签</span></div>
        </div><p class="aside-note">模型根据获准岗位原文识别技能标签。</p></section>
      </aside>
    </div>
  </div>
</template>
<style scoped src="../workspace/assets/icons.css"></style>
<style src="../workspace/import.css"></style>
