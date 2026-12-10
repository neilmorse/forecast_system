<script setup lang="ts">
import { usePagedHistory } from '../services/usePagedHistory'
import AuditPageControls from '../components/AuditPageControls.vue'
import WorkflowMetrics from './workflows/WorkflowMetrics.vue'
import ModelConnectionsPane from '../components/ModelConnectionsPane.vue'
import SkillDictionaryPane from '../components/SkillDictionaryPane.vue'
import SourceManagementPane from '../components/SourceManagementPane.vue'
import ManagementDialog from '../components/ManagementDialog.vue'
import { useManagementResource, type DictionaryTag, type SourcePolicy } from '../services/management-overview'
import { computed, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { HttpError, request } from '../api/http'
import { useSessionStore } from '../stores/session'

interface Account {
  lastLogin?: string
  status: string
  displayName?: string
  department?: string
  id: string
  username: string
  roles: string[]
  scopeIds: string[]
  version: string
}
interface Event {
  id: string
  actorId: string
  targetId: string
  occurredAt: string
  version: string
}

const session = useSessionStore()
const route = useRoute()
const scope = computed(() => String(route.params.scopeId))
const admin = computed(() => session.session?.roles.includes('SYSTEM_ADMIN'))
const roles: Record<string, string> = {
  SYSTEM_ADMIN: '系统管理员',
  AUDITOR: '审计员',
  DATA_ANALYST: '数据分析员',
  PROGRAM_LEAD: '专业负责人',
  TEACHER: '教师',
}
const accounts = ref<Account[]>([])
interface BusinessEvent {
  id: string
  actorId: string
  entityId: string
  action: string
  version: string
  occurredAt: string
}
interface CourseEvent extends BusinessEvent {
  entity: string
  reason: string
}
interface LoginEvent {
  id: string
  userId: string
  outcome: string
  occurredAt: string
}
const accessAudit = usePagedHistory<Event>(() => `/scopes/${scope.value}/access/audit`)
const businessAudit = usePagedHistory<BusinessEvent>(() => `/scopes/${scope.value}/business-audit`)
const courseAudit = usePagedHistory<CourseEvent>(() => `/scopes/${scope.value}/course-audit`)
const modelAudit = usePagedHistory<BusinessEvent>(() => `/scopes/${scope.value}/model-audit`)
const loginAudit = usePagedHistory<LoginEvent>(() => `/scopes/${scope.value}/access/login-audit`)
const { rows: events } = accessAudit
const { rows: businessEvents } = businessAudit
const { rows: courseEvents } = courseAudit
const courseActions: Record<string, string> = {
  CREATE: '创建',
  SYNC_TAGS: '同步产业技能标签',
  MODEL_GRANT: '课程模型用途授权',
  PROPOSE: '提出建议',
  ACCEPT: '采纳建议',
  SAVE: '保存草稿',
  SUBMIT: '提交审批',
  APPROVE: '批准生效',
  RETURN: '退回',
}
const businessActions: Record<string, string> = {
  MODEL_SAVE: '保存模型接入',
  MODEL_SELECT: '选择部署模型',
  ROUTE_SAVE: '保存路由策略',
  TAG_SAVE: '保存技能标签',
  TAG_MERGE: '合并技能标签',
  SKILL_CONFIRM: '确认候选技能',
  CLASSIFICATION: '确认岗位分类',
  SOURCE_POLICY: '调整来源用途',
  REPORT_CREATE: '编制报告',
  REPORT_SUBMIT: '提交报告',
  REPORT_PUBLISH: '发布报告',
  REPORT_RETURN: '退回报告',
  REPORT_SAVE: '保存报告',
}
type Pane = 'accounts' | 'skills' | 'sources' | 'model' | 'audit'
const panes: Record<Exclude<Pane, 'audit'>, string> = {
  accounts: '账号与角色',
  skills: '技能标签体系',
  sources: '数据源配置',
  model: 'AI 大模型配置',
}
const pane = ref<Pane>('accounts')
const activePane = computed(() => (admin.value ? pane.value : 'audit'))
const search = ref('')
const roleFilter = ref('')
const roleDistribution = computed(() =>
  Object.entries(roles).map(([code, label]) => ({
    code,
    label,
    count: accounts.value.filter((account) => account.roles.includes(code)).length,
  })),
)
const statusFilter = ref('')
const query = computed(() => String(route.query.q ?? '').trim())
const filteredAccounts = computed(() =>
  accounts.value.filter(
    (a) =>
      (!roleFilter.value || a.roles.includes(roleFilter.value)) &&
      (!statusFilter.value || a.status === statusFilter.value) &&
      [search.value, query.value].every((q) =>
        [a.username, a.displayName, a.department, a.id].join(' ').toLowerCase().includes(q.trim().toLowerCase()),
      ),
  ),
)
const tags = useManagementResource<DictionaryTag[]>(() =>
  admin.value ? `/scopes/${scope.value}/skill-dictionary` : undefined,
)
const sources = useManagementResource<SourcePolicy[]>(() =>
  admin.value ? `/scopes/${scope.value}/source-policies` : undefined,
)
const dialog = ref<'' | 'create' | 'edit' | 'matrix'>(''),
  submitError = ref(''),
  notice = ref('')
const draft = reactive({ username: '', password: '', displayName: '', department: '', roles: [] as string[] })
const matrix = [
  ['查阅报告', Object.keys(roles)],
  ['产业分析', ['DATA_ANALYST']],
  ['数据导入', ['DATA_ANALYST']],
  ['课程维护', ['TEACHER']],
  ['建议审批', ['PROGRAM_LEAD']],
  ['账号管理', ['SYSTEM_ADMIN']],
  ['操作审计', ['SYSTEM_ADMIN', 'AUDITOR']],
] as [string, string[]][]
function loginTime(date?: string) {
  return date
    ? new Date(date).toLocaleString('zh-CN', {
        month: '2-digit',
        day: '2-digit',
        hour: '2-digit',
        minute: '2-digit',
        hour12: false,
      })
    : '—'
}
function close() {
  dialog.value = ''
  draft.password = ''
  submitError.value = ''
}
function create() {
  Object.assign(draft, { username: '', password: '', department: '', displayName: '', roles: [] })
  submitError.value = ''
  dialog.value = 'create'
}
async function createAccount() {
  if (saving.value) return
  saving.value = true
  submitError.value = ''
  try {
    await request(`${path.value}/accounts`, { method: 'POST', accessToken: session.accessToken, body: draft })
    close()
    notice.value = '账号已创建'
    pane.value = 'accounts'
    revision.value++
    accessAudit.refresh()
  } catch (e) {
    submitError.value = e instanceof Error ? e.message : '创建失败'
  } finally {
    saving.value = false
  }
}
const editing = ref<Account>()
const revision = ref(0)
const loading = ref(false)
const saving = ref(false)
const message = ref('')
const form = reactive({ roles: [] as string[], scopeIds: [] as string[] })
const metrics = computed(() => {
  return [
    {
      label: '系统账号',
      value: loading.value || message.value ? null : accounts.value.length,
      unit: '个',
      icon: 'users',
      note: '当前授权范围内可管理的账号',
    },
    {
      label: '角色类型',
      value: Object.keys(roles).length,
      unit: '类',
      icon: 'shield-check',
      note: '按角色与数据范围授权',
    },
    { label: '技能标签', value: tags.data.value?.length ?? null, unit: '项', icon: 'tags', note: '当前范围已入库标签' },
    {
      label: '数据源',
      value: sources.data.value?.length ?? null,
      unit: '个',
      icon: 'database',
      note: '已登记来源与接入配置',
    },
  ]
})
function selectPane(key: Pane) {
  pane.value = key
  notice.value = ''
}
function toggleAudit() {
  pane.value = pane.value === 'audit' ? 'accounts' : 'audit'
  if (pane.value === 'audit') {
    accessAudit.refresh()
    businessAudit.refresh()
    courseAudit.refresh()
    modelAudit.refresh()
    loginAudit.refresh()
  }
}
function edit(account: Account) {
  dialog.value = 'edit'
  submitError.value = ''
  editing.value = account
  form.roles = [...account.roles]
  form.scopeIds = [...account.scopeIds]
}
watch([scope, admin], () => {
  close()
  pane.value = 'accounts'
  notice.value = ''
  search.value = ''
})
const path = computed(() => `/scopes/${scope.value}/access` as const)
function failure(error: unknown, token: string) {
  if (error instanceof HttpError && error.status === 401) session.invalidateSession(token)
  message.value = error instanceof Error ? error.message : '操作失败'
}
watch(
  [scope, () => session.accessToken, admin, revision],
  async (_, __, cleanup) => {
    let current = true
    cleanup(() => {
      current = false
    })
    const token = session.accessToken
    accounts.value = []
    editing.value = undefined
    message.value = ''
    if (!token) return
    loading.value = true
    try {
      const list = admin.value ? await request<Account[]>(`${path.value}/accounts`, { accessToken: token }) : []
      if (!Array.isArray(list)) throw new Error('授权管理响应不完整')
      if (current) accounts.value = list
    } catch (error) {
      if (current) failure(error, token)
    } finally {
      if (current) loading.value = false
    }
  },
  { immediate: true },
)

async function save() {
  const subject = editing.value
  const token = session.accessToken
  if (!subject || !token || saving.value) return
  saving.value = true
  try {
    await request(`${path.value}/accounts/${subject.id}`, {
      method: 'PUT',
      accessToken: token,
      body: {
        version: subject.version,
        roles: form.roles,
        scopeIds: form.scopeIds,
      },
    })
    if (subject.id === session.session?.userId) await session.refreshSession()
    close()
    notice.value = '授权已保存'
    revision.value++
    accessAudit.refresh()
  } catch (error) {
    submitError.value = error instanceof Error ? error.message : '授权保存失败'
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <div class="management">
    <header class="mg-heading">
      <div>
        <div class="kicker"><span class="mg-tag">系统设置</span>账号权限 · 技能标签 · 数据源接入</div>
        <h1>系统管理</h1>
        <p>
          {{
            admin
              ? '维护系统账号与角色权限，治理产业技能标签体系，配置招聘与产业数据源。'
              : '查阅授权范围内的授权变更、业务操作与课程审批记录。'
          }}
        </p>
      </div>
      <div v-if="admin" class="mg-actions">
        <button @click="toggleAudit">
          <i class="ico" data-i="history" />{{ pane === 'audit' ? '返回管理' : '操作日志' }}</button
        ><button class="mg-primary" @click="create"><i class="ico" data-i="users" />新增账号</button>
      </div>
    </header>
    <WorkflowMetrics v-if="admin" :items="metrics" />
    <nav v-if="admin" class="mg-tabs" aria-label="管理模块">
      <button
        v-for="(label, key) in panes"
        :key="key"
        :aria-pressed="pane === key"
        @click="selectPane(key)"
      >
        {{ label }}
      </button>
    </nav>
    <p v-if="message" role="alert">{{ message }} <button @click="revision++">重新查询账号</button></p>
    <p v-if="tags.error.value" role="alert">
      {{ tags.error.value }} <button @click="tags.refresh">重新查询标签</button>
    </p>
    <p v-if="sources.error.value" role="alert">
      {{ sources.error.value }} <button @click="sources.refresh">重新查询来源</button>
    </p>
    <p v-if="notice" role="status">{{ notice }}</p>
    <div v-if="admin && activePane === 'accounts'" class="mg-columns">
      <section class="mg-card" aria-labelledby="mg-account-list-title">
        <header>
          <div>
            <h2 id="mg-account-list-title">账号列表</h2>
            <p>按角色维度管理账号与访问权限</p>
          </div>
          <div class="mg-actions">
            <small>显示 {{ filteredAccounts.length }} 个账号</small>
            <button @click="revision++">↻ 刷新</button>
            <button type="button" class="mg-primary" @click="create"><i class="ico" data-i="users" />新增账号</button>
          </div>
        </header>
        <div class="mg-filters">
          <input type="search" v-model="search" placeholder="搜索账号 / 部门" aria-label="搜索账号或编号" /><select
            v-model="roleFilter"
            aria-label="筛选角色"
          >
            <option value="">全部角色</option>
            <option v-for="(label, code) in roles" :value="code">{{ label }}</option></select
          ><select v-model="statusFilter" aria-label="筛选状态">
            <option value="">全部状态</option>
            <option value="ACTIVE">启用</option>
            <option value="DISABLED">停用</option>
          </select>
        </div>
        <div class="mg-scroll">
          <table>
            <thead>
              <tr>
                <th>账号 / 姓名</th>
                <th>部门</th>
                <th>角色</th>
                <th>授权范围</th>
                <th>最近登录</th>
                <th>状态</th>
                <th>操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="(a, i) in filteredAccounts" :key="a.id">
                <td>
                  <div class="mg-identity">
                    <i class="mg-symbol round" :style="{ '--h': (205 + i * 52) % 360 }">{{
                      (a.displayName || a.username).slice(0, 1).toUpperCase()
                    }}</i>
                    <div>
                      <b>{{ a.displayName || a.username }}</b
                      ><small v-if="a.displayName">{{ a.username }}</small
                      ><small>编号 {{ a.id }}</small>
                    </div>
                  </div>
                </td>
                <td>{{ a.department || '—' }}</td>
                <td>
                  <span v-for="r in a.roles" class="mg-tag">{{ roles[r] ?? r }}</span>
                </td>
                <td>
                  {{ a.scopeIds.map((id) => session.session?.scopes.find((s) => s.id === id)?.label ?? id).join('、') }}
                </td>
                <td>{{ loginTime(a.lastLogin) }}</td>
                <td>
                  <span class="mg-tag" :class="{ good: a.status === 'ACTIVE' }">{{
                    a.status === 'ACTIVE' ? '启用' : '停用'
                  }}</span>
                </td>
                <td><button class="mg-link" @click="edit(a)">编辑授权</button></td>
              </tr>
            </tbody>
          </table>
        </div>
        <p class="mg-foot">
          {{
            loading
              ? '正在加载账号…'
              : filteredAccounts.length
                ? '账号与授权变更均记录至审计日志。'
                : '未找到符合条件的账号。'
          }}
        </p>
      </section>
      <aside class="mg-stack">
        <section class="mg-card mg-side">
          <h2>角色分布</h2>
          <div v-for="item in roleDistribution" class="mg-meter">
            <div>
              {{ item.label }} <span>{{ item.count }} 人</span>
            </div>
            <progress :max="accounts.length || 1" :value="item.count" />
          </div>
          <p class="mg-tip">一个账号可以同时拥有多个角色。</p>
        </section>
        <section class="mg-card mg-side">
          <h2>权限矩阵</h2>
          <div class="mg-scroll">
            <table class="mg-matrix">
              <thead>
                <tr>
                  <th>权限项</th>
                  <th v-for="name in roles" :title="name">{{ name.slice(0, 2) }}</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="[action, allowed] in matrix">
                  <td>{{ action }}</td>
                  <td v-for="(_, key) in roles">{{ allowed.includes(key) ? '✓' : '–' }}</td>
                </tr>
              </tbody>
            </table>
          </div>
          <button class="mg-wide-btn" @click="dialog = 'matrix'">查看完整权限配置</button>
        </section>
      </aside>
    </div>
    <SkillDictionaryPane
      v-if="admin && activePane === 'skills'"
      :scope="scope"
      :tags="tags.data.value ?? []"
      :query="query"
      @updated="tags.refresh"
    />
    <SourceManagementPane
      v-if="admin && activePane === 'sources'"
      :scope="scope"
      :policies="sources.data.value ?? []"
      :query="query"
      @updated="sources.refresh"
    />
    <ModelConnectionsPane v-if="admin && activePane === 'model'" :key="scope" :scope="scope" :query="query" />
    <ManagementDialog
      v-if="admin && dialog"
      :title="dialog === 'create' ? '新增账号' : dialog === 'edit' ? '编辑授权' : '权限矩阵'"
      :busy="saving"
      @close="close"
    >
      <div v-if="dialog === 'matrix'" class="mg-scroll">
        <table>
          <thead>
            <tr>
              <th>权限项</th>
              <th v-for="name in roles">{{ name }}</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="[action, allowed] in matrix">
              <td>{{ action }}</td>
              <td v-for="(_, key) in roles">{{ allowed.includes(key) ? '✓' : '–' }}</td>
            </tr>
          </tbody>
        </table>
      </div>
      <form v-else id="mg-account" class="mg-form" @submit.prevent="dialog === 'create' ? createAccount() : save()">
        <template v-if="dialog === 'create'"
          ><label
            >登录账号<input
              v-model.trim="draft.username"
              required
              maxlength="191"
              pattern="[a-zA-Z0-9._@\-]+"
              autocomplete="off" /></label
          ><label
            >初始密码<input
              type="password"
              required
              minlength="8"
              maxlength="72"
              v-model="draft.password"
              autocomplete="new-password" /></label
          ><label>姓名<input v-model.trim="draft.displayName" maxlength="191" /></label
          ><label>部门<input v-model.trim="draft.department" maxlength="191" /></label>
          <fieldset class="wide">
            <legend>全局角色</legend>
            <label v-for="(name, key) in roles"
              ><input v-model="draft.roles" type="checkbox" :value="key" />{{ name }}</label
            >
          </fieldset>
          <p class="mg-tip wide">
            授权范围 · {{ session.session?.scopes.find((s) => s.id === scope)?.label ?? scope }}
          </p></template
        >
        <template v-else
          ><p class="wide">{{ editing?.username }}</p>
          <fieldset class="wide">
            <legend>全局角色</legend>
            <label v-for="(name, key) in roles"
              ><input v-model="form.roles" type="checkbox" :value="key" />{{ name }}</label
            >
          </fieldset>
          <fieldset class="wide">
            <legend>授权范围</legend>
            <label v-for="s in session.session?.scopes"
              ><input v-model="form.scopeIds" type="checkbox" :value="s.id" />{{ s.label }}</label
            >
          </fieldset></template
        >
      </form>
      <p v-if="submitError" role="alert">{{ submitError }}</p>
      <template #actions
        ><button @click="close" :disabled="saving">{{ dialog === 'matrix' ? '关闭' : '取消' }}</button
        ><button
          v-if="dialog !== 'matrix'"
          form="mg-account"
          class="mg-primary"
          :disabled="saving || (dialog === 'create' && !draft.roles.length)"
        >
          {{ dialog === 'create' ? '创建账号' : '保存授权' }}
        </button></template
      ></ManagementDialog
    >
    <div v-if="activePane === 'audit'" class="audits">
      <section>
        <h2>授权审计</h2>
        <p v-if="!events.length && !accessAudit.loading.value && !accessAudit.error.value">当前范围暂无授权变更。</p>
        <table v-else-if="events.length">
          <thead>
            <tr>
              <th>操作时间</th>
              <th>操作人</th>
              <th>目标账号</th>
              <th>版本</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="entry in events" :key="entry.id">
              <td>{{ entry.occurredAt }}</td>
              <td>{{ entry.actorId }}</td>
              <td>{{ entry.targetId }}</td>
              <td>{{ entry.version }}</td>
            </tr>
          </tbody>
        </table>
        <AuditPageControls :history="accessAudit" />
      </section>
      <section>
        <h2>业务审计</h2>
        <p v-if="!businessEvents.length && !businessAudit.loading.value && !businessAudit.error.value">
          当前范围暂无业务变更。
        </p>
        <table v-if="businessEvents.length">
          <thead>
            <tr>
              <th>操作时间</th>
              <th>操作人</th>
              <th>业务操作</th>
              <th>对象</th>
              <th>版本</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="entry in businessEvents" :key="entry.id">
              <td>{{ entry.occurredAt }}</td>
              <td>{{ entry.actorId }}</td>
              <td :title="entry.action">{{ businessActions[entry.action] ?? entry.action }}</td>
              <td>{{ entry.entityId }}</td>
              <td>{{ entry.version }}</td>
            </tr>
          </tbody>
        </table>
        <AuditPageControls :history="businessAudit" />
      </section>
      <section aria-label="模型配置审计">
        <h2>模型配置审计</h2>
        <p v-if="!modelAudit.rows.value.length && !modelAudit.loading.value && !modelAudit.error.value">
          当前范围暂无模型配置变更。
        </p>
        <table v-if="modelAudit.rows.value.length">
          <thead>
            <tr>
              <th>操作时间</th>
              <th>操作人</th>
              <th>操作</th>
              <th>模型编号</th>
              <th>配置版本</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="entry in modelAudit.rows.value" :key="entry.id">
              <td>{{ entry.occurredAt }}</td>
              <td>{{ entry.actorId }}</td>
              <td>{{ businessActions[entry.action] ?? entry.action }}</td>
              <td>{{ entry.entityId }}</td>
              <td>{{ entry.version }}</td>
            </tr>
          </tbody>
        </table>
        <AuditPageControls :history="modelAudit" />
      </section>
      <section aria-label="课程审批审计">
        <h2>课程审批审计</h2>
        <p v-if="!courseEvents.length && !courseAudit.loading.value && !courseAudit.error.value">
          当前范围暂无课程审批记录。
        </p>
        <table v-if="courseEvents.length">
          <thead>
            <tr>
              <th>操作时间</th>
              <th>操作人</th>
              <th>操作</th>
              <th>对象</th>
              <th>版本</th>
              <th>理由</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="entry in courseEvents" :key="entry.id">
              <td>{{ entry.occurredAt }}</td>
              <td>{{ entry.actorId }}</td>
              <td>{{ courseActions[entry.action] ?? entry.action }}</td>
              <td>
                {{
                  entry.entity === 'SUGGESTION'
                    ? '建议'
                    : entry.entity === 'COURSE'
                      ? '课程'
                      : entry.entity === 'COURSE_SYSTEM'
                        ? '课程体系'
                        : '课程草稿'
                }}
                {{ entry.entityId }}
              </td>
              <td>{{ entry.version }}</td>
              <td>{{ entry.reason }}</td>
            </tr>
          </tbody>
        </table>
        <AuditPageControls :history="courseAudit" />
      </section>
      <section aria-label="登录审计">
        <h2>登录审计</h2>
        <p v-if="!loginAudit.rows.value.length && !loginAudit.loading.value && !loginAudit.error.value">
          当前范围暂无登录记录。
        </p>
        <table v-if="loginAudit.rows.value.length">
          <thead>
            <tr>
              <th>登录时间</th>
              <th>账号编号</th>
              <th>结果</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="entry in loginAudit.rows.value" :key="entry.id">
              <td>{{ entry.occurredAt }}</td>
              <td>{{ entry.userId }}</td>
              <td>{{ entry.outcome === 'SUCCESS' ? '登录成功' : '登录被拒绝' }}</td>
            </tr>
          </tbody>
        </table>
        <AuditPageControls :history="loginAudit" />
      </section>
    </div>
    <footer class="mg-bottom">
      <span>产业数据库与人才需求预测系统 · 系统管理</span><span>角色权限 · 操作留痕</span>
    </footer>
  </div>
</template>
<style scoped src="../workspace/workspace.css"></style>
<style scoped src="../workspace/assets/icons.css"></style>
<style src="../workspace/management.css"></style>
