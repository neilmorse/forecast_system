<script setup lang="ts">
import { computed,ref,watch } from 'vue'
import {request} from '../../api/http'
import {useWorkflow,statusName} from './useWorkflow'
interface Report {id:string;publicationId:string;title:string;body:string;status:string;reason:string|null;version:string;authorId:string;reviewerId:string|null;publishedAt:string|null}
const {rows,error,loading,busy,refresh,write,path,session,route}=useWorkflow<Report>('reports')
const report=computed(()=>rows.value.find(r=>r.id===route.query.id))
const published=computed(()=>rows.value.filter(r=>r.status==='PUBLISHED'))
const metrics=computed(()=>[
  ['收录报告',rows.value.length,'files'],['待审核',rows.value.filter(r=>r.status==='PENDING').length,'clipboard-check'],
  ['已发布',published.value.length,'book-open'],['引用招聘发布',new Set(rows.value.map(r=>r.publicationId)).size,'database'],
])
const featured=computed(()=>report.value ?? rows.value.find(r=>r.status==='PUBLISHED') ?? rows.value[0])
const analyst=computed(()=>session.session?.roles.includes('DATA_ANALYST'))
const lead=computed(()=>session.session?.roles.includes('PROGRAM_LEAD'))
const edit=computed(()=>report.value && analyst.value && report.value.authorId===session.session?.userId && ['DRAFT','RETURNED'].includes(report.value.status))
const title=ref(''),body=ref(''),evidence=ref(''),reason=ref('')
watch([report,()=>route.params.scopeId],()=>{ title.value=report.value?.title??'';body.value=report.value?.body??'';evidence.value=report.value?.publicationId??String(route.query.publication??'');reason.value='' },{immediate:true})
async function save(action:string) {
  if(await write(report.value?.id,{title:title.value,body:body.value,publicationId:evidence.value,version:report.value?.version,reason:reason.value,action})) {
    if(!report.value){title.value='';body.value='';evidence.value=''}
  }
}
async function download(id?:string) {
  try {
    const blob=await request(id?`${path.value}/${id}/pdf`:`${path.value}/export`,{accessToken:session.accessToken,binaryMediaType:id?'application/pdf':'text/csv'})
    const url=URL.createObjectURL(blob), a=document.createElement('a')
    a.href=url;a.download=id?`报告-${id}.pdf`:'成果台账.csv';a.click();setTimeout(()=>URL.revokeObjectURL(url),1000)
  } catch(e) {error.value=String(e)}
}
</script>
<template><div class="report-workspace"><header class="page-head"><div><div class="kicker"><span class="tag deep">成果输出</span></div><h1>报告与成果</h1><p>查阅人才需求报告，跟踪编制、审核与校内发布记录。</p></div>
<button class="btn primary" @click="download()"><i class="ico" data-i="download" />导出成果台账</button></header>
<p v-if="error" role="alert" class="panel pad">{{ error }} <button class="btn" @click="refresh++">重新查询</button></p>
<section v-if="featured" class="panel report-hero">
  <div class="cover"><small>产业人才智库 · 研究报告</small><strong>{{ featured.title }}</strong><span>报告 {{ featured.id }}　/　第 {{ featured.version }} 版</span></div>
  <div class="report-info"><div class="spread"><span class="tag green">{{ statusName[featured.status] }}</span>
    <RouterLink class="btn" :to="{query:{id:featured.id},hash:'#report-reader'}"><i class="ico" data-i="book-open" />在线阅读</RouterLink></div>
    <div><h2>{{ featured.title }}</h2><p class="excerpt">{{ featured.body }}</p></div>
    <div class="mini-grid"><div class="mini"><span>依据发布编号</span><b>{{ featured.publicationId }}</b></div><div class="mini"><span>编制人</span><b>{{ featured.authorId }}</b></div><div class="mini"><span>报告版本</span><b>V{{ featured.version }}</b></div></div></div>
</section>
<div v-if="!loading && !error" class="grid kpis"><div v-for="([label,value,icon],i) in metrics" :key="label" class="kpi"><div class="spread"><span class="kpi-label">{{ label }}</span><span :class="['iconbox',['','amber','green','purple'][i]]"><i class="ico" :data-i="icon" /></span></div><div class="kpi-value"><strong>{{ value }}</strong><small>{{ i===3?'条':'份' }}</small></div></div></div>
<div class="report-columns"><section class="panel library"><header class="panel-h"><div><h2>报告库</h2><p>当前范围可见的报告</p></div><span v-if="!loading && !error" class="tag">{{ rows.length }} 份</span></header>
<div class="pad">
<p v-if="loading">正在读取报告…</p><p v-else-if="!rows.length && !error">当前范围暂无可见报告。</p>
<article v-for="r in rows" :key="r.id" :class="{active:r.id===report?.id}"><header class="record"><span class="iconbox"><i class="ico" data-i="file-text" /></span><RouterLink :to="{query:{id:r.id}}">{{ r.title }}</RouterLink><small class="tag">{{ statusName[r.status] }} · 版本 {{ r.version }}</small></header>
<div v-if="r.id===report?.id" id="report-reader" class="reader"><h3>报告正文</h3><p>{{ r.body }}</p><p>依据发布编号 {{ r.publicationId }} · 编制人 {{ r.authorId }}</p><p v-if="r.reason">审核人 {{ r.reviewerId }} · {{ r.reason }}</p>
<button class="btn" v-if="r.status==='PUBLISHED'" @click="download(r.id)">下载 PDF</button>
<form v-if="r.status==='PENDING' && lead" @submit.prevent="save('PUBLISH')"><label>审核理由<textarea v-model.trim="reason" required /></label><div class="actions"><button class="btn primary" :disabled="busy">审核发布</button>
<button class="btn" type="button" :disabled="busy || !reason" @click="save('RETURN')">退回报告</button></div></form>
</div></article></div></section>
<section class="panel editor" v-if="analyst && (!route.query.id || edit)"><header class="panel-h"><div><h2>{{ edit?'编辑报告':'编制报告' }}</h2><p>以招聘发布为依据记录分析结论。</p></div></header><form class="pad" @submit.prevent="save(edit?'SAVE':'CREATE')">
<label>报告标题<input v-model.trim="title" required maxlength="191"></label><label>依据发布编号<input v-model.trim="evidence" required pattern="[1-9][0-9]*" :readonly="!!edit"></label>
<label>报告正文<textarea v-model.trim="body" required rows="6" maxlength="12000" /></label><div class="actions"><button class="btn primary" :disabled="busy">保存草稿</button><button v-if="edit" type="button" :disabled="busy || !title || !body" @click="save('SUBMIT')">提交审核</button></div></form></section>
<section v-else-if="report" class="panel"><header class="panel-h"><div><h2>报告档案</h2><p>编审与发布记录</p></div></header><dl class="archive pad"><dt>当前状态</dt><dd>{{ statusName[report.status] }}</dd><dt>审核人</dt><dd>{{ report.reviewerId??'待审核' }}</dd><dt>发布时间</dt><dd>{{ report.publishedAt??'待发布' }}</dd></dl><RouterLink v-if="analyst" class="btn new-report" :to="{query:{}}">编制新报告</RouterLink></section>
</div>
<section v-if="published.length" class="panel ledger"><header class="panel-h"><div><h2>建设成果台账</h2><p>当前授权范围已发布的报告</p></div></header><div class="ledger-table"><table><thead><tr><th>成果名称</th><th>依据发布编号</th><th>审核人</th><th>版本</th><th>发布日期</th></tr></thead><tbody><tr v-for="r in published" :key="r.id"><td>{{ r.title }}</td><td>{{ r.publicationId }}</td><td>{{ r.reviewerId }}</td><td>V{{ r.version }}</td><td>{{ r.publishedAt?.slice(0,10) }}</td></tr></tbody></table></div></section></div></template>
<style scoped src="../../workspace/workspace.css"></style>
<style scoped src="../../workspace/assets/icons.css"></style>
<style scoped>
.ledger {margin-top:16px;overflow:hidden}.ledger-table{overflow:auto}.cover {background:radial-gradient(circle at 96% 0%,transparent 0 38%,#74a7c128 38.3% 38.7%,transparent 39%),linear-gradient(135deg,#123650,#155680);color:#f4fbff;display:grid;align-content:space-between;gap:18px;min-height:215px;padding:24px}
.cover small,.cover span {color:#c5deed;letter-spacing:.09em;font-size:11px}.cover strong{font-size:clamp(18px,1.5vw,26px);line-height:1.45;overflow-wrap:anywhere}.excerpt{color:var(--muted);display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical;overflow:hidden}
.report-columns{display:grid;grid-template-columns:minmax(0,1.25fr) minmax(0,1fr);gap:16px;align-items:start}.library:only-child{grid-column:1/-1}
.record{display:flex;gap:9px;align-items:center;flex-wrap:wrap}.record a{flex:1;min-width:8em;font-weight:650}.library article{border-bottom:1px solid var(--line);padding:12px 0}.library article:first-child{padding-top:0}.library article:last-child{border-bottom:0}.reader{border-top:1px solid var(--line);margin-top:14px;padding-top:16px}.reader p{white-space:pre-wrap;margin:8px 0;overflow-wrap:anywhere}.reader p:first-of-type{line-height:1.9}
form{display:grid;gap:12px}label{display:grid;gap:5px;font-weight:600;font-size:13px}input,textarea{width:100%;margin:0;padding:8px}.archive{display:grid;grid-template-columns:auto 1fr;gap:8px}.archive dd{margin:0;overflow-wrap:anywhere}.new-report{margin:0 16px 16px}.mini-grid{grid-template-columns:repeat(3,minmax(0,1fr))}
@media(max-width:840px){.report-columns{grid-template-columns:minmax(0,1fr)}.cover{min-height:140px}}
</style>
