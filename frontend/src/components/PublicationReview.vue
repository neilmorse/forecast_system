<script setup lang="ts">
import { ref, watch } from 'vue'
import { request } from '../api/http'
import { useSessionStore } from '../stores/session'
interface Review {version:string;publicationVersion:string;jobFamily:string|null;skills:string[]}
interface Task {id:string;publicationId:string;model:string;configVersion:string;status:string;result:string|null;failure:string|null;fields:Record<string,string>}
const props = defineProps<{scope:string; publication:string}>()
const emit = defineEmits<{ updated:[] }>()
const session = useSessionStore()
const review = ref<Review>()
const tasks = ref<Task[]>([])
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
  error.value=''; review.value=undefined; tasks.value=[]; requestId.value=crypto.randomUUID()
  const accessToken=session.accessToken
  if (!accessToken) return
  const [labels,history] = await Promise.allSettled([
    request<Review>(base(),{accessToken}),request<Task[]>(`/scopes/${props.scope}/analysis-tasks`,{accessToken}),
  ])
  if (!current) return
  if(labels.status==='fulfilled' && labels.value) { review.value=labels.value; family.value=labels.value.jobFamily ?? ''; skills.value=labels.value.skills.join('、') }
  if(history.status==='fulfilled' && history.value) tasks.value=history.value.filter(t=>t.publicationId===props.publication)
  error.value=[labels,history].flatMap(r=>r.status==='rejected'?[String(r.reason)]:[]).join('；')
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
        jobFamily:family.value.trim() || null,skills:skills.value.split('、').map(s=>s.trim()).filter(Boolean)}})
      emit('updated')
    }
    revision.value++
  } catch(e) { error.value=String(e) }
  finally {busy.value=false}
}
</script>
<template>
  <section><h3>岗位标签审核</h3><p v-if="error" role="alert">{{ error }} <button @click="revision++">刷新</button></p>
    <form v-if="review" @submit.prevent="submit(false)">
      <label>审核岗位族<input v-model="family"></label><label>确认技能（用顿号分隔）<input v-model="skills"></label>
      <button :disabled="busy">保存审核标签</button>
    </form>
    <h3>AI 分析记录</h3><button :disabled="busy" @click="submit(true)">分析获准岗位证据</button>
    <p v-if="busy" role="status">正在处理…</p>
    <article v-for="task in tasks" :key="task.id"><strong>{{ task.model }} · 配置版本 {{ task.configVersion }}</strong>
      <p>{{ task.result || task.failure || '处理中' }}</p><p>输入依据 · {{ Object.values(task.fields).join('、') }}</p>
    </article>
  </section>
</template>
<style scoped>
section, article { margin-top:16px; padding:12px; border:1px solid var(--line); } label { display:inline-grid; gap:3px; padding-right:8px; }
p { white-space:pre-wrap; overflow-wrap:anywhere; } input { max-width:100%; }
</style>
