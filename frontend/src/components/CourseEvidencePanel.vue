<script setup lang="ts">
import { computed,ref,watch } from 'vue'
import { request } from '../api/http'
import { importFieldLabel } from './import-labels'
import { useSessionStore } from '../stores/session'
interface Evidence {publicationVersion:string;fields:Record<string,string|null>;hasContext:boolean;originalUrls?:string[]}
interface Course {id:string;version:string;name:string;body:string;skills:string}
interface Assessment {field:string;ability:string;conclusion:string;basis:string;version:string;teacherId:string}
interface Coverage extends Evidence {course:Course;assessments:Assessment[]}
const props=defineProps<{scope:string;publication:string;courseId?:string;courseName?:string}>()
const session=useSessionStore(), open=ref(false), evidence=ref<Evidence>(), courses=ref<Course[]>([]),courseId=ref('')
const coverage=ref<Coverage>(),field=ref(''),ability=ref(''),conclusion=ref('UNVERIFIED'),basis=ref('')
const reading=ref(false),saving=ref(false),loadError=ref(''),assessmentError=ref(''),revision=ref(0)
const states:Record<string,string>={UNVERIFIED:'待核实',COVERED:'已覆盖',GAP:'未覆盖'}
const current=computed(()=>coverage.value?.assessments.find(r=>r.field===field.value && r.ability===ability.value))
const fields=computed(()=>['descriptionExcerpt','skillRequirements'].filter(f=>coverage.value?.fields[f]?.trim()))
const key=computed(()=>`/scopes/${props.scope}` as const)
watch([open,key,()=>props.publication,()=>session.accessToken,revision],async(_,__,cleanup)=>{
  let active=true;cleanup(()=>{active=false})
  evidence.value=undefined;courses.value=[];const previous=courseId.value;courseId.value='';loadError.value=''
  if(!open.value || !session.accessToken)return
  reading.value=true
  try {
    const options={accessToken:session.accessToken}
    const [e,list]=await Promise.all([request<Evidence>(`${key.value}/course-evidence/${props.publication}`,options),request<Course[]>(`${key.value}/courses`,options)])
    if(!e || !Array.isArray(list))throw new Error('教学依据响应无效')
    if(active) {
      evidence.value=e;courses.value=list
      courseId.value=list.find(c=>props.courseId ? c.id===props.courseId : c.name===props.courseName)?.id ?? list.find(c=>c.id===previous)?.id ?? ''
    }
  }catch(e){if(active)loadError.value=String(e)}
  finally{if(active)reading.value=false}
})
watch([courseId,key,()=>props.publication,()=>session.accessToken,evidence],async(_,__,cleanup)=>{
  let active=true;cleanup(()=>{active=false})
  coverage.value=undefined;ability.value='';field.value='';basis.value='';assessmentError.value=''
  if(!courseId.value || !evidence.value || !session.accessToken)return
  try {
    const result=await request<Coverage>(`${key.value}/course-coverage?courseId=${courseId.value}&publicationId=${props.publication}`,{accessToken:session.accessToken})
    if(!result || !Array.isArray(result.assessments))throw new Error('覆盖核实响应无效')
    if(active){coverage.value=result;field.value=fields.value[0]??''}
  } catch(e){if(active)assessmentError.value=String(e)}
})
watch([current,field,ability],()=>{conclusion.value=current.value?.conclusion??'UNVERIFIED';basis.value=current.value?.basis??''})
async function save() {
  const c=coverage.value, token=session.accessToken
  if(!c || !token || saving.value)return
  saving.value=true;assessmentError.value=''
  try {
    await request(`${key.value}/course-coverage`,{method:'PUT',accessToken:token,body:{courseId:c.course.id,courseVersion:c.course.version,
      publicationId:props.publication,publicationVersion:c.publicationVersion,field:field.value,ability:ability.value,
      version:current.value?.version??'0',conclusion:conclusion.value,basis:basis.value}})
    if(c===coverage.value)revision.value++
  }catch(e){if(c===coverage.value)assessmentError.value=String(e)}
  finally{saving.value=false}
}
</script>
<template><section><button class="btn" :aria-expanded="open" @click="open=!open">查看教学依据与课程覆盖</button>
  <template v-if="open"><p v-if="reading" role="status">正在核对教学用途…</p>
    <p v-if="loadError || assessmentError" role="alert">{{loadError || assessmentError}} <button @click="revision++">重新查询</button></p>
    <template v-if="evidence"><p v-if="!evidence.hasContext" role="status">岗位语境证据不足，仅有获准汇总或基础字段。</p>
      <dl><template v-for="(value,name) in evidence.fields" :key="name"><dt>{{importFieldLabel(String(name))}}</dt><dd>{{value??'未知'}}</dd></template></dl>
      <a v-for="(url,index) in evidence.originalUrls" :key="url" :href="url" target="_blank" rel="noopener noreferrer">核验原始渠道 {{index+1}}</a>
      <label>用于覆盖核实的生效课程<select v-model="courseId"><option value="">选择生效课程</option><option v-for="c in courses" :key="c.id" :value="c.id">{{c.name}} · V{{c.version}}</option></select></label>
    </template>
    <template v-if="coverage"><p>{{coverage.course.body}}</p><p>生效技能点 · {{coverage.course.skills}}</p>
      <p v-if="!coverage.assessments.length">待核实 · 尚无该版本的课程覆盖依据。</p>
      <p v-for="r in coverage.assessments" :key="r.field+r.ability">{{r.ability}} · {{states[r.conclusion]}} · {{r.basis}}</p>
      <form v-if="fields.length && session.session?.roles.includes('TEACHER')" @submit.prevent="save">
        <label>岗位能力出处<select v-model="field"><option v-for="f in fields" :key="f" :value="f">{{importFieldLabel(f)}}</option></select></label>
        <label>岗位能力原词<input required maxlength="191" v-model.trim="ability"></label>
        <label>覆盖结论<select v-model="conclusion"><option v-for="(label,code) in states" :key="code" :value="code">{{label}}</option></select></label>
        <label>课程或实训依据<textarea :required="conclusion!=='UNVERIFIED'" maxlength="4000" v-model.trim="basis"/></label>
        <button :disabled="saving || !coverage.fields[field]?.includes(ability)">保存覆盖核实</button>
      </form>
    </template>
  </template></section></template>
