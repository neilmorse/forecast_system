<script setup lang="ts">
import WorkflowMetrics from './WorkflowMetrics.vue'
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
const currentCourse=computed(()=>route.query.course?courses.value.find(c=>c.id===route.query.course):courses.value.find(c=>c.name===draft.value?.name)??courses.value[0])
const scopeLabel=computed(()=>session.session?.scopes.find(s=>s.id===route.params.scopeId)?.label)
const metrics=computed(()=>[
  {label:'生效课程总数',value:loadingCourses.value||courseError.value?null:courses.value.length,icon:'book-open',note:'已批准的生效版本',unit:'门'},
  {label:'课程变更草稿',value:loading.value||error.value?null:rows.value.length,icon:'files',note:'当前账号可见的全部草稿',unit:'份'},
  {label:'待更新草稿',value:loading.value||error.value?null:rows.value.filter(d=>['DRAFT','RETURNED'].includes(d.status)).length,icon:'file-text',note:'初稿及已退回的草稿',unit:'份'},
  {label:'待审批课程',value:loading.value||error.value?null:rows.value.filter(d=>d.status==='PENDING').length,icon:'clipboard-check',note:'已提交，等待负责人审批',unit:'份'}
])
</script>
<template><div class="flow"><header class="page-head"><div><div class="kicker"><span class="tag deep">课程治理</span>课程 → 知识技能点 → 岗位依据</div><h1 aria-label="课程与技能点">课程体系与知识技能点</h1><p>查阅生效课程与技能点，办理课程调整和审批。</p></div><RouterLink class="btn" :to="{name:'advice',params:route.params}">查看专业建议</RouterLink></header><div class="contextbar"><strong>课程培养方案</strong><span>{{scopeLabel}}</span></div><WorkflowMetrics :items="metrics" /><p v-if="error || courseError" role="alert">{{ error || courseError }} <button @click="refresh++;reloadCourses++">重新查询</button></p>
<div class="course-layout"><section><h2>课程目录</h2><p v-if="!courses.length && !loadingCourses && !courseError">暂无生效课程。</p>
<RouterLink v-for="c in courses" :key="c.id" :to="{query:{course:c.id}}" :class="['catalog-entry',{chosen:c.id===currentCourse?.id}]" :aria-label="'查看生效课程 '+c.name"><b>{{c.name}}</b><small>课程 {{c.id}} · 生效版本 V{{c.version}}</small></RouterLink></section>
<section><h2>生效课程</h2><template v-if="currentCourse"><div class="course-title"><span class="tag green">已生效</span><small>课程编号 {{currentCourse.id}}</small><h3>{{currentCourse.name}}</h3></div><div class="notice">{{currentCourse.body}}</div><h4>知识技能点</h4><div class="skill-record"><span>{{currentCourse.skills}}</span><span class="tag green">已生效</span></div><div class="version-line">生效版本 {{currentCourse.version}}　·　审批人 {{currentCourse.approvedBy}}　·　{{currentCourse.effectiveAt}}</div></template>
<p v-else-if="!loadingCourses && !courseError">当前选择暂无生效版本。</p></section></div>
<section><h2>课程待办与审批</h2><p v-if="loading">正在读取待办…</p><p v-else-if="!rows.length && !error">当前范围暂无可见待办。</p>
<article v-for="d in rows" :key="d.id"><header><RouterLink :to="{query:{id:d.id}}">{{ d.name }}</RouterLink><small>{{ statusName[d.status] }} · 草稿版本 {{ d.version }}</small></header>
<template v-if="draft?.id===d.id"><p>依据建议 · <RouterLink :to="{name:'advice',params:route.params,query:{id:d.suggestionId}}">{{ d.suggestionId }}</RouterLink></p>
<p v-if="d.reason">审批理由 · {{ d.reason }}</p><form v-if="editable" @submit.prevent="act('SUBMIT')"><label>课程调整内容<textarea v-model.trim="body" required rows="4" /></label><label>技能点<input v-model.trim="skills" required></label>
<div class="actions"><button :disabled="busy">提交审批</button><button type="button" :disabled="busy || !body || !skills" @click="act('SAVE')">保存草稿</button></div></form>
<template v-else><p>{{ d.body }}</p><p v-if="d.skills">技能点 · {{ d.skills }}</p></template>
<form v-if="lead && d.status==='PENDING'" @submit.prevent="act('APPROVE')"><label>审批理由<textarea v-model.trim="reason" required /></label><div class="actions"><button :disabled="busy">批准生效</button><button type="button" :disabled="busy || !reason" @click="act('RETURN')">退回修改</button></div></form>
</template></article></section>

</div></template>
<style scoped src="../../workspace/workspace.css"></style><style scoped src="./workflow.css"></style>
