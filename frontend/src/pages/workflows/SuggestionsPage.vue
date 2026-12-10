<script setup lang="ts">
import WorkflowMetrics from './WorkflowMetrics.vue'
import { computed,ref,watch } from 'vue'
import { useWorkflow,statusName } from './useWorkflow'
import { HttpError } from '../../api/http'
interface Suggestion { id:string; publicationId:string; title:string; body:string; status:string; reason:string|null; version:string }
const {rows,error,loading,busy,refresh,write,session,route}=useWorkflow<Suggestion>('suggestions')
const lead=computed(()=>session.session?.roles.includes('PROGRAM_LEAD'))
const selected=computed(()=>rows.value.find(item=>item.id===route.query.id))
const evidence=ref(''),title=ref(''),body=ref(''),reason=ref(''),course=ref('')
const createError=ref(''), decisionError=ref(''), created=ref(false)
watch([()=>route.params.scopeId,()=>route.query.publication],()=>{evidence.value=String(route.query.publication??'');title.value='';body.value='';createError.value='';created.value=false}, {immediate:true})
watch([()=>route.params.scopeId,()=>route.query.id],()=>{reason.value='';course.value='';decisionError.value=''})
async function create() {
  createError.value=''; created.value=false
  const publicationId=evidence.value
  if (await write(undefined,{publicationId,title:title.value,body:body.value}, e=>{
    createError.value=e instanceof HttpError && e.status===404
      ? `当前范围没有可引用的发布 ${publicationId}。请核对编号，或从获准岗位中选择依据。`
      : e instanceof Error ? e.message : '创建建议失败，请重试。'
  })) {title.value='';body.value='';created.value=true}
}
async function decide(action:string) {
  decisionError.value=''
  if(selected.value) await write(selected.value.id,{action,reason:reason.value,course:course.value,version:selected.value.version}, e=>{
    decisionError.value=e instanceof HttpError && e.status===404 ? '当前范围无法裁决这条建议。' : e instanceof Error ? e.message : '保存裁决失败，请重试。'
  })
}
const scopeLabel=computed(()=>session.session?.scopes.find(s=>s.id===route.params.scopeId)?.label)
const evidenceIds=computed(()=>new Set(rows.value.map(row=>row.publicationId)))
const filter=ref('')
const counts=computed(()=>['','PROPOSED','ACCEPTED','RETURNED'].map((key,i)=>({
  label:['建议总数','待裁决','已采纳','已退回'][i],icon:['files','clock-3','clipboard-check','file-text'][i],
  note:['当前范围可见建议','等待负责人裁决','已记录采纳理由','已记录退回理由'][i],unit:'条',
  value:loading.value||error.value?null:rows.value.filter(r=>!key||r.status===key).length
})))
const visible=computed(()=>rows.value.filter(r=>!filter.value||r.status===filter.value))
</script>
<template><div class="flow"><header class="page-head"><div><div class="kicker"><span class="tag deep">培养方案决策</span>岗位证据 → 专业建议 → 课程调整</div><h1 aria-label="专业调整建议">专业动态调整建议</h1><p>基于获准岗位证据提出建议，记录裁决理由并跟踪课程调整。</p></div><a v-if="lead" class="btn primary" href="#suggestion-form">提出新建议</a></header>
<div class="contextbar"><strong>专业调整方案</strong><span>{{scopeLabel}}</span><RouterLink class="context-action" :to="{name:'courses',params:route.params}">查看课程体系 →</RouterLink></div>
<WorkflowMetrics :items="counts" />
<p v-if="error" role="alert">{{ error }} <button @click="refresh++">重新查询</button></p>
  <div class="advice-layout"><section><header class="section-heading"><h2>调整建议清单</h2><small>当前可见 {{visible.length}} 条</small></header><div class="tabs"><button v-for="key in ['','PROPOSED','ACCEPTED','RETURNED']" :key="key" type="button" :class="['tab',{active:filter===key}]" :aria-pressed="filter===key" @click="filter=key">{{ key?statusName[key]:'全部' }}</button></div><p v-if="loading" role="status">正在读取建议…</p>
    <p v-else-if="!rows.length && !error">当前范围暂无可见建议。</p>
    <article v-for="item in visible" :key="item.id"><div class="spread"><span class="tag">建议 {{item.id}}</span><span class="tag" :class="item.status==='ACCEPTED'?'green':'amber'">{{statusName[item.status]}} · 版本 {{item.version}}</span></div><header><RouterLink :to="{ query:{id:item.id} }">{{ item.title }}</RouterLink></header>
      <p>{{ item.body }}</p><footer class="spread"><small>岗位依据 · 发布 {{item.publicationId}}</small><RouterLink class="btn" :to="{query:{id:item.id}}">查看裁决记录</RouterLink></footer><template v-if="selected?.id===item.id"><p>依据发布编号 {{ item.publicationId }}</p><p v-if="item.reason">裁决理由 · {{ item.reason }}</p>
        <form v-if="lead && item.status==='PROPOSED'" @submit.prevent="decide('ACCEPT')"><label>裁决理由<textarea v-model.trim="reason" required /></label>
          <label>涉及课程（选填）<input v-model.trim="course" maxlength="191"></label><div class="actions"><button :disabled="busy">采纳建议</button>
          <button type="button" :disabled="busy || !reason" @click="decide('RETURN')">退回建议</button></div><p v-if="decisionError" role="alert">{{decisionError}}</p></form>
      </template></article>
  <p v-if="rows.length && !visible.length">该状态暂无建议。</p></section>
<aside><section><h2>本轮建议依据</h2><div class="spread"><span>引用的招聘发布</span><b>{{loading||error?'—':evidenceIds.size}} 条</b></div><div class="source-line"><RouterLink :to="{name:'industry-analysis',params:route.params,query:{view:'teaching'}}">查阅岗位与技能证据 →</RouterLink></div></section><section><h2>评审进度</h2><div v-for="c in counts.slice(1)" :key="c.label" class="progress-row"><div class="spread"><span>{{c.label}}</span><b>{{c.value??'—'}}</b></div><div class="track"><i :style="{width:rows.length?100*(c.value??0)/rows.length+'%':'0%'}" /></div></div></section><section v-if="lead" id="suggestion-form"><h2>依据岗位提出建议</h2><form @submit.prevent="create">
    <label>依据发布编号<input v-model.trim="evidence" required pattern="[1-9][0-9]*" list="cited-publications" placeholder="输入编号或选择已引用的发布" @input="createError='';created=false"></label>
    <datalist id="cited-publications"><option v-for="id in evidenceIds" :key="id" :value="id">已引用的发布 {{id}}</option></datalist>
    <RouterLink :to="{name:'industry-analysis',params:route.params,query:{view:'teaching'}}">从获准岗位中选择依据 →</RouterLink>
    <label>建议标题<input v-model.trim="title" required maxlength="191"></label>
    <label>建议内容<textarea v-model.trim="body" required rows="3" maxlength="12000" /></label>
    <p v-if="createError" role="alert">{{createError}}</p><p v-if="created" role="status">建议已创建。</p>
    <div><button :disabled="busy">创建建议</button></div></form></section></aside></div></div></template>
<style scoped src="../../workspace/workspace.css"></style><style scoped src="./workflow.css"></style>
