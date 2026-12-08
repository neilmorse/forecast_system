<script setup lang="ts">
import { useWorkflow } from './workflows/useWorkflow'
import WorkflowMetrics from './workflows/WorkflowMetrics.vue'
import ModelAndSources from '../components/ModelAndSources.vue'
import { computed, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { HttpError, request } from '../api/http'
import { useSessionStore } from '../stores/session'

interface Account { id: string; username: string; roles: string[]; scopeIds: string[]; version: string }
interface Event { id: string; actorId: string; targetId: string; occurredAt: string; version: string }

const session = useSessionStore()
const route = useRoute()
const scope = computed(() => String(route.params.scopeId))
const admin = computed(() => session.session?.roles.includes('SYSTEM_ADMIN'))
const roles: Record<string, string> = { SYSTEM_ADMIN: '系统管理员', AUDITOR: '审计员', DATA_ANALYST: '数据分析员', PROGRAM_LEAD: '专业负责人', TEACHER: '教师' }
const accounts = ref<Account[]>([])
const events = ref<Event[]>([])
const businessEvents = ref<{id:string;actorId:string;entityId:string;action:string;version:string;occurredAt:string}[]>([])
interface CourseEvent { id:string; actorId:string; entity:string; entityId:string; action:string; version:string; reason:string; occurredAt:string }
const courseAudit = useWorkflow<CourseEvent>('course-audit')
const { rows: courseEvents, loading: loadingCourses, error: courseError, refresh: refreshCourses } = courseAudit
const courseActions: Record<string,string> = {
  PROPOSE:'提出建议', ACCEPT:'采纳建议', SAVE:'保存草稿', SUBMIT:'提交审批', APPROVE:'批准生效', RETURN:'退回',
}
const businessActions: Record<string,string> = {
  CLASSIFICATION:'确认岗位分类', SOURCE_POLICY:'调整来源用途', REPORT_CREATE:'编制报告', REPORT_SUBMIT:'提交报告',
  REPORT_PUBLISH:'发布报告', REPORT_RETURN:'退回报告', REPORT_SAVE:'保存报告',
}
type Pane = 'accounts' | 'sources' | 'model' | 'audit'
const panes: Record<Pane,string> = { accounts:'账号与角色', sources:'数据源配置', model:'AI 大模型配置', audit:'操作日志' }
const pane = ref<Pane>('accounts')
const activePane = computed(() => admin.value ? pane.value : 'audit')
const search = ref('')
const roleFilter = ref('')
const roleDistribution = computed(() => Object.entries(roles).map(([code,label]) => ({
  code, label, count:accounts.value.filter(account => account.roles.includes(code)).length,
})))
const filteredAccounts = computed(() => accounts.value.filter(account =>
  (!roleFilter.value || account.roles.includes(roleFilter.value)) &&
  (account.username.includes(search.value.trim()) || account.id.includes(search.value.trim()))))
const editing = ref<Account>()
const revision = ref(0)
const loading = ref(false)
const saving = ref(false)
const message = ref('')
const form = reactive({ roles: [] as string[], scopeIds: [] as string[] })
const metrics = computed(() => {
  const unavailable = loading.value || Boolean(message.value)
  return [
    ...(admin.value ? [{label:'可管理账号', value:unavailable?null:accounts.value.length, icon:'users'},
      {label:'角色类型', value:Object.keys(roles).length, icon:'shield-check'}] : []),
    {label:'近期授权变更', value:unavailable?null:events.value.length, icon:'history'},
    {label:'近期业务变更', value:unavailable?null:businessEvents.value.length, icon:'list-checks'},
  ]
})
function edit(account: Account) {
  editing.value = account
  form.roles = [...account.roles]
  form.scopeIds = [...account.scopeIds]
}
const path = computed(() => `/scopes/${scope.value}/access` as const)
function failure(error: unknown, token: string) {
  if (error instanceof HttpError && error.status === 401) session.invalidateSession(token)
  message.value = error instanceof Error ? error.message : '操作失败'
}
watch([scope, () => session.accessToken, admin, revision], async (_, __, cleanup) => {
  let current = true
  cleanup(() => { current = false })
  const token = session.accessToken
  accounts.value = []
  events.value = []
  businessEvents.value = []
  editing.value = undefined
  message.value = ''
  if (!token) return
  loading.value = true
  try {
    const [list, audit, changes] = await Promise.all([
      admin.value ? request<Account[]>(`${path.value}/accounts`, { accessToken: token }) : [],
      request<Event[]>(`${path.value}/audit`, { accessToken: token }),
      request<typeof businessEvents.value>(`/scopes/${scope.value}/business-audit`,{ accessToken:token }),
    ])
    if (!Array.isArray(list) || !Array.isArray(audit)) throw new Error('授权管理响应不完整')
    if (current) { accounts.value = list; events.value = audit; businessEvents.value = changes ?? [] }
  } catch (error) { if (current) failure(error, token) }
  finally { if (current) loading.value = false }
}, { immediate: true })

async function save() {
  const subject = editing.value
  const token = session.accessToken
  if (!subject || !token || saving.value) return
  saving.value = true
  try {
    await request(`${path.value}/accounts/${subject.id}`, { method: 'PUT', accessToken: token, body: {
      version: subject.version, roles: form.roles, scopeIds: form.scopeIds,
    } })
    if (subject.id === session.session?.userId) await session.refreshSession()
    revision.value++
  } catch (error) { failure(error, token) }
  finally { saving.value = false }
}
</script>

<template>
  <div class="management"><header class="page-head"><div><div class="kicker"><span class="tag deep">系统设置</span>权限与治理</div>
    <h1>系统管理</h1><p>{{admin?'维护授权范围内的账号、数据源用途与模型配置。':'查阅授权范围内的授权变更、业务操作与课程审批记录。'}}</p></div></header>
  <WorkflowMetrics :items="metrics" />
  <nav v-if="admin" class="tabs" aria-label="管理模块"><button v-for="(label,key) in panes" :key="key" :class="['tab',{active:pane===key}]" :aria-pressed="pane===key" @click="pane=key">{{label}}</button></nav>
  <p v-if="message" role="alert">{{ message }} <button @click="revision++">重新查询</button></p>
  <p v-if="loading" role="status">正在加载授权信息…</p>
  <template v-else>
    <div v-if="admin && activePane==='accounts'" class="account-layout">
    <section class="panel"><header class="panel-h"><div><h2>账号与角色</h2><p>管理当前范围内的账号及其授权</p></div><span class="tag">{{accounts.length}} 个账号</span></header>
      <div class="panel-body"><div class="filters"><input v-model="search" type="search" placeholder="搜索账号或编号" aria-label="搜索账号或编号">
        <select v-model="roleFilter" aria-label="筛选角色"><option value="">全部角色</option><option v-for="(label,code) in roles" :key="code" :value="code">{{label}}</option></select></div>
      <div class="table-wrap"><table><thead><tr><th>账号</th><th>角色</th><th>授权范围</th><th>操作</th></tr></thead><tbody>
        <tr v-for="account in filteredAccounts" :key="account.id"><td><strong>{{ account.username }}</strong><small>编号 {{account.id}}</small></td>
          <td><span v-for="role in account.roles" :key="role" class="tag">{{roles[role]??role}}</span></td><td>{{account.scopeIds.map(id=>session.session?.scopes.find(s=>s.id===id)?.label??id).join('、')}}</td><td><button class="btn" @click="edit(account)">编辑授权</button></td></tr>
      </tbody></table></div><p v-if="!filteredAccounts.length && !message" class="empty">未找到符合条件的账号。</p>
      <form v-if="editing" @submit.prevent="save">
        <h3>{{ editing.username }}</h3>
        <fieldset><legend>全局角色</legend><label v-for="(label, code) in roles" :key="code"><input v-model="form.roles" type="checkbox" :value="code">{{ label }}</label></fieldset>
        <fieldset><legend>授权范围</legend><label v-for="item in session.session?.scopes" :key="item.id"><input v-model="form.scopeIds" type="checkbox" :value="item.id">{{ item.label }}</label></fieldset>
        <button :disabled="saving">保存授权</button><button type="button" @click="editing = undefined">取消</button>
      </form>
    </div></section>
      <aside class="panel"><header class="panel-h"><h2>角色分布</h2></header><div class="panel-body">
        <div v-for="item in roleDistribution" :key="item.code" class="distribution"><div class="spread"><span>{{item.label}}</span><b>{{item.count}} 人</b></div><div class="track"><i :style="{width:(accounts.length?100*item.count/accounts.length:0)+'%'}" /></div></div>
      </div></aside></div>
    <ModelAndSources v-if="admin && (activePane==='sources' || activePane==='model')" :scope="scope" :pane="activePane" />
    <div v-if="activePane==='audit'" class="audits">
    <section><h2>授权审计</h2>
      <p v-if="!events.length && !message">当前范围暂无授权变更。</p>
      <table v-else-if="events.length"><thead><tr><th>操作时间</th><th>操作人</th><th>目标账号</th><th>版本</th></tr></thead>
        <tbody><tr v-for="entry in events" :key="entry.id"><td>{{ entry.occurredAt }}</td><td>{{ entry.actorId }}</td><td>{{ entry.targetId }}</td><td>{{ entry.version }}</td></tr></tbody>
      </table>
    </section>
    <section><h2>业务审计</h2>
      <p v-if="!businessEvents.length && !message">当前范围暂无业务变更。</p>
      <table v-if="businessEvents.length"><thead><tr><th>操作时间</th><th>操作人</th><th>业务操作</th><th>对象</th><th>版本</th></tr></thead>
        <tbody><tr v-for="entry in businessEvents" :key="entry.id"><td>{{ entry.occurredAt }}</td><td>{{ entry.actorId }}</td><td :title="entry.action">{{ businessActions[entry.action] ?? entry.action }}</td><td>{{ entry.entityId }}</td><td>{{ entry.version }}</td></tr></tbody>
      </table>
    </section>
    <section aria-label="课程审批审计"><h2>课程审批审计</h2>
      <p v-if="courseError" role="alert">{{ courseError }} <button @click="refreshCourses++">重新查询</button></p>
      <p v-else-if="loadingCourses">正在查询课程审批记录…</p>
      <p v-else-if="!courseEvents.length">当前范围暂无课程审批记录。</p>
      <table v-else><thead><tr><th>操作时间</th><th>操作人</th><th>操作</th><th>对象</th><th>版本</th><th>理由</th></tr></thead>
        <tbody><tr v-for="entry in courseEvents" :key="entry.id"><td>{{ entry.occurredAt }}</td><td>{{ entry.actorId }}</td>
          <td>{{ courseActions[entry.action] ?? entry.action }}</td><td>{{ entry.entity === 'SUGGESTION' ? '建议' : '课程草稿' }} {{ entry.entityId }}</td>
          <td>{{ entry.version }}</td><td>{{ entry.reason }}</td></tr></tbody>
      </table>
    </section>
  </div></template></div>
</template>

<style scoped src="../workspace/workspace.css"></style>
<style scoped>
.management,.audits {display:grid;gap:16px;min-width:0}.management .page-head {margin:0}
.account-layout {display:grid;grid-template-columns:minmax(0,2.2fr) minmax(230px,1fr);gap:16px;align-items:start}
.panel-body,.audits section {padding:16px}.filters {display:flex;flex-wrap:wrap;gap:10px;margin-bottom:14px}
.filters input,.filters select {padding:7px 10px;border:1px solid var(--line);border-radius:5px}
.table-wrap,.audits section {overflow-x:auto}.management table {width:100%;border-collapse:collapse}
.management th,.management td {padding:10px;border-bottom:1px solid var(--line);text-align:left}
.management th {background:var(--soft);font-size:12px}.management td small {display:block;color:var(--muted)}
.management td .tag {margin:2px}.distribution+.distribution {margin-top:14px}.distribution .track {margin-top:6px}
.audits section,.management form {border:1px solid var(--line);border-radius:6px;background:white}
.management form {padding:14px;margin-top:16px}.management fieldset {border:1px solid var(--line);margin:10px 0}.management fieldset label {display:inline-flex;align-items:center;gap:5px;margin:5px}
.management form button {border:1px solid var(--line);border-radius:4px;padding:6px 12px;margin-right:6px}
@media(max-width:820px){.account-layout{grid-template-columns:minmax(0,1fr)}.management .tabs{flex-wrap:wrap}}
</style>
