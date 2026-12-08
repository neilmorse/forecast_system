<script setup lang="ts">
import { computed,ref,watch } from 'vue'
import { useWorkflow,statusName } from './useWorkflow'
interface Suggestion { id:string; publicationId:string; title:string; body:string; status:string; reason:string|null; version:string }
const {rows,error,loading,busy,refresh,write,session,route}=useWorkflow<Suggestion>('suggestions')
const lead=computed(()=>session.session?.roles.includes('PROGRAM_LEAD'))
const selected=computed(()=>rows.value.find(item=>item.id===route.query.id))
const evidence=ref(''),title=ref(''),body=ref(''),reason=ref(''),course=ref('')
watch(()=>[route.params.scopeId,route.query.publication],()=>{evidence.value=String(route.query.publication??'');title.value='';body.value=''}, {immediate:true})
watch(()=>route.query.id,()=>{reason.value='';course.value=''})
async function create() {
  if (await write(undefined,{publicationId:evidence.value,title:title.value,body:body.value})) {title.value='';body.value=''}
}
async function decide(action:string) {
  if(selected.value) await write(selected.value.id,{action,reason:reason.value,course:course.value,version:selected.value.version})
}
</script>
<template><div class="flow"><h1>专业调整建议</h1>
  <section v-if="lead"><h2>依据岗位提出建议</h2><form @submit.prevent="create">
    <label>依据发布编号<input v-model.trim="evidence" required pattern="[1-9][0-9]*"></label>
    <label>建议标题<input v-model.trim="title" required maxlength="191"></label>
    <label>建议内容<textarea v-model.trim="body" required rows="3" maxlength="12000" /></label>
    <div><button :disabled="busy">创建建议</button></div></form></section>
  <p v-if="error" role="alert">{{ error }} <button @click="refresh++">重新查询</button></p>
  <section><h2>建议记录</h2><p v-if="loading" role="status">正在读取建议…</p>
    <p v-else-if="!rows.length && !error">当前范围暂无可见建议。</p>
    <article v-for="item in rows" :key="item.id"><header><RouterLink :to="{ query:{id:item.id} }">{{ item.title }}</RouterLink><small>{{ statusName[item.status] }} · 版本 {{ item.version }}</small></header>
      <template v-if="selected?.id===item.id"><p>{{ item.body }}</p><p>依据发布编号 {{ item.publicationId }}</p><p v-if="item.reason">裁决理由 · {{ item.reason }}</p>
        <form v-if="lead && item.status==='PROPOSED'" @submit.prevent="decide('ACCEPT')"><label>裁决理由<textarea v-model.trim="reason" required /></label>
          <label>涉及课程（选填）<input v-model.trim="course" maxlength="191"></label><div class="actions"><button :disabled="busy">采纳建议</button>
          <button type="button" :disabled="busy || !reason" @click="decide('RETURN')">退回建议</button></div></form>
      </template></article>
  </section></div></template>
<style scoped src="./workflow.css"></style>
