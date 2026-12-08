<script setup lang="ts">
import { computed,ref,watch } from 'vue'
import {useWorkflow,statusName} from './useWorkflow'
interface Draft {id:string; name:string; suggestionId:string; status:string; body:string; skills:string|null; teacherId:string|null; reason:string|null; version:string}
interface Course {id:string; name:string; body:string; skills:string; version:string; approvedBy:string; effectiveAt:string}
const {rows,error,loading,busy,refresh,write,session,route}=useWorkflow<Draft>('course-drafts')
const {rows:courses,error:courseError,refresh:reloadCourses,loading:loadingCourses}=useWorkflow<Course>('courses')
const draft=computed(()=>rows.value.find(d=>d.id===route.query.id))
const body=ref(''),skills=ref(''),reason=ref('')
const lead=computed(()=>session.session?.roles.includes('PROGRAM_LEAD'))
const editable=computed(()=>session.session?.roles.includes('TEACHER') && draft.value && (!draft.value.teacherId || draft.value.teacherId===session.session.userId) && ['DRAFT','RETURNED'].includes(draft.value.status))
watch(draft,(d)=>{body.value=d?.body??'';skills.value=d?.skills??'';reason.value=''})
async function act(action:string) {
  if(draft.value && await write(draft.value.id,{action,version:draft.value.version,body:body.value,skills:skills.value,reason:reason.value})) reloadCourses.value++
}
</script>
<template><div class="flow"><h1>课程与技能点</h1><p v-if="error || courseError" role="alert">{{ error || courseError }} <button @click="refresh++;reloadCourses++">重新查询</button></p>
<section><h2>课程待办与审批</h2><p v-if="loading">正在读取待办…</p><p v-else-if="!rows.length && !error">当前范围暂无可见待办。</p>
<article v-for="d in rows" :key="d.id"><header><RouterLink :to="{query:{id:d.id}}">{{ d.name }}</RouterLink><small>{{ statusName[d.status] }} · 草稿版本 {{ d.version }}</small></header>
<template v-if="draft?.id===d.id"><p>依据建议 · <RouterLink :to="{name:'advice',params:route.params,query:{id:d.suggestionId}}">{{ d.suggestionId }}</RouterLink></p>
<p v-if="d.reason">审批理由 · {{ d.reason }}</p><form v-if="editable" @submit.prevent="act('SUBMIT')"><label>课程调整内容<textarea v-model.trim="body" required rows="4" /></label><label>技能点<input v-model.trim="skills" required></label>
<div class="actions"><button :disabled="busy">提交审批</button><button type="button" :disabled="busy || !body || !skills" @click="act('SAVE')">保存草稿</button></div></form>
<template v-else><p>{{ d.body }}</p><p v-if="d.skills">技能点 · {{ d.skills }}</p></template>
<form v-if="lead && d.status==='PENDING'" @submit.prevent="act('APPROVE')"><label>审批理由<textarea v-model.trim="reason" required /></label><div class="actions"><button :disabled="busy">批准生效</button><button type="button" :disabled="busy || !reason" @click="act('RETURN')">退回修改</button></div></form>
</template></article></section>
<section><h2>生效课程</h2><p v-if="!courses.length && !loadingCourses && !courseError">当前范围暂无生效课程。</p><article v-for="c in courses" :key="c.id"><header><h3>{{ c.name }}</h3><small>生效版本 {{ c.version }}</small></header><p>{{ c.body }}</p><p>技能点 · {{ c.skills }}</p><small>{{ c.effectiveAt }} · 审批人 {{ c.approvedBy }}</small></article></section>
</div></template>
<style scoped src="./workflow.css"></style>
