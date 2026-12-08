<script setup lang="ts">
import { useWorkflow } from './workflows/useWorkflow'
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
const editing = ref<Account>()
const revision = ref(0)
const loading = ref(false)
const saving = ref(false)
const message = ref('')
const form = reactive({ roles: [] as string[], scopeIds: [] as string[] })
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
  <h1>系统管理</h1>
  <p v-if="message" role="alert">{{ message }} <button @click="revision++">重新查询</button></p>
  <p v-if="loading" role="status">正在加载授权信息…</p>
  <template v-else>
    <section v-if="admin">
      <h2>账号与角色</h2>
      <table><thead><tr><th>账号</th><th>角色</th><th>操作</th></tr></thead><tbody>
        <tr v-for="account in accounts" :key="account.id"><td>{{ account.username }}</td>
          <td>{{ account.roles.map(code => roles[code]).join('、') }}</td><td><button @click="edit(account)">编辑授权</button></td></tr>
      </tbody></table>
      <form v-if="editing" @submit.prevent="save">
        <h3>{{ editing.username }}</h3>
        <fieldset><legend>全局角色</legend><label v-for="(label, code) in roles" :key="code"><input v-model="form.roles" type="checkbox" :value="code">{{ label }}</label></fieldset>
        <fieldset><legend>授权范围</legend><label v-for="item in session.session?.scopes" :key="item.id"><input v-model="form.scopeIds" type="checkbox" :value="item.id">{{ item.label }}</label></fieldset>
        <button :disabled="saving">保存授权</button><button type="button" @click="editing = undefined">取消</button>
      </form>
    </section>
    <ModelAndSources v-if="admin" :scope="scope" />
    <section><h2>授权审计</h2>
      <p v-if="!events.length && !message">当前范围暂无授权变更。</p>
      <table v-else-if="events.length"><thead><tr><th>操作时间</th><th>操作人</th><th>目标账号</th><th>版本</th></tr></thead>
        <tbody><tr v-for="entry in events" :key="entry.id"><td>{{ entry.occurredAt }}</td><td>{{ entry.actorId }}</td><td>{{ entry.targetId }}</td><td>{{ entry.version }}</td></tr></tbody>
      </table>
    </section>
    <section><h2>业务审计</h2>
      <p v-if="!businessEvents.length && !message">当前范围暂无业务变更。</p>
      <table v-if="businessEvents.length"><thead><tr><th>操作时间</th><th>操作人</th><th>业务操作</th><th>对象</th><th>版本</th></tr></thead>
        <tbody><tr v-for="entry in businessEvents" :key="entry.id"><td>{{ entry.occurredAt }}</td><td>{{ entry.actorId }}</td><td>{{ entry.action }}</td><td>{{ entry.entityId }}</td><td>{{ entry.version }}</td></tr></tbody>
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
  </template>
</template>

<style scoped>
section { background:white; border:1px solid var(--line); border-radius:6px; padding:16px; margin:12px 0; overflow-x:auto; }
table { width:100%; border-collapse:collapse; } td,th { padding:8px; border-bottom:1px solid var(--line); text-align:left; }
fieldset { margin:10px 0; border:1px solid var(--line); } label { display:inline-block; padding:4px; }
</style>
