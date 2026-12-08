<script setup lang="ts">
import PublicationReview from './PublicationReview.vue'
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
const filter = reactive({ month: '', region: '', jobFamily: '' })
const result = ref<IndustryAnalysis>()
const message = ref('')
const retry = ref(0)
const selected = computed(() => result.value?.items.find(item => item.id === route.query.publication))
const page = computed(() => Number(route.query.page ?? 1))
const ranking = computed(() => Object.entries(result.value?.skills ?? {}).sort((a, b) => b[1] - a[1]))
const maximum = computed(() => Math.max(1, ...Object.values(result.value?.trend ?? {})))

function apply() {
  const query = Object.fromEntries(Object.entries(filter).filter(([, value]) => value))
  router.push({ query })
}
watch([() => route.params.scopeId, () => route.query.month, () => route.query.region, () => route.query.jobFamily,
  page, () => session.accessToken, retry], async (_, __, cleanup) => {
  let current = true
  cleanup(() => { current = false })
  result.value = undefined
  message.value = ''
  const token = session.accessToken
  if (!token) return
  const params = new URLSearchParams({ page: String(page.value), size: '20' })
  for (const key of ['month', 'region', 'jobFamily'] as const) {
    filter[key] = String(route.query[key] ?? '')
    if (filter[key]) params.set(key, filter[key])
  }
  try {
    const response = await queryIndustry(String(route.params.scopeId), !session.canImport, params, token)
    if (current) result.value = response
  } catch (error) {
    if (!current) return
    if (error instanceof HttpError && error.status === 401) session.invalidateSession(token)
    message.value = error instanceof Error ? error.message : '查询失败'
  }
}, { immediate: true })
</script>

<template>
  <section class="industry">
    <h2 v-if="!props.detail">人才需求概况</h2>
    <form @submit.prevent="apply">
      <label>发布月份<input v-model="filter.month" type="month"></label>
      <label>区域<input v-model.trim="filter.region"></label>
      <label>岗位族<input v-model.trim="filter.jobFamily" placeholder="含未经审核"></label>
      <button>筛选</button>
    </form>
    <p v-if="message" role="alert">{{ message }} <button @click="retry++">重试</button></p>
    <p v-else-if="!result" role="status">正在查询岗位数据…</p>
    <template v-else>
      <dl class="metrics">
        <div><dt>去重招聘发布</dt><dd>{{ result.publicationCount }}</dd></div>
        <div><dt>已知需求人数</dt><dd>{{ result.knownHeadcount }}</dd></div>
        <div><dt>人数缺失发布</dt><dd>{{ result.missingHeadcountCount }}</dd></div>
      </dl>
      <p v-if="!result.publicationCount">当前筛选范围暂无可见岗位。</p>
      <div v-else class="charts">
        <section><h3>发布趋势</h3>
          <div v-for="(count, month) in result.trend" :key="month" class="bar"><span>{{ month }}</span><meter :value="count" :max="maximum" />{{ count }} 条</div>
        </section>
        <section><h3>已确认技能排行</h3>
          <p v-if="!ranking.length">当前范围暂无已确认技能。</p>
          <ol v-else><li v-for="[skill, count] in ranking" :key="skill">{{ skill }} · {{ count }} 条发布</li></ol>
        </section>
      </div>
      <RouterLink v-if="!props.detail" :to="{ name: 'industry-analysis', params: route.params, query: route.query }">查看岗位与证据 →</RouterLink>
      <template v-else>
        <h2>岗位明细</h2>
        <ul><li v-for="item in result.items" :key="item.id">
          <RouterLink :to="{ query: { ...route.query, publication: item.id } }">{{ item.fields.jobTitle ?? '招聘发布 ' + item.id }}</RouterLink>
          · {{ item.jobFamily }} · {{ item.fields.headcount ?? '人数未知' }}
        </li></ul>
        <nav aria-label="岗位分页">
          <RouterLink v-if="page > 1" :to="{ query: { ...route.query, page: page - 1, publication: undefined } }">上一页</RouterLink>
          <RouterLink v-if="page * 20 < result.publicationCount" :to="{ query: { ...route.query, page: page + 1, publication: undefined } }">下一页</RouterLink>
        </nav>
        <section v-if="selected" aria-label="岗位证据">
          <h3>岗位证据</h3>
          <dl><template v-for="(value, key) in selected.fields" :key="key"><dt>{{ importFieldLabel(key) }}</dt><dd>{{ value ?? '未知' }}</dd></template></dl>
          <dl v-for="(source, i) in selected.sources" :key="i"><template v-for="(value, key) in source" :key="key"><dt>{{ importFieldLabel(key) }}</dt><dd>{{ value }}</dd></template></dl>
          <RouterLink v-if="session.session?.roles.includes('PROGRAM_LEAD')" :to="{name:'advice',params:route.params,query:{publication:selected.id}}">依据此岗位提出建议</RouterLink>
          <RouterLink v-if="session.canImport" :to="{name:'reports',params:route.params,query:{publication:selected.id}}">依据此岗位编制报告</RouterLink>
          <PublicationReview v-if="session.canImport" :scope="String(route.params.scopeId)" :publication="selected.id" @updated="retry++" />
        </section>
        <p v-else-if="route.query.publication">当前结果页没有该发布。</p>
      </template>
    </template>
  </section>
</template>

<style scoped>
.industry { padding: 20px; margin: 14px 0; background: white; border: 1px solid var(--line); border-radius: 8px; }
form, .metrics, .charts, .bar { display:flex; align-items:center; gap:16px; flex-wrap:wrap; }
label { display:grid; gap:4px; } input, button { padding:7px; max-width:100%; }
.metrics > div, .charts section { flex:1 1 160px; min-width:0; }
.metrics dd { margin:0; font-size:clamp(18px,2vw,30px); overflow-wrap:anywhere; color:var(--blue); }
.charts { align-items:flex-start; } dd { overflow-wrap:anywhere; } nav a { margin-right:1em; }
</style>
