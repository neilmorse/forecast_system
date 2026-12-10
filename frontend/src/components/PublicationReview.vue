<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { usePagedHistory } from '../services/usePagedHistory'
import { request } from '../api/http'
import { useSessionStore } from '../stores/session'
import { importFieldLabel } from './import-labels'
import type { PublicationFields } from '../api/types/publications'
interface Review {collaboration?:string;collaborationField?:string;version:string;publicationVersion:string;jobFamily:string|null;skills:string[]}
interface Task {id:string;publicationId:string;model:string;configVersion:string;status:string;publicationVersion:string|null;providerModel:string|null;createdAt:string;result:string|null;failure:string|null;fields:Record<string,string>}
const props = defineProps<{scope:string; publication:string;fields:PublicationFields}>()
const emit = defineEmits<{ updated:[] }>()
const session = useSessionStore()
const review = ref<Review>()
const history = usePagedHistory<Task>(() => `/scopes/${props.scope}/analysis-tasks?publicationId=${props.publication}`)
const { rows:tasks } = history
const collaboration = ref('UNVERIFIED')
const collaborationField = ref('')
const evidenceFields = computed(() => (['descriptionExcerpt','skillRequirements','toolRequirements','engineeringCapabilities'] as const).filter(key => props.fields[key]))
const family = ref('')
const skills = ref('')
const busy = ref(false)
const error = ref('')
const revision = ref(0)
const requestId = ref('')
const base = () => `/scopes/${props.scope}/recruitment-publications/${props.publication}/classification` as const
watch([() => props.scope, () => props.publication, () => session.accessToken,revision], async (_,__,cleanup) => {
  let current=true
  cleanup(() => {current=false})
  error.value=''; review.value=undefined; requestId.value=crypto.randomUUID()
  const accessToken=session.accessToken
  if (!accessToken) return
  try {
    const labels = await request<Review>(base(),{accessToken})
    if (!current || !labels) return
    review.value=labels
    collaboration.value=labels.collaboration ?? 'UNVERIFIED'; collaborationField.value=labels.collaborationField ?? evidenceFields.value[0] ?? ''
    family.value=labels.jobFamily ?? ''; skills.value=labels.skills.join('、')
  } catch (cause) { if (current) error.value=String(cause) }
},{immediate:true})
async function submit(analyze:boolean) {
  if (busy.value) return
  busy.value=true; error.value=''
  try {
    if(analyze) {
      await request(`/scopes/${props.scope}/analysis-tasks`,{method:'POST',accessToken:session.accessToken,
        body:{requestId:requestId.value,publicationId:props.publication}})
    } else {
      await request(base(),{method:'PUT',accessToken:session.accessToken,body:{...review.value,
        collaboration:collaboration.value=== (review.value?.collaboration ?? 'UNVERIFIED') && collaborationField.value=== (review.value?.collaborationField ?? evidenceFields.value[0] ?? '') ? undefined : collaboration.value,
        collaborationField:collaborationField.value,jobFamily:family.value.trim() || null,skills:skills.value.split('、').map(s=>s.trim()).filter(Boolean)}})
      emit('updated')
    }
    history.refresh()
    revision.value++
  } catch(e) { error.value=String(e) }
  finally {busy.value=false}
}
</script>
<template>
  <section><h3>岗位标签审核</h3><p v-if="error" role="alert">{{ error }} <button @click="revision++">刷新</button></p>
    <form v-if="review" @submit.prevent="submit(false)">
      <label>审核岗位族<input v-model="family"></label><label>确认技能（用顿号分隔）<input v-model="skills"></label>
      <label>AI 协同岗位判定<select v-model="collaboration"><option value="UNVERIFIED">待核实</option><option value="AI_REQUIRED">有协作要求</option><option value="AI_ABSENT">未见协作要求</option></select></label>
      <label v-if="collaboration!=='UNVERIFIED'">判定依据<select required v-model="collaborationField"><option v-for="field in evidenceFields" :key="field" :value="field">{{importFieldLabel(field)}}</option></select></label>
      <button :disabled="busy">保存审核标签</button>
    </form>
    <h3>AI 分析记录</h3><button :disabled="busy" @click="submit(true)">分析获准岗位证据</button>
    <p v-if="busy" role="status">正在处理…</p>
    <article v-for="task in tasks" :key="task.id"><strong>{{ task.model }} · 配置版本 {{ task.configVersion }}</strong>
      <p>任务 {{task.id}} · {{task.status}} · {{task.createdAt}} · 发布版本 {{task.publicationVersion ?? '未记录'}}</p>
      <p v-if="task.providerModel">服务商模型 · {{ task.providerModel }}</p>
      <p>{{ task.result || task.failure || '处理中' }}</p><p>输入依据 · {{ Object.values(task.fields).join('、') }}</p>
    </article>
    <p v-if="history.error.value" role="alert">{{ history.error.value }} <button @click="history.refresh()">刷新记录</button></p>
    <button v-if="history.hasMore.value" :disabled="history.loading.value" @click="history.more()">加载更早任务</button>
  </section>
</template>
<style scoped>
section, article { margin-top:16px; padding:12px; border:1px solid var(--line); } label { display:inline-grid; gap:3px; padding-right:8px; }
p { white-space:pre-wrap; overflow-wrap:anywhere; } input { max-width:100%; }
</style>
