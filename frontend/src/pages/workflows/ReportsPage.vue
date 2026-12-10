<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { HttpError, request } from '../../api/http'
import PublicationChart from '../../components/PublicationChart.vue'
import cover from '../../workspace/assets/report-cover.webp'
import { useWorkflow, statusName } from './useWorkflow'
import { useReportOverview, type Report } from './report-overview'

const { rows, error, loading, busy, refresh, write, path, session, route } = useWorkflow<Report>('reports')
const router = useRouter()
const report = computed(() => rows.value.find(r => r.id === route.query.id))
const published = computed(() => rows.value.filter(r => r.status === 'PUBLISHED').sort((a,b) => (b.publishedAt ?? '').localeCompare(a.publishedAt ?? '')))
const featured = computed(() => report.value ?? published.value[0] ?? rows.value[0])
const { year, years, annual, series, progress, teaching, error: teachingError, retry } = useReportOverview(() => String(route.params.scopeId), session, published)
const analyst = computed(() => session.session?.roles.includes('DATA_ANALYST'))
const lead = computed(() => session.session?.roles.includes('PROGRAM_LEAD'))
const edit = computed(() => report.value && analyst.value && report.value.authorId === session.session?.userId && ['DRAFT','RETURNED'].includes(report.value.status))
const title = ref(''), body = ref(''), evidence = ref(''), reason = ref('')
const feedback = ref(''), fileError = ref('')
const reader = ref<HTMLElement>(), archive = ref<HTMLDialogElement>()
const archiveTerm = ref('')
const query = computed(() => String(route.query.q ?? '').trim().toLowerCase())
const matches = (r:Report, q:string) => r.title.toLowerCase().includes(q) || r.id.includes(q)
const library = computed(() => rows.value.filter(r => matches(r,query.value)))
const archiveRows = computed(() => rows.value.filter(r => matches(r,archiveTerm.value.trim().toLowerCase())))
const ledger = computed(() => published.value.filter(r => matches(r,query.value)))
const target = (r:Report) => ({query:{...route.query,id:r.id},hash:'#report-reader'})
const tone = (r?:Report) => r?.status === 'PUBLISHED' ? 'green' : r?.status === 'PENDING' || r?.status === 'RETURNED' ? 'amber' : ''
const ratio = (n:number,total:number) => total ? String(Number((100*n/total).toFixed(1))) : '—'
const ready = computed(() => !loading.value && !error.value)
const pending = computed(() => rows.value.filter(r => r.status === 'PENDING').length)
const unavailable = computed(() => !teaching.value ? '仅教学授权范围可见' : teachingError.value ? '读取失败' : '读取中…')
const metrics = computed(() => {
  const p = progress.value
  return [
    {label:'年度汇总报告',value:ready.value ? annual.value.length : '—',unit:'份',note:ready.value ? year+' 年已发布 · 当前待审核 '+pending.value+' 份' : '读取报告记录',icon:'file-text'},
    {label:'调整建议执行率',value:p ? ratio(p.advice,p.accepted) : '—',unit:'%',note:p ? p.advice+' / '+p.accepted+' 条已采纳建议有生效课程' : unavailable.value,icon:'chart-no-axes-combined'},
    {label:'课程更新完成率',value:p ? ratio(p.completed,p.drafts) : '—',unit:'%',note:p ? p.completed+' / '+p.drafts+' 份课程草稿已批准' : unavailable.value,icon:'book-open'},
    {label:'实践项目成果',value:'—',unit:'个',note:'尚无可用的实践项目统计',icon:'briefcase-business'},
  ]
})
const chartPoints = computed<[string,number][]>(() => years.map((y,i) => [y+' 年',series.value[0].values[i]]))
const conclusions = computed(() => {
  const r = featured.value
  if (!r) return []
  const excerpts = r.body.split(/\n+/).map(s => s.trim()).filter(Boolean).slice(0,4)
  const items = excerpts.map((detail,i) => ({title:i ? '报告结论 '+(i+1) : r.title,detail,badge:'正文摘录',percent:null as number | null}))
  items.push({title:'结论引用的岗位依据',detail:'本报告引用招聘发布 '+r.publicationId+'，可按发布编号复核分析依据。',badge:'依据 '+r.publicationId,percent:null})
  const p = progress.value
  if (p) {
    items.push({title:'课程更新与审核进展',detail:'当前可见的 '+p.drafts+' 份课程草稿中，'+p.completed+' 份已通过审批。',badge:p.completed+' / '+p.drafts,percent:p.drafts ? 100*p.completed/p.drafts : null},
      {title:'专业调整建议执行情况',detail:'已采纳建议中有 '+p.advice+' 条已关联到获批的课程更新。',badge:p.advice+' / '+p.accepted,percent:p.accepted ? 100*p.advice/p.accepted : null})
  } else {
    items.push({title:'年度报告发布情况',detail:year+' 年共发布 '+annual.value.length+' 份报告。',badge:year+' 年',percent:null},
      {title:'报告评审结果',detail:r.reason || statusName[r.status],badge:statusName[r.status],percent:null})
  }
  return items.slice(0,4)
})
const reviewSteps = computed(() => {
  const r = featured.value
  const submitted = !!r && r.status !== 'DRAFT', done = r?.status === 'PUBLISHED', returned = r?.status === 'RETURNED'
  return [
    {label:'报告编制',note:r ? '编制人 '+r.authorId : '等待编制',state:r ? '已建稿':'待开始'},
    {label:'提交校内审核',note:submitted ? '已提交负责人审核' : '分析员确认后提交',state:submitted ? '已提交':'待提交'},
    {label:'专业负责人评审',note:r?.reason || '核对报告结论与岗位依据',state:done ? '已通过' : returned ? '已退回' : r?.status==='PENDING' ? '进行中':'待审核'},
    {label:'成果发布与归档',note:r?.publishedAt?.slice(0,10) || '审核通过后发布',state:done ? '已发布':'待发布'},
  ]
})

watch([report, () => route.params.scopeId, () => route.query.publication], () => {
  title.value = report.value?.title ?? ''; body.value = report.value?.body ?? ''
  evidence.value = report.value?.publicationId ?? String(route.query.publication ?? ''); reason.value = ''
}, {immediate:true})
watch([() => route.fullPath, report], async () => {
  feedback.value = ''; fileError.value = ''
  if (report.value && route.hash === '#report-reader') { await nextTick(); reader.value?.scrollIntoView({block:'start'}) }
}, {immediate:true})
watch(() => route.params.scopeId, () => { archive.value?.close(); archiveTerm.value = '' })
async function save(action:string) {
  const id = report.value?.id
  if (await write(id,{title:title.value,body:body.value,publicationId:evidence.value,version:report.value?.version,reason:reason.value,action}) && !id) {
    title.value=''; body.value=''; evidence.value=''
  }
}
async function download(id?:string) {
  const token = session.accessToken, resource = path.value
  fileError.value = ''
  try {
    const blob = await request(id ? `${resource}/${id}/pdf` : `${resource}/export`, {accessToken:token,binaryMediaType:id?'application/pdf':'text/csv'})
    if (resource !== path.value || token !== session.accessToken) return
    const url = URL.createObjectURL(blob), link = document.createElement('a')
    link.href=url; link.download=id ? '报告-'+id+'.pdf' : '成果台账.csv'; link.click()
    setTimeout(() => URL.revokeObjectURL(url),1000)
  } catch(e) {
    if (resource === path.value && token === session.accessToken) {
      fileError.value = e instanceof Error ? e.message : '文件下载失败'
      if (e instanceof HttpError && e.status === 401 && token) session.invalidateSession(token)
    }
  }
}
function openArchive() { archiveTerm.value = query.value; archive.value?.showModal() }
async function copyReview() {
  if (!featured.value || featured.value.status !== 'PUBLISHED') return
  const url = new URL(router.resolve({path:route.path,query:{id:featured.value.id},hash:'#report-reader'}).href,location.origin)
  try { await navigator.clipboard.writeText(url.href); feedback.value='已复制校内评审链接。' }
  catch { feedback.value='请复制校内评审链接：'+url.href }
}
function setSearch(value:string) { void router.replace({query:{...route.query,q:value || undefined}}) }
</script>

<template>
<div class="reports">
  <Teleport defer to="#report-shell-version"><span>评审视图 · {{year}} 年度</span></Teleport>
  <Teleport defer to="#report-shell-info"><div class="spread"><span>评审视图</span><b>校内可见</b></div><small>年度报告 {{ ready ? annual.length : '—' }} 份</small><small>当前授权范围 · {{route.params.scopeId}}</small></Teleport>
  <header class="page-head"><div><div class="kicker"><span class="tag">成果输出</span> 汇总报告 · 年度建设 · 建设成效 · 评审留痕</div><h1>报告与成果</h1><p>汇总产业人才需求分析、专业动态调整建议及年度建设成果，供校内查阅与评审。</p></div>
    <button class="btn primary" :disabled="!published.length" :title="published[0] ? '导出最新发布稿：'+published[0].title : '暂无已发布报告'" @click="download(published[0]?.id)"><i class="ico" data-i="download"/>导出汇总报告</button></header>
  <p v-if="error" class="notice" role="alert">{{error}} <button class="btn" @click="refresh++">重新查询</button></p>
  <p v-if="ready && route.query.id && !report" class="notice" role="status">当前范围内找不到所选报告。 <RouterLink :to="{query:{}}">返回报告总览</RouterLink></p>
  <p v-if="fileError" class="notice" role="alert">{{fileError}}</p>
  <section class="panel report-hero"><div class="cover-frame"><div class="cover-art"><img :src="cover" alt="产业人才需求与专业建设分析报告栏目封面" class="report-cover"><b class="cover-year">{{featured?.publishedAt?.slice(0,4) || year}}</b><span class="cover-date">{{featured?.publishedAt ? '发布日期 '+featured.publishedAt.slice(0,10) : '校内报告 · 编审资料'}}</span></div></div>
    <div class="report-info"><div class="spread hero-top"><div class="tags"><span class="tag" :class="tone(featured)">{{ featured ? statusName[featured.status] : '报告汇总' }}</span><template v-if="featured"><span class="tag">汇总版 V{{featured.version}}</span><small>报告编号 RPT-{{featured.id}}</small></template></div>
      <div class="actions"><RouterLink v-if="featured" class="btn" :to="target(featured)">在线阅读</RouterLink><button class="btn primary" :disabled="featured?.status!=='PUBLISHED'" @click="download(featured?.id)"><i class="ico" data-i="download"/>下载 PDF</button></div></div>
      <div><h2>{{featured?.title || (loading ? '正在读取报告…' : error ? '报告读取失败' : '年度人才需求与专业建设分析报告')}}</h2><p class="excerpt">{{featured?.body || (ready ? '本范围的报告将在编制、审核后汇总展示。':'正在获取报告信息。')}}</p></div>
      <div class="facts"><div v-for="[k,v] in [['报告版本',featured ? 'V'+featured.version : '—'],['依据发布编号',featured?.publicationId],['发布时间',featured?.publishedAt?.slice(0,10)],['评审状态',featured && statusName[featured.status]]]" :key="k"><small>{{k}}</small><strong>{{v || '—'}}</strong></div></div>
      <footer class="spread"><span><i class="ico" data-i="users"/> {{featured ? '编制人 '+featured.authorId : '报告编制'}} <span v-if="featured?.reviewerId"> · 审核人 {{featured.reviewerId}}</span></span><span><i class="ico" data-i="shield-check"/> 按校内授权范围访问</span></footer>
    </div></section>

  <div class="report-kpis"><article v-for="(m,i) in metrics" :key="m.label" :class="'color-'+i"><header class="spread"><span>{{m.label}}</span><i class="ico" :data-i="m.icon"/></header><div><strong>{{m.value}}</strong> {{m.unit}}</div><small>{{m.note}}</small></article></div>
  <p class="notice" v-if="teachingError" role="alert">教学建设数据读取失败 · {{teachingError}} <button class="btn" @click="retry++">重试</button></p>
  <div class="major-grid">
    <section class="panel conclusions"><header class="panel-h"><div><h2>年度关键结论</h2><p>产业需求、技能结构与专业建设的核心判断</p></div><RouterLink v-if="session.canAnalyze && featured" :to="{name:'industry-analysis',params:route.params,query:{publication:featured.publicationId}}">查看分析依据 ›</RouterLink></header>
      <ol v-if="conclusions.length"><li v-for="(item,i) in conclusions" :key="i" :class="'color-'+i"><b class="index">{{String(i+1).padStart(2,'0')}}</b><div><header class="spread"><h3>{{item.title}}</h3><span class="tag">{{item.badge}}</span></header><p>{{item.detail}}</p><div v-if="item.percent!==null" class="meter"><i :style="{width:item.percent+'%'}"/></div></div></li></ol>
      <p v-else class="empty">暂无可展示的报告结论。</p></section>
    <section class="panel library"><header class="panel-h"><div><h2>年度报告库</h2></div><span class="tag">{{ready ? library.length : '—'}} 份</span></header>
      <label class="mobile-search"><i class="ico" data-i="search"/><input type="search" aria-label="筛选报告与成果" placeholder="搜索报告 / 成果名称" :value="query" @input="setSearch(($event.target as HTMLInputElement).value)"></label>
      <div class="book-list"><article v-for="(r,i) in library.slice(0,4)" :key="r.id"><i class="ico book" :class="'color-'+i" :data-i="['file-text','chart-column-increasing','chart-no-axes-combined','book-open'][i]"/><div><RouterLink :to="target(r)">{{r.title}}</RouterLink><small><span class="tag" :class="tone(r)">{{statusName[r.status]}} · 版本 {{r.version}}</span></small></div>
        <button class="icon-download" :disabled="r.status!=='PUBLISHED'" :aria-label="'下载报告 '+r.title" @click="download(r.id)"><i class="ico" data-i="download"/></button></article>
        <p v-if="!library.length" class="empty">{{loading ? '正在读取报告…' : error ? '报告库暂不可用。' : query ? '没有匹配的报告。' : '当前范围暂无可见报告。'}}</p></div>
      <button class="btn subtle wide" @click="openArchive">进入报告归档中心</button></section>
  </div>

  <div class="outcome-grid"><section class="panel trend"><header class="panel-h"><div><h2>近三年专业建设成效</h2><p>按发布年度与当前课程版本生效年度统计</p></div><span class="tag">{{years[0]}}—{{year}}</span></header>
    <div class="legend"><span v-for="s in series" :key="s.name"><i :style="{background:s.color}"/>{{s.name}}</span></div>
    <div class="chart"><PublicationChart v-if="ready" bars :points="chartPoints" :series="series" :label="years.map((y,i)=>y+'年 '+series.map(s=>s.name+s.values[i]).join('、')).join('；')"/><span v-else>建设成效数据待载入</span></div>
    <footer class="trend-totals"><div v-for="s in series" :key="s.name"><small>{{s.name}}合计</small><strong>{{ready ? s.values.reduce((a,b)=>a+b,0) : '—'}} {{s.name==='生效课程'?'门':s.name==='知识技能点'?'项':'份'}}</strong></div></footer></section>
    <section class="panel review"><header class="panel-h"><div><h2>评审与发布</h2></div><span class="tag" :class="tone(featured)">{{featured ? statusName[featured.status] : '待编制'}}</span></header>
      <ol><li v-for="(step,i) in reviewSteps" :key="step.label"><span class="step-mark" :class="{done:step.state.startsWith('已') && step.state!=='已退回',active:step.state==='进行中'}">{{i+1}}</span><div><b>{{step.label}}</b><small>{{step.note}}</small></div><small>{{step.state}}</small></li></ol>
      <div class="access-box"><small>校内评审访问</small><div class="spread"><b>{{featured ? 'RPT-'+featured.id : '暂无报告'}}</b><button :disabled="featured?.status!=='PUBLISHED'" @click="copyReview">复制评审链接</button></div><small>登录后可在授权范围内阅读已发布稿、下载 PDF</small><p v-if="feedback" role="status">{{feedback}}</p></div></section></div>
  <section class="panel ledger"><header class="panel-h"><div><h2>年度建设成果台账</h2><p>当前范围已发布的建设成果报告</p></div><div class="actions"><button class="btn" @click="download()">导出成果台账</button><RouterLink v-if="teaching" class="btn subtle" :to="{name:'advice',params:route.params}">查看年度建议 ›</RouterLink></div></header>
    <div class="table-scroll"><table><thead><tr><th>成果类别</th><th>成果名称</th><th>岗位依据</th><th>版本</th><th>编制人</th><th>审核人</th><th>发布日期</th><th>状态</th></tr></thead><tbody><tr v-for="r in ledger" :key="r.id"><td><span class="tag">研究报告</span></td><td>{{r.title}}</td><td>{{r.publicationId}}</td><td>V{{r.version}}</td><td>{{r.authorId}}</td><td>{{r.reviewerId}}</td><td>{{r.publishedAt?.slice(0,10)}}</td><td><span class="tag green">已发布</span></td></tr></tbody></table></div>
    <p v-if="!ledger.length" class="empty">{{ready ? query ? '没有匹配的成果。' : '暂无已发布成果。' : '成果记录待载入'}}</p><footer>成果台账按已发布版本归集 · 共 {{ready ? ledger.length : '—'}} 份</footer></section>

  <section v-if="report" id="report-reader" ref="reader" class="panel work-panel"><header class="panel-h"><div><h2>报告正文</h2><p>{{report.title}} · V{{report.version}}</p></div><RouterLink class="btn" :to="{query:{q:route.query.q}}">返回报告总览</RouterLink></header>
    <div class="read-body"><p>{{report.body}}</p><small>依据发布编号 {{report.publicationId}} · 编制人 {{report.authorId}}</small><p v-if="report.reason">审核人 {{report.reviewerId}} · {{report.reason}}</p></div>
    <form v-if="report.status==='PENDING' && lead" @submit.prevent="save('PUBLISH')"><label>审核理由<textarea v-model.trim="reason" required maxlength="4000"/></label><div class="actions"><button class="btn primary" :disabled="busy">审核发布</button><button class="btn" type="button" :disabled="busy || !reason" @click="save('RETURN')">退回报告</button></div></form></section>
  <section v-if="analyst && (!route.query.id || edit)" class="panel work-panel"><header class="panel-h"><div><h2>{{edit ? '编辑报告':'编制报告'}}</h2><p>以招聘发布为依据记录分析结论。</p></div></header>
    <form @submit.prevent="save(edit ? 'SAVE':'CREATE')"><label>报告标题<input v-model.trim="title" required maxlength="191"></label><label>依据发布编号<input v-model.trim="evidence" required pattern="[1-9][0-9]*" :readonly="!!edit"></label><label>报告正文<textarea v-model.trim="body" required rows="5" maxlength="12000"/></label>
      <div class="actions"><button class="btn primary" :disabled="busy">保存草稿</button><button v-if="edit" class="btn" type="button" :disabled="busy || !title || !body" @click="save('SUBMIT')">提交审核</button></div></form></section>
  <RouterLink v-else-if="analyst && route.query.id" class="btn" :to="{query:{}}">编制新报告</RouterLink>
  <footer class="page-footer spread"><span>产业数据库与人才需求预测系统 · 报告与成果</span><span>南京工业职业技术大学 · {{year}} 年度</span></footer>
  <dialog ref="archive" aria-labelledby="archive-heading"><header class="panel-h"><div><h2 id="archive-heading">报告归档中心</h2></div><button class="btn" @click="archive?.close()">关闭</button></header><div class="archive-content"><input v-model="archiveTerm" type="search" aria-label="筛选归档中心报告" placeholder="搜索报告名称或编号"><ul><li v-for="r in archiveRows" :key="r.id"><RouterLink :to="target(r)" @click="archive?.close()">{{r.title}}</RouterLink><span class="tag" :class="tone(r)">{{statusName[r.status]}} · V{{r.version}}</span></li></ul><p v-if="!archiveRows.length">暂无匹配的报告。</p></div></dialog>
</div></template>

<style scoped src="../../workspace/workspace.css"></style>
<style scoped src="../../workspace/assets/icons.css"></style>
<style scoped src="./reports.css"></style>
