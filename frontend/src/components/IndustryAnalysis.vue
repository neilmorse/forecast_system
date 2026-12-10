<script setup lang="ts">
import PublicationChart from './PublicationChart.vue'
import DashboardOverview from './DashboardOverview.vue'
import PublicationReview from './PublicationReview.vue'
import CourseEvidencePanel from './CourseEvidencePanel.vue'
import SkillCandidates from './SkillCandidates.vue'
import { computed, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { HttpError } from '../api/http'
import { queryIndustry, type IndustryAnalysis } from '../services/industry-analysis'
import { useSessionStore } from '../stores/session'
import { importFieldLabel } from './import-labels'

const props = defineProps<{ detail?: boolean }>()
const route = useRoute()
const router = useRouter()
const session = useSessionStore()
const lead = computed(() => session.session?.roles.includes('PROGRAM_LEAD') === true)
const canSwitchView = computed(() => props.detail && session.canImport && lead.value)
const teaching = computed(() => !session.canImport || (canSwitchView.value && route.query.view === 'teaching'))
const filter = reactive({ month: '', region: '', jobFamily: '', city:'', industry:'' })
const result = ref<IndustryAnalysis>()
const message = ref('')
const retry = ref(0)
const selected = computed(() => result.value?.items.find(item => item.id === route.query.publication))
const page = computed(() => Number(route.query.page ?? 1))
const ranking = computed(() => Object.entries(result.value?.skills ?? {}).sort((a, b) => b[1] - a[1]))
const rawRanking = computed(()=>Object.entries(result.value?.skillMentions??{}).sort((a,b)=>b[1]-a[1]))
const shownRanking = computed(()=>ranking.value.length?ranking.value:rawRanking.value)
const monthly = computed(() => Object.entries(result.value?.trend ?? {}).filter(([key]) => /^\d{4}-\d{2}$/.test(key)).sort(([a],[b])=>a.localeCompare(b)))
const dimension = ref<'month'|'region'>('month')
const regions = computed(() => Object.entries(result.value?.regions ?? {}).sort((a,b)=>b[1]-a[1]).slice(0,10))
const metrics = computed(() => result.value ? [
  ['去重招聘发布',result.value.publicationCount,'条','briefcase-business'],
  ['已知需求人数',result.value.knownHeadcount,'人','users'],
  ['人数缺失发布',result.value.missingHeadcountCount,'条','files'],
  ['已确认技能',ranking.value.length,'项','tags'],
] : [])

function apply() {
  const query = Object.fromEntries(Object.entries(filter).filter(([, value]) => value))
  if (canSwitchView.value && teaching.value) query.view = 'teaching'
  router.push({ query })
}
watch([() => route.params.scopeId, () => route.query.month, () => route.query.region, () => route.query.jobFamily, () => route.query.industry,
  () => route.query.city, page, teaching, () => session.accessToken, retry], async (_, __, cleanup) => {
  let current = true
  cleanup(() => { current = false })
  result.value = undefined
  message.value = ''
  const token = session.accessToken
  if (!token) return
  const params = new URLSearchParams({ page: String(page.value), size: '20' })
  for (const key of ['month', 'region', 'jobFamily','city','industry'] as const) {
    filter[key] = String(route.query[key] ?? '')
    if (filter[key]) params.set(key, filter[key])
  }
  try {
    const response = await queryIndustry(String(route.params.scopeId), teaching.value, params, token)
    if (current) result.value = response
  } catch (error) {
    if (!current) return
    if (error instanceof HttpError && error.status === 401) session.invalidateSession(token)
    message.value = error instanceof Error ? error.message : '查询失败'
  }
}, { immediate: true })
</script>

<template>
  <DashboardOverview v-if="!props.detail" :result="result" :message="message" :filter="filter" @apply="apply" @retry="retry++" />
  <section v-else class="industry">
    <header class="page-head"><div><div class="kicker"><span class="tag deep">产业分析</span></div><h1>岗位与技能分析</h1><p>按期间、区域和岗位族分析招聘需求，选择岗位可追溯发布依据。</p></div><RouterLink class="btn" :to="{name:'dashboard',params:route.params,query:route.query}"><i class="ico" data-i="layout-dashboard" />返回看板</RouterLink></header>
    <RouterLink v-if="canSwitchView" class="btn" :to="{query:{...route.query,view:teaching?undefined:'teaching',page:undefined,publication:undefined}}">
      {{ teaching ? '返回产业分析岗位' : '查看教学授权岗位' }}
    </RouterLink>
    <SkillCandidates v-if="!teaching" :scope="String(route.params.scopeId)" @updated="retry++" />
    <form class="filterbar" @submit.prevent="apply"><strong><i class="ico" data-i="filter" />筛选条件</strong>
      <label>发布月份<input v-model="filter.month" type="month"></label>
      <label>区域<input v-model.trim="filter.region"></label>
      <label v-if="route.query.city">工作城市<input v-model.trim="filter.city"></label>
      <label v-if="route.query.industry">行业<select v-model="filter.industry"><option value="">全部行业</option><option v-for="item in result?.filterOptions?.industries" :key="item">{{item}}</option></select></label>
      <label>岗位族<input v-model.trim="filter.jobFamily" placeholder="含未经审核"></label>
      <button class="btn">筛选</button>
    </form>
    <p v-if="message" role="alert">{{ message }} <button @click="retry++">重试</button></p>
    <p v-else-if="!result" role="status">正在查询岗位数据…</p>
    <template v-else>
      <div class="grid kpis"><article v-for="([label,value,unit,icon],index) in metrics" :key="label" class="kpi">
        <div class="spread"><span class="kpi-label">{{ label }}</span><span :class="['iconbox',['','green','amber','purple'][index]]"><i class="ico" :data-i="icon" /></span></div>
        <div class="kpi-value"><strong :class="{wide:String(value).length>15}">{{ value }}</strong><small>{{ unit }}</small></div>
      </article></div>
      <p v-if="!result.publicationCount" class="empty">当前筛选范围暂无可见岗位。</p>
      <div class="grid major">
        <section class="panel"><header class="panel-h"><div><h2>{{ dimension==='month'?'发布趋势':'区域需求对比' }}</h2><p>{{ dimension==='month'?'按原始发布月份统计':'按可见区域统计，显示前十位' }} · 单位：条</p></div><div class="tabs"><button type="button" :aria-pressed="dimension==='month'" :class="['tab',{active:dimension==='month'}]" @click="dimension='month'">按月</button><button type="button" :aria-pressed="dimension==='region'" :class="['tab',{active:dimension==='region'}]" @click="dimension='region'">按区域</button></div></header>
          <div class="plot pad"><PublicationChart v-if="(dimension==='month'?monthly:regions).length" :points="dimension==='month'?monthly:regions" :label="dimension==='month'?'每月招聘发布数量':'区域发布数量'" bars /><p v-else class="empty">暂无该维度的可见发布。</p></div><p v-if="dimension==='month'" class="chart-note">发布日期未知：{{ result.trend['日期未知']??0 }} 条</p></section>
        <section class="panel"><header class="panel-h"><div><h2>{{!ranking.length && rawRanking.length?'岗位原文提及排行':'已确认技能排行'}}</h2><p>{{!ranking.length && rawRanking.length?'按词库匹配可见岗位原文，单条发布内去重':'按涉及技能的去重招聘发布数排序'}}</p></div></header>
          <div class="pad ranklist"><p v-if="!shownRanking.length" class="empty">当前范围暂无已确认技能或词库匹配。</p><div v-for="([skill,count],i) in shownRanking" :key="skill" class="rankline">
            <div class="rank-title"><small>{{ String(i+1).padStart(2,'0') }}</small><span>{{ skill }} · {{ count }} 条发布</span></div><div class="track"><i :style="{width:100*count/shownRanking[0][1]+'%'}" /></div></div></div></section>
      </div>
      <section class="panel detail-panel"><header class="panel-h"><div><h2>岗位明细</h2><p>点击岗位名称查看授权字段、来源和技能依据。</p></div><span class="tag">共 {{ result.publicationCount }} 条发布</span></header>
        <div class="table-scroll"><table aria-label="岗位明细"><thead><tr><th>岗位名称</th><th>岗位族</th><th>需求人数</th><th>技能及依据</th></tr></thead><tbody>
          <tr v-for="item in result.items" :key="item.id"><td><RouterLink :to="{query:{...route.query,publication:item.id},hash:'#publication-evidence'}">{{ item.fields.jobTitle ?? '招聘发布 '+item.id }}</RouterLink><span v-if="item.possibleDuplicate" class="tag">疑似重复</span></td><td>{{ item.jobFamily }}</td><td>{{ item.fields.headcount ?? '人数未知' }}</td><td><span v-for="skill in item.skills" :key="skill" class="tag purple">{{ skill }}</span><template v-if="!item.skills.length && item.mentions?.length"><small>原文提及 </small><span v-for="term in item.mentions" :key="term" class="tag">{{term}}</span></template><span v-else-if="!item.skills.length">—</span></td></tr>
        </tbody></table></div>
        <nav aria-label="岗位分页">
          <RouterLink v-if="page > 1" :to="{ query: { ...route.query, page: page - 1, publication: undefined } }">上一页</RouterLink>
          <RouterLink v-if="page * 20 < result.publicationCount" :to="{ query: { ...route.query, page: page + 1, publication: undefined } }">下一页</RouterLink>
        </nav>
        <section v-if="selected" id="publication-evidence" class="evidence pad" aria-label="岗位证据">
          <h3>岗位证据</h3>
          <dl><template v-for="(value, key) in selected.fields" :key="key"><dt>{{ importFieldLabel(key) }}</dt><dd>{{ value ?? '未知' }}</dd></template></dl>
          <dl v-for="(source, i) in selected.sources" :key="i"><template v-for="(value, key) in source" :key="key"><dt>{{ importFieldLabel(key) }}</dt><dd>{{ value }}</dd></template></dl>
          <CourseEvidencePanel v-if="teaching" :scope="String(route.params.scopeId)" :publication="selected.id" />
          <RouterLink v-if="lead && teaching" :to="{name:'advice',params:route.params,query:{publication:selected.id}}">依据此岗位提出建议</RouterLink>
          <RouterLink v-if="!teaching" :to="{name:'reports',params:route.params,query:{publication:selected.id}}">依据此岗位编制报告</RouterLink>
          <PublicationReview v-if="!teaching" :scope="String(route.params.scopeId)" :publication="selected.id" :fields="selected.fields" @updated="retry++" />
        </section>
        <p v-else-if="route.query.publication">当前结果页没有该发布。</p>
      </section>
    </template>
  </section>
</template>

<style scoped src="../workspace/workspace.css"></style>
<style scoped src="../workspace/assets/icons.css"></style>
<style scoped>
.filterbar input {width:10em; padding:5px 8px;margin:0}
.kpi-value {flex-wrap:wrap;} .kpi-value strong.wide {overflow-wrap:anywhere;font-size:clamp(16px,1.4vw,24px)}
.plot {height:205px;position:relative;min-width:0}.plot canvas{max-width:100%}.chart-note{padding:0 16px 12px;color:var(--muted);font-size:12px} .detail-panel {margin-top:16px;overflow:hidden} .table-scroll {overflow:auto}
.ranklist {max-height:225px;overflow:auto}.evidence {border-top:1px solid var(--line)} .evidence dl {display:grid;grid-template-columns:minmax(6em,auto) 1fr;gap:6px 16px}
.evidence dd {margin:0;overflow-wrap:anywhere}.evidence a {margin-right:12px}
</style>
