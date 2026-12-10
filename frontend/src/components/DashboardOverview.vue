<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRoute } from 'vue-router'
import type { IndustryAnalysis } from '../services/industry-analysis'
import { useSessionStore } from '../stores/session'
import PublicationChart from './PublicationChart.vue'

const props = defineProps<{
  result?: IndustryAnalysis; message: string
  filter: { month: string; region: string; jobFamily: string; city:string; industry:string }
}>()
defineEmits<{ apply: []; retry: [] }>()
const route = useRoute()
const session = useSessionStore()
const scopeLabel = computed(() => session.session?.scopes.find(s => s.id === route.params.scopeId)?.label)
const detail = computed(() => ({name:'industry-analysis', params:route.params, query:route.query}))
const cumulative = ref(true)
const months = computed(() => Object.entries(props.result?.trend ?? {}).filter(([month]) => /^\d{4}-\d{2}$/.test(month)).sort(([a],[b]) => a.localeCompare(b)))
const colors = ['#176ba8','#14947c','#8299b5','#776bbc','#d39847']
const calendar = computed(() => {
  if (months.value.length !== 1) return months.value.map(([month]) => month)
  const month = months.value[0][0]
  const days = Object.values(props.result?.familyDays ?? {}).flatMap(group => Object.keys(group))
  const last = days.reduce((n,day) => Math.max(n,Number(day.slice(-2))),0)
  return Array.from({length:last},(_,i)=>month+'-'+String(i+1).padStart(2,'0'))
})
const series = computed(() => Object.entries(props.result?.familyDays ?? {}).map(([name,days],i) => {
  const bins: Record<string,number> = {}
  for(const [day,n] of Object.entries(days)) {
    const key = months.value.length===1 ? day : day.slice(0,7)
    bins[key]=(bins[key]??0)+n
  }
  let sum=0
  return {name,color:colors[i%colors.length],values:calendar.value.map(key=>{
    const n=bins[key]??0
    sum+=n
    return cumulative.value?sum:n
  })}
}))
const timeline = computed((): [string,number][] => calendar.value.map((date,i) => [date,series.value.reduce((sum,s)=>sum+s.values[i],0)]))
const regions = computed(()=>Object.entries(props.result?.regions ?? {}).sort((a,b)=>b[1]-a[1]))
const options=computed(()=>props.result?.filterOptions)
const locationChoice=computed({
  get:()=>props.filter.city ? 'city:'+props.filter.city : props.filter.region ? 'region:'+props.filter.region : '',
  set:(choice:string)=>{
    props.filter.city=choice.startsWith('city:') ? choice.slice(5) : ''
    props.filter.region=choice.startsWith('region:') ? choice.slice(7) : ''
  },
})
const scopeCaption=computed(()=>[[route.query.region,route.query.city].filter(Boolean).join(' / ')||'全部区域',
  route.query.industry||'全部行业',route.query.jobFamily||'全部岗位族',route.query.month].filter(Boolean).join(' · '))
const brief=ref<HTMLDialogElement>()
function exportDashboard() {
  const r=props.result
  if(!r)return
  const summary={范围:scopeLabel.value,筛选:scopeCaption.value,去重发布:r.publicationCount,已知人数:r.knownHeadcount,人数缺失:r.missingHeadcountCount,可见企业:r.companyCount,技能:r.skills,区域:r.regions,发布月份:r.trend}
  download('产业人才需求看板.json',{...summary,工作城市:r.workCities,岗位原文提及:r.skillMentions})
}
function download(name:string, data:object) {
  const url=URL.createObjectURL(new Blob([JSON.stringify(data,null,2)],{type:'application/json'}))
  const a=document.createElement('a');a.href=url;a.download=name;a.click();setTimeout(()=>URL.revokeObjectURL(url),1000)
}
const skills = computed(() => Object.entries(props.result?.skills ?? {}).sort(([a,n],[b,m]) => m-n || a.localeCompare(b,'zh-CN')))
const known = computed(() => (props.result?.publicationCount ?? 0) - (props.result?.missingHeadcountCount ?? 0))
const dated = computed(() => months.value.reduce((total,[,n]) => total+n,0))
function share(n:number) { return props.result?.publicationCount ? 100*n/props.result.publicationCount : 0 }
const verified = computed(() => props.result?.collaborationReviewed ?? 0)
const required = computed(() => props.result?.collaborationRequired ?? 0)
const ranked=(counts?:Record<string,number>)=>Object.entries(counts??{}).sort(([a,n],[b,m])=>m-n || a.localeCompare(b,'zh-CN'))
const cityRows=computed(()=>ranked(props.result?.workCities))
const locations=computed(()=>cityRows.value.length?cityRows.value:regions.value)
const industries=computed(()=>ranked(props.result?.industries))
const mentions=computed(()=>ranked(props.result?.skillMentions))
const ranking=computed(()=>skills.value.length?skills.value:mentions.value)
const preview=computed(()=>props.result?.items.slice(0,5)??[])
const hasFamily=computed(()=>preview.value.some(r=>r.jobFamily && r.jobFamily!=='未经审核'))
const hasHeadcount=computed(()=>preview.value.some(r=>r.fields.headcount!=null))
const hasSkills=computed(()=>preview.value.some(r=>r.skills.length || r.mentions?.length))
const pct=(n:number,d:number)=>d ? (100*n/d).toLocaleString('zh-CN',{maximumFractionDigits:1})+'%' : '—'
const quality=computed(()=>[
  {name:'发布日期',n:dated.value},{name:'需求人数',n:known.value},
  {name:'工作城市',n:cityRows.value.reduce((sum,[,n])=>sum+n,0)},{name:'AI 协同核实',n:verified.value},
])
function exportQuality(){
  if(props.result)download('看板数据质量.json',{范围:scopeLabel.value,筛选:scopeCaption.value,发布数:props.result.publicationCount,
    字段覆盖:quality.value.map(q=>({字段:q.name,有记录:q.n,覆盖率:pct(q.n,props.result!.publicationCount)}))})
}
const comparison=computed(()=>{
  const periods=months.value.slice(-2).map(([m])=>m)
  if(periods.length!==2)return undefined
  const [a,b]=periods
  const monthNumber=(m:string)=>Number(m.slice(0,4))*12+Number(m.slice(-2))
  const old=props.result?.monthlySkills?.[a],current=props.result?.monthlySkills?.[b]
  if(monthNumber(b)-monthNumber(a)!==1 || !old || !current || !Object.keys(old).length || !Object.keys(current).length)return undefined
  const rising=Object.entries(current).map(([name,n])=>({name,n,delta:n-(old[name]??0)})).filter(r=>r.delta>0).sort((a,b)=>b.delta-a.delta).slice(0,4)
  return {a,b,rising}
})
const cards = computed(() => props.result ? [
  {title:'岗位需求总量',value:props.result.publicationCount,unit:'条',icon:'briefcase-business',tone:'',badge:'去重招聘发布',note:'当前筛选范围'},
  {title:skills.value.length?'技能标签热度':'岗位原文技能',value:ranking.value.length,unit:'项',icon:'tags',tone:'purple',badge:skills.value.length?'已确认':'词库匹配',note:skills.value.length?'所选范围内的技能标签':'按岗位原文匹配 · 已确认 0 项'},
  {title:'AI 协同岗位占比',value:verified.value ? (100*required.value/verified.value).toLocaleString('zh-CN',{maximumFractionDigits:1}) : '—',unit:'%',icon:'sparkles',tone:'green',badge:verified.value?'已核实':'待核实',note:`有协作要求 ${required.value} / 已核实 ${verified.value} · 待核实 ${props.result.publicationCount-verified.value}`},
  {title:'数据覆盖企业',value:props.result.companyCount??'—',unit:'家',icon:'building-2',tone:'amber',badge:'企业名称去重',note:'仅计可见企业名称'},

] : [])
</script>
<template>
  <div class="dashboard">
    <header class="page-head">
      <div><div class="kicker"><span class="tag deep">重点看板</span>{{ scopeLabel }}</div>
        <h1 aria-label="产业数据看板">产业人才需求总览</h1><p>按招聘发布、企业主体和已确认技能核对区域人才需求。</p></div>
      <div class="actions"><button class="btn" :disabled="!result" @click="exportDashboard"><i class="ico" data-i="download" />导出看板</button><button class="btn primary" :disabled="!result" @click="brief?.showModal()"><i class="ico" data-i="file-text" />查看简报</button></div>
    </header>
    <dialog ref="brief" class="brief"><template v-if="result"><div class="spread"><h2>人才需求简报</h2><button class="btn" @click="brief?.close()">关闭</button></div><p>{{ scopeCaption }}</p><p>共 {{ result.publicationCount }} 条去重发布，{{ known || !result.publicationCount ? '已知需求 '+result.knownHeadcount+' 人，' : '' }}{{ result.missingHeadcountCount }} 条未提供人数。</p><RouterLink :to="detail">查看岗位与证据 →</RouterLink></template></dialog>
    <form class="filterbar" @submit.prevent="$emit('apply')"><strong><i class="ico" data-i="filter" />筛选条件</strong>
      <label>区域<select aria-label="区域" v-model="locationChoice"><option value="">全部区域</option>
        <optgroup v-if="options?.regions.length" label="区域"><option v-for="area in options.regions" :key="area" :value="'region:'+area">{{area}}</option></optgroup>
        <optgroup v-if="options?.cities.length" label="工作城市"><option v-for="city in options.cities" :key="city" :value="'city:'+city">{{city}}</option></optgroup>
      </select></label>
      <label>行业<select aria-label="行业" v-model="filter.industry"><option value="">全部行业</option><option v-for="item in options?.industries" :key="item">{{item}}</option></select></label>
      <label>岗位族<select aria-label="岗位族" v-model="filter.jobFamily"><option value="">全部岗位族</option><option v-for="family in options?.jobFamilies" :key="family">{{family}}</option></select></label>
      <label>发布月份<select aria-label="发布月份" v-model="filter.month"><option value="">全部月份</option><option v-for="month in options?.months" :key="month">{{month}}</option></select></label>
      <button class="btn" type="submit" aria-label="筛选">应用筛选</button><small>数据口径：去重招聘发布</small><span class="scope-caption">当前范围 · {{ scopeCaption }}</span>
    </form>
    <p v-if="message" class="panel pad" role="alert">{{ message }} <button class="btn" @click="$emit('retry')">重试</button></p>
    <p v-else-if="!result" class="panel pad" role="status">正在查询岗位数据…</p>
    <template v-else>
      <section class="grid kpis" aria-label="需求指标">
        <article v-for="card in cards" :key="card.title" class="kpi">
          <div class="spread"><span class="kpi-label">{{ card.title }}</span><span :class="['iconbox',card.tone]"><i class="ico" :data-i="card.icon" /></span></div>
          <div class="kpi-value"><strong :class="{long:String(card.value).length>14}">{{ card.value }}</strong><small>{{ card.value==='—'?'':card.unit }}</small></div>
          <div class="kpi-note"><span :class="['tag',card.tone || 'green']">{{ card.badge }}</span>　{{ card.note }}</div>
        </article>
      </section>
      <p v-if="!result.publicationCount" class="panel pad" role="status">当前筛选范围暂无可见岗位。</p>
      <div class="stack">
        <div class="grid major dash-major">
          <section class="panel"><header class="panel-h"><div><h2>{{!months.length && industries.length?'岗位行业分布':'岗位需求趋势'}}</h2><p>{{ !months.length && industries.length ? '按可见行业统计 · 发布日期覆盖 0 条' : months.length===1 ? months[0][0]+' · 按原始发布日期' : '按原始发布日期归月' }} · 单位：条</p></div>
            <div v-if="months.length" class="actions"><div class="legend"><span v-for="s in series" :key="s.name" :style="{'--bar':s.color}">{{ s.name }}</span></div><div class="tabs"><button type="button" :class="['tab',{active:cumulative}]" :aria-pressed="cumulative" @click="cumulative=true">本期累计</button><button type="button" :class="['tab',{active:!cumulative}]" :aria-pressed="!cumulative" @click="cumulative=false">分期数量</button></div></div></header>
            <div class="pad"><div class="chartbox" :class="{short:!months.length && !industries.length}"><PublicationChart v-if="months.length" :points="timeline" :series="series" :label="cumulative?'累计发布条数':'分期发布条数'" /><PublicationChart v-else-if="industries.length" :points="industries.slice(0,6)" label="各行业去重发布数" bars/><p v-else class="empty">暂无带发布日期的发布。</p></div>
              <div class="chartstats"><div><span>已知日期</span><b>{{ dated }}</b></div><div><span>缺少可见发布日期</span><b>{{ result.publicationCount-dated }}</b></div><div><span>有发布的月份</span><b>{{ months.length }}</b></div></div>
            </div>
          </section>
          <section class="panel"><header class="panel-h"><div><h2>{{ skills.length?'技能热度排行':'岗位原文提及排行' }}</h2><p>{{skills.length?'按含已确认技能的发布数排序':'按词库及同义词匹配，同一发布每项只计一次'}}</p></div><RouterLink :to="detail">查看全部 ›</RouterLink></header>
            <div class="ranklist pad"><p v-if="!ranking.length" class="empty">可见岗位中尚无已确认技能或词库匹配。</p>
              <div v-for="([name,count],i) in ranking.slice(0,8)" :key="name" class="rankline"><div class="spread"><span class="rank-title"><small>{{ String(i+1).padStart(2,'0') }}</small>{{ name }}</span><b class="number">{{ count }}</b></div><div class="track"><i :style="{width:(100*count/ranking[0][1])+'%'}" /></div></div>
            </div></section>
        </div>
        <div class="grid thirds">
          <section class="panel"><header class="panel-h"><div><h2>区域岗位需求对比</h2><p>{{cityRows.length?'按工作城市':'按区域'}} · 点击查看对应岗位</p></div><span class="tag">单位：条</span></header><div class="pad ranklist">
            <p v-if="!locations.length" class="empty">当前范围缺少可见的城市或区域。</p>
            <div v-for="([location,n],i) in locations.slice(0,6)" :key="location" class="rankline"><div class="spread"><RouterLink class="rank-title" :to="{...detail,query:{...route.query,[cityRows.length?'city':'region']:location,page:undefined,publication:undefined}}"><small>{{ String(i+1).padStart(2,'0') }}</small>{{location}}</RouterLink><b class="number">{{n}}</b></div><div class="track"><i :style="{width:100*n/locations[0][1]+'%'}"/></div></div>
          </div></section>
          <section class="panel alert-panel"><header class="panel-h"><div><h2>新兴技能预警</h2><p>比较相邻两个月含已确认技能的发布数</p></div></header><div class="pad">
            <template v-if="comparison"><small>{{comparison.a}} 至 {{comparison.b}}</small><div v-for="r in comparison.rising" :key="r.name" class="listrow spread"><b>{{r.name}}</b><span class="tag amber">+{{r.delta}} 条</span></div><p v-if="!comparison.rising.length" class="empty">本期没有发布数增加的技能。</p></template>
            <template v-else><p class="status-note">尚无连续两个月的已确认技能记录。</p><div class="listrow spread"><span>有发布日期的招聘发布</span><b>{{dated}} 条</b></div><div class="listrow spread"><span>已确认技能</span><b>{{skills.length}} 项</b></div></template>
            <RouterLink class="panel-link" :to="detail">查看岗位技能依据 ›</RouterLink>
          </div></section>
          <section class="panel"><header class="panel-h"><div><h2>AI 协同岗位结构</h2><p>协作要求占已核实发布的比例</p></div></header><div class="pad">
            <div class="coverage" :style="{background:verified?'conic-gradient(#226eaa '+(100*required/verified)+'%, #439d8d 0)':'#eaf0f5'}"><b>{{verified?pct(required,verified):'—'}}<small>{{verified?'有协作要求':'尚无核实样本'}}</small></b></div>
            <div class="listrow spread"><span>有协作要求</span><b>{{required}} 条</b></div><div class="listrow spread"><span>已核实无协作要求</span><b>{{verified-required}} 条</b></div><p class="ring-caption">已核实 {{verified}} / {{result.publicationCount}} 条发布</p>
          </div></section>
        </div>
        <div class="grid major">
          <section class="panel"><header class="panel-h"><div><h2>重点岗位需求明细</h2><p>招聘发布中的岗位、工作地点与技能依据</p></div><RouterLink class="btn" :to="detail">进入岗位分析 ›</RouterLink></header>
            <div class="table-wrap"><table><thead><tr><th>岗位名称</th><th>工作城市</th><th>所属行业</th><th v-if="hasFamily">岗位族</th><th v-if="hasHeadcount">需求人数</th><th v-if="hasSkills">技能及依据</th></tr></thead><tbody><tr v-for="item in preview" :key="item.id"><td><RouterLink :to="{...detail,query:{...route.query,publication:item.id},hash:'#publication-evidence'}">{{item.fields.jobTitle??'发布 '+item.id}}</RouterLink><small class="employer">{{item.fields.companyName}}</small></td><td>{{item.fields.workCity||'—'}}</td><td>{{item.fields.industryCategory||'—'}}</td><td v-if="hasFamily">{{item.jobFamily==='未经审核'?'—':item.jobFamily}}</td><td v-if="hasHeadcount">{{item.fields.headcount??'—'}}</td><td v-if="hasSkills"><span v-for="s in (item.skills.length?item.skills:item.mentions??[]).slice(0,4)" :key="s" class="tag">{{s}}</span><small v-if="item.skills.length || item.mentions?.length" class="employer">{{item.skills.length?'已确认':'原文提及'}}</small></td></tr></tbody></table></div>
            <div class="panel-foot">展示 {{preview.length}} / {{result.publicationCount}} 条发布 · 进入岗位分析查看完整记录及原文</div></section>
          <section class="panel"><header class="panel-h"><div><h2>数据覆盖与质量</h2><p>当前筛选内的字段覆盖 · 人数缺失发布 {{result.missingHeadcountCount}} 条</p></div></header><div class="pad ranklist"><div v-for="q in quality" :key="q.name" class="rankline"><div class="spread"><span>{{q.name}}</span><b>{{q.n}} 条 · {{pct(q.n,result.publicationCount)}}</b></div><div class="track"><i :style="{width:share(q.n)+'%'}"/></div></div>
            <button class="btn" @click="exportQuality"><i class="ico" data-i="download"/>下载数据质量报告</button></div></section>
        </div>
      </div>
    </template>
  </div>
</template>
<style scoped src="../workspace/workspace.css"></style>
<style scoped src="../workspace/assets/icons.css"></style>
<style scoped>
.table-wrap {overflow:auto;} .mini {min-width:0;overflow-wrap:anywhere;} .brief {max-width:min(460px,90vw);border:1px solid var(--line);border-radius:8px;padding:24px;color:var(--ink);} .brief p {margin:16px 0;} .unknown-track {background:repeating-linear-gradient(135deg,#dce6ec 0 4px,#f5f8fa 4px 8px);}
.filterbar select {width:auto; min-width:7em; max-width:15em}
.kpi-value { min-width:0; flex-wrap:wrap; }
.kpi-value strong { overflow-wrap:anywhere; }
.kpi-value strong.long { font-size:clamp(15px,1.3vw,21px); }
.art-track { height:100%; } .art-track .track { flex:1; }
.coverage { width:120px; margin:auto; aspect-ratio:1; border-radius:50%; display:grid; place-items:center; }
.coverage b { background:white; border-radius:50%; width:75%; aspect-ratio:1; display:grid; place-items:center; font-size:22px; }
</style>

<style scoped>
.dashboard .dash-major>.panel{min-height:0}.dashboard .chartbox{height:200px}.dashboard .chartbox.short{height:auto}.dashboard .panel{min-width:0}.dashboard .kpi{min-height:0}.dashboard .grid,.dashboard .stack{gap:14px}.dashboard .ranklist{align-content:start}.dashboard .panel-h{border-bottom:0;min-height:46px}.dashboard .pad{padding-top:5px}.dashboard table{width:100%;border-collapse:collapse;font-size:12px}.dashboard th,.dashboard td{padding:8px;text-align:left;border-bottom:1px solid var(--line);overflow-wrap:anywhere}.dashboard th{background:var(--soft);font-weight:500;color:var(--muted)}.dashboard td .tag{margin:1px 3px 1px 0}.employer,.panel-foot,.ring-caption,.status-note{color:var(--muted);font-size:11px}.employer{display:block}.panel-foot{padding:8px 12px}.coverage{width:96px;margin:4px auto 12px}.coverage b{align-content:center;line-height:1.25}.coverage small{font-size:9px;font-weight:400;color:var(--muted)}.alert-panel .panel-h>div:first-child:before{background:#c48834}.panel-link{display:block;margin-top:10px;font-size:11px}.dashboard .listrow{font-size:12px}.dashboard .track{height:6px}.dashboard .thirds{grid-template-columns:minmax(0,1.27fr) minmax(0,1fr) minmax(0,.75fr)}
@media(max-width:800px){.dashboard .thirds,.dashboard .major{grid-template-columns:minmax(0,1fr)}.table-wrap{overflow-x:auto}}
</style>
