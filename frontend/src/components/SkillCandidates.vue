<script setup lang="ts">
import { ref, watch } from 'vue'
import { useSessionStore } from '../stores/session'
import { request } from '../api/http'
import { importFieldLabel } from './import-labels'
interface Candidate {id:string;publicationId:string;fieldCode:string;term:string;evidence:string}
const props=defineProps<{scope:string}>()
const emit=defineEmits<{updated:[]}>()
const session=useSessionStore()
const open=ref(false), revision=ref(0), busy=ref(false), loading=ref(false), error=ref('')
const rows=ref<Candidate[]>([]), selected=ref<string[]>([]), label=ref('')
const path=()=>`/scopes/${props.scope}/skill-candidates` as const
watch([open,()=>props.scope,()=>session.accessToken,revision],async (_,__,cleanup)=>{
  let active=true
  cleanup(()=>{active=false})
  rows.value=[]; selected.value=[]; label.value=''; error.value=''
  if (!open.value || !session.accessToken) return
  loading.value=true
  try {
    const result=await request<Candidate[]>(path(),{accessToken:session.accessToken})
    if (!Array.isArray(result)) throw new Error('候选响应无效')
    if (active) rows.value=result
  } catch(cause) { if(active) error.value=String(cause) }
  finally { if(active) loading.value=false }
})
async function confirm() {
  const url=path(), token=session.accessToken
  busy.value=true
  try {
    await request(url,{method:'PUT',accessToken:token,body:{ids:selected.value,label:label.value}})
    if(url===path() && token===session.accessToken) {revision.value++;emit('updated')}
  } catch(cause) { if(url===path() && token===session.accessToken) error.value=String(cause) }
  finally {busy.value=false}
}
</script>
<template><section class="panel pad"><button class="btn" :aria-expanded="open" @click="open=!open">复核候选技能</button>
  <template v-if="open"><h2>待复核候选技能</h2><p v-if="error" role="alert">{{error}} <button @click="revision++">刷新</button></p>
    <p v-if="loading" role="status">正在读取候选…</p><p v-else-if="!rows.length && !error">当前范围没有待复核候选。</p>
    <form v-if="rows.length" @submit.prevent="confirm"><label v-for="row in rows" :key="row.id" class="candidate">
      <input type="checkbox" v-model="selected" :value="row.id">{{row.term}} · 发布 {{row.publicationId}} · {{importFieldLabel(row.fieldCode)}} · {{row.evidence}}</label>
      <label>确认后的标准技能<input v-model.trim="label" maxlength="191" required></label>
      <button :disabled="busy || !selected.length || selected.length>100">批量确认同义候选</button></form>
  </template></section></template>
<style scoped>.candidate {display:block;margin:.5rem 0}</style>
