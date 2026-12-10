<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import CourseEvidencePanel from '../../components/CourseEvidencePanel.vue'
import { request } from '../../api/http'
import { coursePoints, outlineText, readSyllabus, relatedTags, type IndustryTag, type Point, type Draft } from '../../services/course-catalog'
import { statusName } from './useWorkflow'
import { useSessionStore } from '../../stores/session'
const props = defineProps<{ draft: Draft; scope: string; busy: boolean; context: string; tags: IndustryTag[]; requestedPoint: string|null }>()
const emit = defineEmits<{ transition: [body: object]; consumed: [] }>()
const session = useSessionStore()
const body = ref(''), skills = ref(''), reason = ref(''), note = ref(''), generating = ref(false)
const syllabus = ref(readSyllabus())
const structured = computed(() => !props.draft.suggestionId || !!props.draft.syllabus)
const editable = computed(() => session.session?.roles.includes('TEACHER') && ['DRAFT','RETURNED'].includes(props.draft.status)
  && (!props.draft.teacherId || props.draft.teacherId===session.session.userId))
const review = computed(() => session.session?.roles.includes('PROGRAM_LEAD') && props.draft.status==='PENDING' && props.draft.teacherId!==session.session?.userId)
watch(() => props.draft, d => {
  body.value=d.body; skills.value=d.skills ?? ''; reason.value=''; note.value=''
  syllabus.value=readSyllabus(d)
  if (structured.value) syllabus.value.points=coursePoints(d)
}, { immediate:true })
function act(action:string) {
  const payload = { action, version:props.draft.version, body:body.value, skills:skills.value, reason:reason.value }
  if (structured.value && editable.value) {
    emit('transition', { ...payload, skills:syllabus.value.points.map(p=>p.name).join('、'), syllabus:syllabus.value })
  } else emit('transition',payload)
}
async function generate() {
  const d=props.draft, token=session.accessToken
  if (!token || generating.value) return
  generating.value=true;note.value=''
  try {
    const result=await request<{body:string;skills:string}>(`/scopes/${props.scope}/course-drafts/${d.id}/generate`,{method:'POST',accessToken:token,body:{version:d.version}})
    if(!result?.body || !result.skills) throw new Error('草稿生成响应无效')
    if(d===props.draft && token===session.accessToken) { body.value=result.body;skills.value=result.skills
      if(structured.value) syllabus.value.points=coursePoints({...d,syllabus:null,skills:result.skills})
      note.value='AI 草稿已生成，核对后可保存或提交。' }
  } catch(e) { if(d===props.draft) note.value=String(e) }
  finally { generating.value=false }
}
function addPoint(name='') {
  const existing=new Set(syllabus.value.points.map(p=>p.code))
  const prefix=(props.draft.code || 'KP')+'-K'
  let n=1
  while(existing.has(prefix+n)) n++
  syllabus.value.points.push({code:prefix+n,name,module:'',goal:'',tagIds:props.tags.filter(t=>t.name===name).map(t=>t.id)})
}
watch([()=>props.requestedPoint,()=>props.draft.id], ([name])=>{
  if(name!==null && editable.value && structured.value) addPoint(name)
  if(name!==null) emit('consumed')
},{immediate:true})
function chooseTags(point:Point,event:Event){
  point.tagIds=Array.from((event.target as HTMLSelectElement).selectedOptions, o=>o.value)
}
const ready = computed(()=>body.value && (structured.value ? syllabus.value.points.some(p=>p.name.trim()) : skills.value))
</script>
<template><div class="editor">
  <p v-if="draft.suggestionId">依据建议 · <RouterLink :to="{name:'advice',params:{scopeId:scope},query:{id:draft.suggestionId}}">{{draft.suggestionId}}</RouterLink></p>
  <CourseEvidencePanel v-if="draft.publicationId" :scope="scope" :publication="draft.publicationId" :course-id="draft.courseId" :course-name="draft.name"/>
  <p v-if="draft.reason">审批理由 · {{draft.reason}}</p>
  <form v-if="editable" @submit.prevent="act(($event as SubmitEvent).submitter?.getAttribute('value') || 'SUBMIT')">
    <button v-if="draft.publicationId" class="btn" type="button" :disabled="busy || generating" @click="generate">用获准课程和岗位依据生成草稿</button>
    <p v-if="note" role="status">{{note}}</p>
    <label>课程调整内容<textarea v-model.trim="body" :disabled="generating" maxlength="12000" required rows="3"/></label>
    <template v-if="structured">
      <label>课程大纲<textarea v-model.trim="syllabus.outline" maxlength="12000" rows="4"/></label>
      <div class="spread"><h4>知识技能点</h4><button class="btn" type="button" @click="addPoint()">添加一行技能点</button></div>
      <div v-for="(p,i) in syllabus.points" :key="i" class="point-row">
        <label>编码<input v-model.trim="p.code" maxlength="64" required></label><label>知识技能点<input v-model.trim="p.name" maxlength="191" required list="industry-labels"></label>
        <label>所属模块<input v-model.trim="p.module" maxlength="191"></label><label>能力目标<input v-model.trim="p.goal" maxlength="2000"></label>
        <label v-if="tags.length">关联技能标签<select multiple :value="relatedTags(p,tags).map(t=>t.id)" @change="chooseTags(p,$event)"><option v-for="t in tags" :key="t.id" :value="t.id">{{t.name}}</option></select></label>
        <button type="button" class="btn" @click="syllabus.points.splice(i,1)">移除技能点</button>
      </div>
      <datalist id="industry-labels"><option v-for="tag in tags" :key="tag.id" :value="tag.name"/></datalist>
      <div class="spread"><h4>课程单元与课时</h4><button class="btn" type="button" @click="syllabus.units.push({name:'',hours:1})">添加教学单元</button></div>
      <div v-for="(unit,i) in syllabus.units" :key="i" class="unit-row">
        <label>单元名称<input v-model.trim="unit.name" required maxlength="191"></label><label>单元学时<input v-model.number="unit.hours" type="number" min="1" max="10000" required></label>
        <button type="button" class="btn" @click="syllabus.units.splice(i,1)">移除单元</button>
      </div>
    </template>
    <label v-else>技能点<input v-model.trim="skills" required :disabled="generating" maxlength="4000"></label>
    <div class="actions"><button class="btn" value="SAVE" :formnovalidate="!draft.suggestionId" :disabled="busy || generating || (!!draft.suggestionId && !ready)">保存草稿</button>
      <button class="btn primary" value="SUBMIT" :disabled="busy || generating || !ready">提交审批</button></div>
  </form>
  <template v-else><p>{{draft.body}}</p><p v-if="draft.skills">技能点 · {{draft.skills}}</p>
    <details v-if="draft.syllabus"><summary>查看提交的大纲、技能点与单元课时</summary><pre>{{outlineText(draft,context,statusName[draft.status],tags)}}</pre></details>
  </template>
  <form v-if="review" @submit.prevent="act('APPROVE')"><label>审批理由<textarea v-model.trim="reason" required maxlength="4000"/></label>
    <div class="actions"><button class="btn" type="button" :disabled="busy || !reason" @click="act('RETURN')">退回修改</button><button class="btn primary" :disabled="busy">批准生效</button></div>
  </form>
</div></template>
<style scoped src="../../workspace/workspace.css"></style>
<style scoped>
.editor,form{display:grid;gap:12px}.editor{padding:14px;background:#f8fbfe}.editor label{display:grid;gap:3px}.editor p,.editor pre{white-space:pre-wrap}.editor pre{font:inherit}.editor summary{cursor:pointer}.point-row,.unit-row{display:grid;grid-template-columns:1fr 1.2fr 1fr 2fr 1fr auto;gap:6px;align-items:end}.unit-row{grid-template-columns:2fr 1fr auto}.editor h4{font-size:13px}form>.btn{justify-self:start}
@media(max-width:780px){.point-row,.unit-row{grid-template-columns:repeat(2,minmax(0,1fr))}}
</style>
