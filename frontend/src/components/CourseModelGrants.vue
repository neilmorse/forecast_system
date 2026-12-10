<script setup lang="ts">
import { ref,watch } from 'vue'
import { useSessionStore } from '../stores/session'
import { request } from '../api/http'
interface Grant {id:string;name:string;courseVersion:string;version:string;allowed:number|boolean}
const props=defineProps<{scope:string}>()
const session=useSessionStore()
const rows=ref<Grant[]>([]), open=ref(false),revision=ref(0), error=ref(''), busy=ref(false)
const path=()=>`/scopes/${props.scope}/course-model-grants` as const
watch([open,()=>props.scope,()=>session.accessToken,revision],async(_,__,cleanup)=>{
  let current=true;cleanup(()=>{current=false})
  rows.value=[];error.value=''
  if(!open.value || !session.accessToken)return
  try {
    const result=await request<Grant[]>(path(),{accessToken:session.accessToken})
    if(!Array.isArray(result))throw new Error('课程授权响应无效')
    if(current)rows.value=result
  } catch(e){if(current)error.value=String(e)}
},{immediate:true})
async function change(row:Grant) {
  const base=path(), token=session.accessToken
  busy.value=true
  try {
    await request(`${base}/${row.id}`,{method:'PUT',accessToken:token,body:{version:row.version,courseVersion:row.courseVersion,allowed:!row.allowed}})
    if(base===path() && token===session.accessToken)revision.value++
  }catch(e){if(base===path() && token===session.accessToken)error.value=String(e)}
  finally{busy.value=false}
}
</script>
<template><section class="panel pad"><button @click="open=!open" :aria-expanded="open">课程版本模型用途授权</button>
  <template v-if="open"><p v-if="error" role="alert">{{error}} <button @click="revision++">重新查询</button></p>
    <p v-for="r in rows" :key="r.id">{{r.name}} · 生效版本 {{r.courseVersion}} · {{r.allowed?'已授权':'未授权'}}
      <button :disabled="busy" @click="change(r)">{{r.allowed?'撤销模型用途':'授权此版本用于模型'}}</button></p>
  </template></section></template>
