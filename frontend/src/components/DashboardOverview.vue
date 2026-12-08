<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRoute } from 'vue-router'
import type { IndustryAnalysis } from '../services/industry-analysis'
import { useSessionStore } from '../stores/session'
import PublicationChart from './PublicationChart.vue'

const props = defineProps<{
  result?: IndustryAnalysis; message: string
  filter: { month: string; region: string; jobFamily: string }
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
const scopeCaption=computed(()=>[route.query.month||'全部期间',route.query.region||'全部区域',route.query.jobFamily||'全部岗位族'].join(' · '))
const brief=ref<HTMLDialogElement>()
function exportDashboard() {
  const r=props.result
  if(!r)return
  const summary={范围:scopeLabel.value,筛选:scopeCaption.value,去重发布:r.publicationCount,已知人数:r.knownHeadcount,人数缺失:r.missingHeadcountCount,可见企业:r.companyCount,技能:r.skills,区域:r.regions,发布月份:r.trend}
  const url=URL.createObjectURL(new Blob([JSON.stringify(summary,null,2)],{type:'application/json'}))
  const a=document.createElement('a');a.href=url;a.download='产业人才需求看板.json';a.click();setTimeout(()=>URL.revokeObjectURL(url),1000)
}
const skills = computed(() => Object.entries(props.result?.skills ?? {}).sort(([a,n],[b,m]) => m-n || a.localeCompare(b,'zh-CN')))
const known = computed(() => (props.result?.publicationCount ?? 0) - (props.result?.missingHeadcountCount ?? 0))
const dated = computed(() => months.value.reduce((total,[,n]) => total+n,0))
function share(n:number) { return props.result?.publicationCount ? 100*n/props.result.publicationCount : 0 }
const cards = computed(() => props.result ? [
  {title:'岗位需求总量',value:props.result.publicationCount,unit:'条',icon:'briefcase-business',tone:'',badge:'去重招聘发布',note:'当前筛选范围'},
  {title:'技能标签热度',value:skills.value.length,unit:'项',icon:'tags',tone:'purple',badge:'已确认',note:'所选范围内的技能标签'},
  {title:'AI 协同岗位占比',value:'—',unit:'%',icon:'sparkles',tone:'green',badge:'待核实',note:'缺少已审核的协同判定'},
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
    <dialog ref="brief" class="brief"><template v-if="result"><div class="spread"><h2>人才需求简报</h2><button class="btn" @click="brief?.close()">关闭</button></div><p>{{ scopeCaption }}</p><p>共 {{ result.publicationCount }} 条去重发布，已知需求 {{ result.knownHeadcount }} 人，{{ result.missingHeadcountCount }} 条未提供人数。</p><RouterLink :to="detail">查看岗位与证据 →</RouterLink></template></dialog>
    <form class="filterbar" @submit.prevent="$emit('apply')"><strong><i class="ico" data-i="filter" />筛选条件</strong>
      <label>发布月份<input type="month" v-model="filter.month"></label>
      <label>区域<input v-model.trim="filter.region" placeholder="全部区域"></label>
      <label>岗位族<input v-model.trim="filter.jobFamily" placeholder="全部岗位族"></label>
      <button class="btn" type="submit" aria-label="筛选">应用筛选</button><span class="scope-caption">当前范围 · {{ scopeCaption }}</span>
    </form>
    <p v-if="message" class="panel pad" role="alert">{{ message }} <button class="btn" @click="$emit('retry')">重试</button></p>
    <p v-else-if="!result" class="panel pad" role="status">正在查询岗位数据…</p>
    <template v-else>
      <section class="grid kpis" aria-label="需求指标">
        <article v-for="(card,index) in cards" :key="card.title" class="kpi">
          <div class="spread"><span class="kpi-label">{{ card.title }}</span><span :class="['iconbox',card.tone]"><i class="ico" :data-i="card.icon" /></span></div>
          <div class="kpi-value"><strong :class="{long:String(card.value).length>14}">{{ card.value }}</strong><small>{{ card.unit }}</small></div>
          <div class="kpi-note"><span :class="['tag',card.tone || 'green']">{{ card.badge }}</span>　{{ card.note }}</div>
          <div class="kpi-art">
            <PublicationChart v-if="index===0 && timeline.length" :points="timeline" label="已知日期发布走势" compact />
            <PublicationChart v-else-if="index===1 && skills.length" :points="skills.slice(0,8)" label="前八项已确认技能热度" compact bars />
            <div v-else-if="index===2" class="inline art-track"><div class="track unknown-track" /></div>
            <div v-else-if="index===3" class="kpi-avatars"><b><i class="ico" data-i="building-2" /></b>当前授权范围</div>
          </div>
        </article>
      </section>
      <p v-if="!result.publicationCount" class="panel pad" role="status">当前筛选范围暂无可见岗位。</p>
      <div class="stack">
        <div class="grid major dash-major">
          <section class="panel"><header class="panel-h"><div><h2>岗位需求趋势</h2><p>{{ months.length===1 ? months[0][0]+' · 按原始发布日期' : '按原始发布日期归月' }} · 单位：条</p></div>
            <div class="actions"><div class="legend"><span v-for="s in series" :key="s.name" :style="{'--bar':s.color}">{{ s.name }}</span></div><div class="tabs"><button type="button" :class="['tab',{active:cumulative}]" :aria-pressed="cumulative" @click="cumulative=true">本期累计</button><button type="button" :class="['tab',{active:!cumulative}]" :aria-pressed="!cumulative" @click="cumulative=false">分期数量</button></div></div></header>
            <div class="pad"><div class="chartbox"><PublicationChart v-if="months.length" :points="timeline" :series="series" :label="cumulative?'累计发布条数':'分期发布条数'" /><p v-else class="empty">暂无带发布日期的发布。</p></div>
              <div class="chartstats"><div><span>已知日期</span><b>{{ dated }}</b></div><div><span>日期未知</span><b>{{ result.publicationCount-dated }}</b></div><div><span>有发布的月份</span><b>{{ months.length }}</b></div></div>
            </div>
          </section>
          <section class="panel"><header class="panel-h"><div><h2>技能热度排行</h2><p>按包含该技能的去重招聘发布数排序</p></div><RouterLink :to="detail">查看全部 ›</RouterLink></header>
            <div class="ranklist pad"><p v-if="!skills.length" class="empty">当前范围暂无已确认技能。</p>
              <div v-for="([name,count],i) in skills.slice(0,8)" :key="name" class="rankline"><div class="spread"><span class="rank-title"><small>{{ String(i+1).padStart(2,'0') }}</small>{{ name }}</span><b class="number">{{ count }}</b></div><div class="track"><i :style="{width:(100*count/skills[0][1])+'%'}" /></div></div>
            </div></section>
        </div>
        <div class="grid thirds">
          <section class="panel"><header class="panel-h"><div><h2>区域岗位需求对比</h2><p>点击区域，下钻至对应岗位</p></div></header><div class="pad ranklist">
            <p v-if="!regions.length" class="empty">暂无获准展示的区域。</p>
            <div v-for="([region,n],i) in regions.slice(0,8)" :key="region" class="rankline"><div class="spread"><RouterLink class="rank-title" :to="{...detail,query:{...route.query,region,page:undefined,publication:undefined}}"><small>{{ i+1 }}</small>{{ region }}</RouterLink><b class="number">{{ n }}</b></div><div class="track"><i :style="{width:100*n/regions[0][1]+'%'}" /></div></div>
          </div></section>
          <section class="panel"><header class="panel-h"><div><h2>岗位技能观察</h2><p>从可见发布追溯岗位技能依据</p></div></header><div class="pad"><p v-if="!result.items.length" class="empty">暂无可见发布。</p>
            <div v-for="item in result.items.slice(0,3)" :key="item.id" class="listrow spread"><RouterLink :to="{...detail,query:{...route.query,publication:item.id}}">{{ item.fields.jobTitle ?? '招聘发布 '+item.id }}</RouterLink><small>{{ item.skills.join('、') || item.jobFamily }}</small></div>
          </div></section>
          <section class="panel"><header class="panel-h"><div><h2>需求人数完整度</h2><p>已知人数的发布占比</p></div></header><div class="pad">
            <div v-if="result.publicationCount" class="coverage" :style="{background:'conic-gradient(#246b9f '+share(known)+'%, #eaf0f5 0)'}"><b>{{ Math.round(share(known)) }}%</b></div>
            <p class="ring-caption">{{ known }} / {{ result.publicationCount }} 条</p></div></section>
        </div>
        <div class="grid major">
          <section class="panel"><header class="panel-h"><div><h2>重点岗位需求明细</h2><p>当前结果页的授权岗位与技能</p></div><RouterLink :to="detail">查看岗位与证据 ›</RouterLink></header>
            <div class="table-wrap"><table><thead><tr><th>岗位名称</th><th>岗位族</th><th>已知需求人数</th><th>核心技能</th></tr></thead><tbody><tr v-for="item in result.items" :key="item.id"><td><RouterLink :to="{...detail,query:{...route.query,publication:item.id}}">{{ item.fields.jobTitle??'发布 '+item.id }}</RouterLink></td><td>{{ item.jobFamily }}</td><td>{{ item.fields.headcount??'未知' }}</td><td>{{ item.skills.join('、') || '待确认' }}</td></tr></tbody></table></div></section>
          <section class="panel"><header class="panel-h"><div><h2>数据覆盖</h2><p>当前筛选范围的人数与发布日期</p></div></header><div class="pad"><div class="mini-grid"><div class="mini"><span>已知需求人数</span><b>{{ result.knownHeadcount }}</b></div><div class="mini"><span>人数缺失发布</span><b>{{ result.missingHeadcountCount }} 条</b></div></div>
            <div v-for="[month,n] in months.slice().reverse()" :key="month" class="listrow spread"><RouterLink :to="{...detail,query:{...route.query,month,page:undefined,publication:undefined}}">{{ month }}</RouterLink><b>{{ n }} 条</b></div></div></section>
        </div>
      </div>
    </template>
  </div>
</template>
<style scoped src="../pages/talent/talent.css"></style>
<style scoped src="../pages/talent/assets/icons.css"></style>
<style scoped>
.table-wrap {overflow:auto;} .mini {min-width:0;overflow-wrap:anywhere;} .brief {max-width:min(460px,90vw);border:1px solid var(--line);border-radius:8px;padding:24px;color:var(--ink);} .brief p {margin:16px 0;} .unknown-track {background:repeating-linear-gradient(135deg,#dce6ec 0 4px,#f5f8fa 4px 8px);} .filterbar input { width:9em; margin:0; padding:4px 7px; font-size:12px; }
.filterbar input[type=month] { width:11em; }
.kpi-value { min-width:0; flex-wrap:wrap; }
.kpi-value strong { overflow-wrap:anywhere; }
.kpi-value strong.long { font-size:clamp(15px,1.3vw,21px); }
.art-track { height:100%; } .art-track .track { flex:1; }
.coverage { width:120px; margin:auto; aspect-ratio:1; border-radius:50%; display:grid; place-items:center; }
.coverage b { background:white; border-radius:50%; width:75%; aspect-ratio:1; display:grid; place-items:center; font-size:22px; }
</style>
