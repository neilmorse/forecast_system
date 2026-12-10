<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { HttpError, request } from '../../api/http'
import { changedPointCodes, industryTags, type IndustryTag, coursePoints, outlineText, readSyllabus, relatedTags, type Course, type CourseSystem, type Draft } from '../../services/course-catalog'
import { useWorkflow, statusName } from './useWorkflow'
import CourseCreateDialog from './CourseCreateDialog.vue'
import CourseDraftEditor from './CourseDraftEditor.vue'

const {rows:drafts,error,loading,busy,refresh,write,session,route}=useWorkflow<Draft>('course-drafts')
const courses=useWorkflow<Course>('courses'), systems=useWorkflow<CourseSystem>('course-systems')
const router=useRouter()
const draft=computed(()=>drafts.value.find(d=>d.id===route.query.id))
const deepCourse=computed(()=>courses.rows.value.find(c=>c.id===route.query.course))
const teacher=computed(()=>session.session?.roles.includes('TEACHER'))
const legacy=computed(()=>[...courses.rows.value,...drafts.value].some(c=>!c.systemId))
const systemId=computed(()=>{
  if(draft.value) return draft.value.systemId || ''
  if(deepCourse.value) return deepCourse.value.systemId || ''
  if(typeof route.query.system==='string' && /^(?:[1-9][0-9]*|)$/.test(route.query.system)) return route.query.system
  return systems.rows.value[0]?.id || ''
})
const system=computed(()=>systems.rows.value.find(s=>s.id===systemId.value))
const context=computed(()=>system.value ? [system.value.major,system.value.academicYear+' 学年',system.value.version].join(' · ') : '历史课程目录')
const queue=computed(()=>drafts.value.filter(d=>(d.systemId || '')===systemId.value))
const catalog=computed(()=>{
  const list:Course[]=courses.rows.value.filter(c=>(c.systemId || '')===systemId.value)
  const ids=new Set(list.map(c=>c.id))
  for(const d of queue.value) if(!ids.has(d.courseId)) { list.push(d);ids.add(d.courseId) }
  return list.sort((a,b)=>(a.code || a.name).localeCompare(b.code || b.name,'zh-CN',{numeric:true}))
})
const selected=computed(()=>{
  if(route.query.id) return draft.value ? courses.rows.value.find(c=>c.id===draft.value?.courseId) ?? draft.value : undefined
  if(route.query.course) return deepCourse.value
  return catalog.value[0]
})
const points=computed(()=>selected.value ? coursePoints(selected.value) : [])
const syllabus=computed(()=>readSyllabus(selected.value))
const term=ref('')
watch(()=>route.query.q,q=>{term.value=typeof q==='string'?q:''},{immediate:true})
const categories=['专业核心课','专业方向课','实践课程','历史课程']
const filtered=computed(()=>catalog.value.filter(c=>[c.name,c.code || c.id,...coursePoints(c).map(p=>p.code)].join(' ').toLowerCase().includes(term.value.trim().toLowerCase())))
const allPoints=computed(()=>catalog.value.flatMap(coursePoints))
const tags=ref<IndustryTag[]>([]),tagError=ref(''),tagLoading=ref(false),tagRead=ref(0)
const actionError=ref(''),note=ref(''),working=ref(false),mode=ref<'system'|'course'>(),preview=ref<HTMLDialogElement>()
const api=computed(()=>`/scopes/${route.params.scopeId}` as const)
watch([api,()=>session.accessToken],()=>{mode.value=undefined;term.value='';actionError.value='';note.value='';preview.value?.close()})
watch([api,systemId,()=>session.accessToken,tagRead],async ([base,id,token],_,cleanup)=>{
  let active=true;cleanup(()=>{active=false})
  tags.value=[];tagError.value='';tagLoading.value=!!id
  if(!id || !token) return
  try {
    const list=await request<string[]>(`${base}/course-systems/${id}/tags`,{accessToken:token})
    if(!Array.isArray(list)) throw new Error('标签响应无效')
    const options=await industryTags(list)
    if(active) tags.value=options
  } catch(e) {if(active)tagError.value=String(e)} finally {if(active)tagLoading.value=false}
},{immediate:true})
const linkedTags=computed(()=>new Set(allPoints.value.flatMap(p=>relatedTags(p,tags.value))))
const changes=computed(()=>tags.value.filter(t=>!linkedTags.value.has(t)))
const coverage=computed(()=>allPoints.value.length && tags.value.length ? (100*allPoints.value.filter(p=>relatedTags(p,tags.value).length).length/allPoints.value.length).toFixed(1)+'%' : '—')
const pending=computed(()=>queue.value.filter(d=>d.status!=='APPROVED'))
const changedByCourse=computed(()=>{
  const changes=new Map<string,Set<string>>()
  const published=new Map(courses.rows.value.map(c=>[c.id,c]))
  for(const d of pending.value) {
    const codes=changes.get(d.courseId) ?? new Set<string>()
    for(const code of changedPointCodes(d,published.get(d.courseId))) codes.add(code)
    changes.set(d.courseId,codes)
  }
  return changes
})
const pendingPoints=computed(()=>Array.from(changedByCourse.value.values()).reduce((count,codes)=>count+codes.size,0))
const reviewPoints=computed(()=>changedByCourse.value.get(String(selected.value && courseKey(selected.value))) ?? new Set<string>())
const unavailable=computed(()=>loading.value || courses.loading.value || systems.loading.value || !!readError.value)
const readError=computed(()=>error.value || courses.error.value || systems.error.value)
const stateName=(c:Course)=>'status' in c ? statusName[String(c.status)] : '已发布'
const courseKey=(c:Course)=>'courseId' in c ? c.courseId : c.id
const dest=(c:Course)=>'courseId' in c ? {id:c.id} : {course:c.id}
const colors=['#196498','#3286ad','#4c9f96','#7cb1c8','#b8d1e1']
const totalHours=computed(()=>syllabus.value.units.reduce((sum,unit)=>sum+unit.hours,0))
function reload(){refresh.value++;courses.refresh.value++;systems.refresh.value++;tagRead.value++}
function open(modeValue:'system'|'course'){actionError.value='';note.value='';mode.value=modeValue}
function selectSystem(id:string){term.value='';note.value='';actionError.value='';void router.push({query:{system:id}})}
async function post(resource:string,body:object,success:(result:unknown)=>Promise<void>|void) {
  const base=api.value,token=session.accessToken,id=systemId.value
  if(!token || working.value) return
  working.value=true;actionError.value='';note.value=''
  try {
    const result=await request(`${base}/${resource}`,{method:'POST',accessToken:token,body})
    if(base===api.value && token===session.accessToken && id===systemId.value) await success(result)
  } catch(e) {
    if(base===api.value && token===session.accessToken) {
      actionError.value=e instanceof HttpError && e.status===409 ? '记录重复或版本已改变，请核对名称、编码或刷新当前记录。' : String(e)
      if(e instanceof HttpError && e.status===401)session.invalidateSession(token)
    }
  } finally {working.value=false}
}
function receipt(result:unknown) {
  if(!result || typeof result!=='object' || !('id' in result) || typeof result.id!=='string') throw new Error('服务未返回记录编号')
  return result.id
}
async function save(body:object) {
  const creating=mode.value==='system'
  await post(creating?'course-systems':`course-systems/${systemId.value}/courses`,body,async result=>{
    const id=receipt(result);mode.value=undefined
    await router.push({query:creating?{system:id}:{system:systemId.value,id}})
    if(creating) systems.refresh.value++;else refresh.value++
    note.value=creating?'课程体系已创建。':'课程草稿已保存。'
  })
}
async function sync() {
  if(!system.value) return
  await post(`course-systems/${systemId.value}/tags`,{version:system.value.tagRevision},result=>{
    if(!Array.isArray(result))throw new Error('同步回执无效')
    note.value=`已同步 ${result.length} 个当前教学用途可见的产业技能标签。`
    systems.refresh.value++;tagRead.value++
  })
}
const requestedPoint=ref<{id:string;name:string}>()
async function editCourse(point:string|null=null){
  const c=selected.value
  if(!c) return
  async function go(id:string){
    requestedPoint.value=point===null ? undefined : {id,name:point}
    await router.push({query:{id,system:systemId.value},hash:'#course-review'})
    await nextTick();document.getElementById('course-review')?.scrollIntoView({block:'start'})
  }
  if('courseId' in c){
    if((c as Draft).status==='PENDING') note.value='课程正在审批中，审核结束后可继续更新。'
    await go(c.id);return
  }
  await post(`courses/${c.id}/drafts`,{version:c.version},async result=>{
    const id=receipt(result)
    if(!drafts.value.some(d=>d.id===id)) refresh.value++
    await go(id)
  })
}
async function transition(body:object){
  if(draft.value && await write(draft.value.id,body))courses.refresh.value++
}
const previewOpen=ref(false)
async function showOutline(){previewOpen.value=true;await nextTick();preview.value?.showModal()}
const outline=computed(()=>selected.value?outlineText(selected.value,context.value,stateName(selected.value),tags.value):'')
function download(){
  if(!selected.value)return
  const url=URL.createObjectURL(new Blob(['\uFEFF',outline.value],{type:'text/plain;charset=utf-8'}))
  const link=document.createElement('a');link.href=url;link.download=selected.value.name+'-课程大纲.txt';link.click()
  setTimeout(()=>URL.revokeObjectURL(url),1000)
}
</script>
<template>
<div class="courses">
  <Teleport defer to="#course-shell-version"><span v-if="system">课程体系版本 {{system.version}}　<span class="tag">{{system.academicYear}} 学年</span></span></Teleport>
  <Teleport defer to="#course-shell-info"><div class="spread"><span>课程体系版本</span><b>{{system?.version || '—'}}</b></div><small>{{system?.major || '历史课程目录'}}</small><small>{{system?.academicYear || '—'}} 学年</small></Teleport>
  <header class="page-head"><div><div class="kicker"><span class="tag">课程治理</span>课程 → 知识技能点 → 能力目标 → 产业技能标签</div>
    <h1 aria-label="课程与技能点">课程体系与知识技能点</h1><p>维护专业课程、课程大纲与知识技能点，追踪产业技能变化对课程内容的更新提示。</p></div>
    <div class="actions"><button class="btn" @click="open('system')"><i class="ico" data-i="folder-plus"/>新建课程体系</button>
      <button class="btn accent" :disabled="!teacher || !system" :title="!teacher?'需教师角色':!system?'请先创建或选择课程体系':''" @click="open('course')"><i class="ico" data-i="circle-plus"/>新增课程</button>
      <button class="btn" :disabled="!selected" @click="download"><i class="ico" data-i="download"/>导出课程大纲</button>
      <button class="btn primary" :disabled="working || !system" @click="sync"><i class="ico" data-i="refresh-cw"/>同步产业技能标签</button></div>
  </header>
  <div class="system-bar"><span class="system-icon"><i class="ico" data-i="book-open"/></span><div><b>{{system ? system.major+' · '+system.academicYear+' 学年课程体系' : legacy?'历史课程目录':'课程体系'}}</b>
    <small>{{system?'版本 '+system.version+' · '+(system.notes || '当前专业培养方案'):legacy?'已登记的历史课程':'创建后可按专业、学年与版本切换查看'}}</small></div>
    <div class="system-tools"><label><i class="ico" data-i="filter"/> 课程体系筛选 <select :value="systemId" :disabled="working" @change="selectSystem(($event.target as HTMLSelectElement).value)">
      <option v-if="legacy || !systems.rows.value.length" value="">{{legacy?'历史课程':'暂无课程体系'}}</option><option v-for="s in systems.rows.value" :key="s.id" :value="s.id">{{s.major}} · {{s.academicYear}} 学年 · {{s.version}}</option></select></label>
      <span>知识点标签关联率 {{coverage}}</span><span><i class="ico" data-i="clock-3"/> 最近同步 {{system?.syncedAt?.slice(0,10) || '—'}}</span></div>
  </div>
  <p v-if="readError || tagError || (actionError && !mode)" class="feedback" role="alert">{{readError || tagError || actionError}} <button class="btn" @click="reload">重新查询</button></p>
  <p v-if="note" role="status" class="feedback success">{{note}}</p>
  <div class="stats">
    <div><span>课程总数<i class="ico" data-i="book-open"/></span><strong>{{unavailable?'—':catalog.length}}</strong> 门<small>核心 {{catalog.filter(c=>c.category===categories[0]).length}} · 方向 {{catalog.filter(c=>c.category===categories[1]).length}} · 实践 {{catalog.filter(c=>c.category===categories[2]).length}}</small></div>
    <div><span>知识技能点<i class="ico" data-i="list-checks"/></span><strong>{{unavailable?'—':allPoints.length}}</strong> 项<small>当前目录内的课程知识技能点</small></div>
    <div><span>待更新技能点<i class="ico" data-i="triangle-alert"/></span><strong>{{unavailable?'—':pendingPoints}}</strong> 项<small>待处理课程草稿 {{pending.length}} 份</small></div>
  </div>
  <div class="catalog-layout">
    <section class="panel catalog"><header><div class="spread"><div><h2>课程目录</h2><small>{{context}}</small></div><button class="iconbtn" aria-label="从目录新增课程" :disabled="!teacher || !system" @click="open('course')"><i class="ico" data-i="circle-plus"/></button></div>
      <label class="find"><i class="ico" data-i="search"/><input v-model="term" aria-label="筛选课程名称或编码" placeholder="筛选课程名称 / 编码"></label></header>
      <div class="catalog-list"><template v-for="group in categories" :key="group">
        <div v-if="filtered.some(c=>(c.category || '历史课程')===group)" class="group">{{group}}　{{filtered.filter(c=>(c.category || '历史课程')===group).length}}</div>
        <RouterLink v-for="c in filtered.filter(c=>(c.category || '历史课程')===group)" :key="String(courseKey(c))" :to="{query:dest(c)}" :class="['entry',{chosen:selected && courseKey(c)===courseKey(selected)}]" :aria-label="('courseId' in c?'查看课程草稿 ':'查看生效课程 ')+c.name">
          <span class="entry-dot"></span><div><b>{{c.name}}</b><small>{{c.code || c.id}} · {{c.credits ?? '—'}} 学分 · {{c.hours ?? '—'}} 学时</small></div><span v-if="'courseId' in c" class="tag amber">{{stateName(c)}}</span></RouterLink>
      </template><p v-if="!filtered.length" class="empty">{{unavailable?'课程数据待载入':term?'没有匹配的课程。':'当前目录暂无课程。'}}</p></div>
      <footer>共 {{catalog.length}} 门课程 · 支持课程与知识编码定位</footer>
    </section>
    <section class="panel detail"><h2 class="sr-only">生效课程</h2><template v-if="selected">
      <header class="spread"><div><div class="kicker"><span class="tag">{{selected.category || '历史课程'}}</span>课程编码 {{selected.code || courseKey(selected)}} <span class="tag green">{{stateName(selected)}}</span></div>
        <h2>{{selected.name}}</h2><small>课程负责人 · {{selected.owner || '未登记'}}</small></div>
        <div class="actions"><button class="btn" @click="showOutline">预览大纲</button><button class="btn primary" :disabled="!teacher || working" @click="editCourse()">{{'courseId' in selected?'编辑草稿':'发起更新'}}</button></div></header>
      <div class="detail-body"><p v-if="selected && 'courseId' in selected" class="draft-note">当前选择暂无生效版本。</p><div class="objective"><i class="ico" data-i="target"/><div><b>课程定位与能力目标</b><p>{{selected.body || '尚未填写课程定位与能力目标。'}}</p></div></div>
        <div class="mini-stats"><div>学分 / 学时<b>{{selected.credits ?? '—'}} / {{selected.hours ?? '—'}}</b></div><div>开课学期<b>{{selected.semester?'第 '+selected.semester+' 学期':'—'}}</b></div><div>知识技能点<b>{{points.length}} 项</b></div><div>产业技能标签<b>{{new Set(points.flatMap(p=>relatedTags(p,tags))).size}} 个</b></div></div>
        <div class="spread"><div class="inline"><h3>知识技能点</h3><span v-if="reviewPoints.size" class="tag amber">{{reviewPoints.size}} 项待更新</span></div><button class="text-btn" :disabled="!teacher || working" @click="editCourse('')">新增技能点</button></div>
        <div class="table-scroll"><table><thead><tr><th>编码</th><th>知识技能点</th><th>所属模块</th><th>能力目标</th><th>关联技能标签</th></tr></thead>
          <tbody><tr v-for="p in points" :key="p.code" :class="{pending:reviewPoints.has(p.code)}"><td><code>{{p.code}}</code></td><td>{{p.name}}</td><td>{{p.module || '—'}}</td><td>{{p.goal || '—'}}</td><td><span v-for="t in relatedTags(p,tags)" :key="t.id" class="tag">{{t.name}}</span></td></tr></tbody></table>
          <p v-if="!points.length" class="empty">尚未登记知识技能点。</p></div>
        <footer class="spread"><span>展示 {{points.length}} 个知识技能点 · {{'courseId' in selected?'草稿版本':'生效版本'}} {{selected.version}}</span><RouterLink :to="{name:'advice',params:route.params}">查看关联调整建议</RouterLink></footer>
      </div></template><div v-else class="empty"><h2>课程详情</h2><p>{{unavailable?'正在读取课程…':'选择目录中的课程查看大纲与知识技能点。'}}</p></div></section>
  </div>
  <div class="lower-layout"><section class="panel lower"><h3>课程单元与课时结构</h3><small>{{selected?.name || '课程大纲'}} · {{selected?.hours ?? '—'}} 学时 · {{syllabus.units.length}} 个教学单元</small>
    <div v-if="totalHours" class="hours-bar"><span v-for="(u,i) in syllabus.units" :key="i" :style="{flex:u.hours,background:colors[i%colors.length]}"/></div>
    <ul><li v-for="(u,i) in syllabus.units" :key="i"><span><i :style="{background:colors[i%colors.length]}"/>{{u.name}}</span>{{u.hours}} 学时 · {{(100*u.hours/totalHours).toFixed(1)}}%</li></ul>
    <p v-if="!syllabus.units.length" class="empty">尚未登记教学单元与课时。</p></section>
    <section class="panel lower updates"><div class="spread"><h3>技能变化对课程更新提示</h3><span class="tag amber">{{changes.length}} 项</span></div><small>依据最近同步的已确认产业技能标签</small>
      <div v-for="t in changes" :key="t.id" class="change"><b>{{t.name}}</b><p>当前体系尚无关联的知识技能点，可核对课程内容。</p><button v-if="selected && teacher" class="btn" :disabled="working" @click="editCourse(t.name)">生成更新任务</button></div>
      <p v-if="!changes.length" class="empty">{{tagLoading?'正在读取标签…':tags.length?'当前同步标签均有关联技能点。':'暂无可用的已同步标签。'}}</p></section>
  </div>
  <section id="course-review" class="panel review"><h3>课程待办与审批</h3><p v-if="!queue.length" class="empty">{{loading?'正在读取待办…':'当前范围暂无可见待办。'}}</p>
    <article v-for="d in queue" :key="d.id"><div class="spread"><RouterLink :to="{query:{id:d.id},hash:'#course-review'}">{{d.name}}</RouterLink><small>{{statusName[d.status]}} · 草稿版本 {{d.version}}</small></div>
      <CourseDraftEditor v-if="d.id===draft?.id" :draft="d" :scope="String(route.params.scopeId)" :busy="busy" :tags="tags" :context="context" :requested-point="requestedPoint?.id===d.id ? requestedPoint.name : null" @consumed="requestedPoint=undefined" @transition="transition"/></article>
  </section>
  <CourseCreateDialog v-if="mode" :mode="mode" :context="context" :busy="working" :error="actionError" @close="mode=undefined;actionError=''" @save="save"/>
  <dialog v-if="previewOpen" ref="preview" @close="previewOpen=false" class="preview" aria-label="课程大纲"><div class="spread"><h2>课程大纲</h2><button class="btn" @click="preview?.close()">关闭</button></div><pre>{{outline}}</pre><button class="btn primary" @click="download">下载大纲</button></dialog>
</div></template>
<style scoped src="../../workspace/workspace.css"></style>
<style scoped src="../../workspace/assets/icons.css"></style>
<style scoped src="./courses.css"></style>
