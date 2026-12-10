<script setup lang="ts">
import { ref, watch } from 'vue'
import { request } from '../api/http'
import { importFieldLabel } from './import-labels'
import { useSessionStore } from '../stores/session'
interface Policy { originalAvailable:boolean;leadVerifyOriginal:boolean; id:string; version:string; name:string; availableFields:string[]; teachingFields:string[]; modelFields:string[] }
interface Config { version:string; model:string; endpoint:string }
const emit=defineEmits<{updated:[]}>()
const props = defineProps<{ scope:string; pane:'sources'|'model' }>()
const session = useSessionStore()
const model = ref<Config>()
const policies = ref<Policy[]>([])
const error = ref('')
const loading = ref(false)
const busy = ref(false)
const revision = ref(0)
watch([() => props.scope, () => props.pane, () => session.accessToken, revision], async (_, __, cleanup) => {
  let current = true
  cleanup(() => { current = false })
  model.value = undefined
  policies.value = []
  error.value = ''
  const accessToken = session.accessToken
  if (!accessToken) return
  loading.value = true
  try {
    if (props.pane === 'sources') {
      const list = await request<Policy[]>(`/scopes/${props.scope}/source-policies`, { accessToken })
      if (!Array.isArray(list)) throw new Error('来源用途响应不完整')
      if (current) policies.value = list
    } else {
      const config = await request<Config>(`/scopes/${props.scope}/model-config`, { accessToken })
      if (!config) throw new Error('模型配置响应不完整')
      if (current) model.value = config
    }
  } catch (cause) {
    if (current) error.value = String(cause)
  } finally {
    if (current) loading.value = false
  }
}, {immediate:true})
async function save(policy?:Policy) {
  if (busy.value) return
  busy.value=true
  try {
    const path = policy ? `source-policies/${policy.id}` : 'model-config'
    await request(`/scopes/${props.scope}/${path}`, {accessToken:session.accessToken,method:'PUT',body:policy ? {
      version:policy.version, leadVerifyOriginal:policy.leadVerifyOriginal, teachingFields:policy.teachingFields, modelFields:policy.modelFields,
    } : model.value})
    revision.value++;emit('updated')
  } catch (e) { error.value=String(e) }
  finally { busy.value=false }
}
</script>
<template>
  <p v-if="loading" role="status">正在读取配置…</p>
  <p v-if="error" role="alert">{{ error }} <button @click="revision++">重新查询</button></p>
  <section v-if="props.pane==='sources'"><header class="panel-h"><div><h2>来源用途</h2><p>逐项配置每个来源可用于教学和推理的字段。</p></div></header>

    <p v-if="!policies.length && !loading && !error" class="empty">当前范围暂无数据源。</p>
    <details v-for="policy in policies" :key="policy.id"><summary>{{ policy.name }}</summary>
      <fieldset><legend>教学可见字段</legend><label v-for="field in policy.availableFields" :key="field"><input v-model="policy.teachingFields" type="checkbox" :value="field">{{ importFieldLabel(field) }}</label></fieldset>
      <fieldset><legend>获准模型输入</legend><label v-for="field in policy.availableFields" :key="field"><input v-model="policy.modelFields" type="checkbox" :value="field">{{ importFieldLabel(field) }}</label></fieldset>
      <label v-if="policy.originalAvailable"><input type="checkbox" v-model="policy.leadVerifyOriginal">允许专业负责人核验原始链接</label>
      <button :disabled="busy" @click="save(policy)">保存来源用途</button>
    </details>
  </section>
  <section v-else><header class="panel-h"><div><h2>AI 大模型配置</h2><p>查看获准端点，并维护分析任务使用的模型。</p></div></header>
    <form v-if="model" @submit.prevent="save()">
      <label>获准端点<input v-model="model.endpoint" readonly></label><label>模型 ID<input v-model.trim="model.model" required></label>
      <button :disabled="busy">保存模型配置</button>
    </form>
  </section>
</template>
<style scoped src="../workspace/workspace.css"></style>
<style scoped>
section { background:white; border-radius:6px; border:1px solid var(--line); }
summary, button { cursor:pointer; } details,form { padding:16px; } summary { font-weight:600; } form { display:grid;gap:14px;justify-items:start } form label {display:grid;gap:4px;width:min(100%,520px)} form input {padding:8px;border-radius:4px;border:1px solid var(--line)} button {padding:7px 14px;background:var(--blue);color:white;border:0;border-radius:4px} label { display:inline-block; margin:4px 10px 4px 0; }
fieldset { margin:8px 0; border:1px solid var(--line); } input { max-width:100%; }
</style>
