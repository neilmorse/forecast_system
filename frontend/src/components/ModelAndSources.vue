<script setup lang="ts">
import { ref, watch } from 'vue'
import { request } from '../api/http'
import { importFieldLabel } from './import-labels'
import { useSessionStore } from '../stores/session'
interface Policy { id:string; version:string; name:string; availableFields:string[]; teachingFields:string[]; modelFields:string[] }
interface Config { version:string; model:string; endpoint:string }
const props = defineProps<{ scope:string }>()
const session = useSessionStore()
const model = ref<Config>()
const policies = ref<Policy[]>([])
const error = ref('')
const busy = ref(false)
const revision = ref(0)
watch([() => props.scope, () => session.accessToken, revision], async (_, __, cleanup) => {
  let current = true
  cleanup(() => { current = false })
  model.value = undefined
  policies.value = []
  error.value = ''
  const accessToken = session.accessToken
  if (!accessToken) return
  const loads = await Promise.allSettled([
    request<Policy[]>(`/scopes/${props.scope}/source-policies`,{accessToken}),
    request<Config>(`/scopes/${props.scope}/model-config`,{accessToken}),
  ] as const)
  if (!current) return
  const [policy,config] = loads
  if (policy.status === 'fulfilled' && policy.value) policies.value=policy.value
  if (config.status === 'fulfilled') model.value=config.value
  error.value = loads.flatMap(r => r.status==='rejected' ? [String(r.reason)] : []).join('；')
}, {immediate:true})
async function save(policy?:Policy) {
  if (busy.value) return
  busy.value=true
  try {
    const path = policy ? `source-policies/${policy.id}` : 'model-config'
    await request(`/scopes/${props.scope}/${path}`, {accessToken:session.accessToken,method:'PUT',body:policy ? {
      version:policy.version, teachingFields:policy.teachingFields, modelFields:policy.modelFields,
    } : model.value})
    revision.value++
  } catch (e) { error.value=String(e) }
  finally { busy.value=false }
}
</script>
<template>
  <section><h2>来源用途</h2>
    <p v-if="error" role="alert">{{ error }} <button @click="revision++">重新查询</button></p>
    <details v-for="policy in policies" :key="policy.id"><summary>{{ policy.name }}</summary>
      <fieldset><legend>教学可见字段</legend><label v-for="field in policy.availableFields" :key="field"><input v-model="policy.teachingFields" type="checkbox" :value="field">{{ importFieldLabel(field) }}</label></fieldset>
      <fieldset><legend>获准模型输入</legend><label v-for="field in policy.availableFields" :key="field"><input v-model="policy.modelFields" type="checkbox" :value="field">{{ importFieldLabel(field) }}</label></fieldset>
      <button :disabled="busy" @click="save(policy)">保存来源用途</button>
    </details>
  </section>
  <section><h2>AI 大模型配置</h2>
    <form v-if="model" @submit.prevent="save()">
      <label>获准端点<input v-model="model.endpoint" readonly></label><label>模型 ID<input v-model.trim="model.model" required></label>
      <button :disabled="busy">保存模型配置</button>
    </form>
  </section>
</template>
<style scoped>
section { background:white; padding:16px; margin:12px 0; border:1px solid var(--line); }
summary, button { cursor:pointer; } details { padding:8px 0; } label { display:inline-block; margin:4px 10px 4px 0; }
fieldset { margin:8px 0; border:1px solid var(--line); } input { max-width:100%; }
</style>
