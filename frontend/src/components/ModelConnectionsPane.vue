<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { request } from '../api/http'
import { useSessionStore } from '../stores/session'
import { useManagementResource, type Inventory, type Connection } from '../services/management-overview'
import ManagementDialog from './ManagementDialog.vue'
import ModelAndSources from './ModelAndSources.vue'
import CourseModelGrants from './CourseModelGrants.vue'
const props = defineProps<{ scope: string; query: string }>()
const path = computed(() => `/scopes/${props.scope}` as const)
const { data, error, loading, refresh } = useManagementResource<Inventory>(() => `${path.value}/model-connections`)
const session = useSessionStore()
const rows = computed(() => data.value?.connections ?? [])
const filtered = computed(() =>
  rows.value.filter((c) => (c.model + ' ' + c.provider).toLowerCase().includes(props.query.toLowerCase())),
)
const total = computed(() => rows.value.reduce((sum, c) => sum + Number(c.tokens ?? 0), 0))
const budgeted = computed(() => rows.value.filter((c) => c.quota > 0))
const budget = computed(() => budgeted.value.reduce((sum, c) => sum + Number(c.quota), 0))
const usedBudget = computed(() => budgeted.value.reduce((sum, c) => sum + Number(c.tokens ?? 0), 0))
const missingUsage = computed(() => rows.value.some((c) => Number(c.calls) > 0 && c.tokens === null))
const dialog = ref<'' | 'model' | 'route' | 'quota'>(''),
  busy = ref(false),
  notice = ref(''),
  problem = ref('')
const legacy = ref(false)
const editing = ref<Connection>()
const form = reactive({
  model: '',
  provider: '',
  endpoint: '',
  apiKey: '',
  enabled: true,
  notes: '',
  quota: 0,
  warningPercent: 80,
})
const routing = reactive({ primaryId: '', backupId: '', enabled: false, thresholdCount: 2, notes: '', version: '0' })
function close() {
  form.apiKey = ''
  dialog.value = ''
  problem.value = ''
}
function model(c?: Connection, mode: 'model' | 'quota' = 'model') {
  editing.value = c
  problem.value = ''
  Object.assign(form, {
    model: c?.model ?? '',
    provider: c?.provider ?? '',
    endpoint: c?.endpoint ?? data.value?.allowedEndpoints[0] ?? '',
    apiKey: '',
    enabled: c ? !!c.enabled : true,
    notes: c?.notes ?? '',
    quota: Number(c?.quota ?? 0),
    warningPercent: Number(c?.warningPercent ?? 80),
  })
  dialog.value = mode
}
function route() {
  const r = data.value!.route
  Object.assign(routing, {
    primaryId: r.primaryId ?? rows.value.find((c) => c.enabled)?.id ?? '',
    backupId: r.backupId ?? '',
    enabled: !!r.enabled,
    thresholdCount: r.thresholdCount,
    notes: r.notes ?? '',
    version: r.version,
  })
  problem.value = ''
  dialog.value = 'route'
}
async function write(resource: string, method: 'POST' | 'PUT', body: object) {
  if (busy.value) return
  busy.value = true
  notice.value = ''
  problem.value = ''
  try {
    await request(`${path.value}/${resource}`, { accessToken: session.accessToken, method, body })
    close()
    notice.value = '配置已保存'
    refresh()
  } catch (e) {
    problem.value = e instanceof Error ? e.message : '保存失败'
  } finally {
    busy.value = false
  }
}
function saveModel() {
  const c = editing.value
  return write('model-connections' + (c ? '/' + c.id : ''), c ? 'PUT' : 'POST', { ...form, version: c?.version })
}
function toggle(c: Connection) {
  return write('model-connections/' + c.id, 'PUT', {
    model: c.model,
    provider: c.provider,
    endpoint: c.endpoint,
    enabled: !c.enabled,
    notes: c.notes,
    version: c.version,
    quota: c.quota,
    warningPercent: c.warningPercent,
  })
}
function inRoute(c: Connection) {
  return [data.value?.route.primaryId, data.value?.route.backupId].includes(c.id)
}
</script>
<template>
  <div class="mg-columns">
    <section class="mg-card">
      <header>
        <div>
          <h2>大模型接入配置</h2>
          <p>配置分析、抽取、报告生成等场景使用的模型与调用参数</p>
        </div>
        <div class="mg-actions">
          <button :disabled="!data || !rows.length" @click="route">路由策略</button
          ><button :disabled="!data" @click="model()">⊕ 新增模型</button>
        </div>
      </header>
      <p v-if="error" role="alert">{{ error }} <button @click="refresh">重新查询</button></p>
      <p v-if="loading" role="status">正在读取模型配置…</p>
      <div class="mg-scroll">
        <table>
          <thead>
            <tr>
              <th>模型 / 服务商</th>
              <th>本月调用</th>
              <th>状态</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="c in filtered" :key="c.id">
              <td>
                <div class="mg-identity">
                  <i class="mg-symbol">✧</i>
                  <div>
                    <b>{{ c.model }}</b
                    ><small>{{ c.provider }} · API 接口</small>
                  </div>
                </div>
              </td>
              <td>{{ Number(c.calls).toLocaleString() }}</td>
              <td>
                <span class="mg-tag" :class="{ good: c.enabled }">{{ c.enabled ? '启用' : '停用' }}</span>
              </td>
              <td>
                <button class="mg-link" @click="model(c)">配置</button
                ><button
                  class="mg-link"
                  :disabled="busy || (!!c.enabled && inRoute(c))"
                  :title="inRoute(c) ? '请先在路由策略中更换此模型' : ''"
                  @click="toggle(c)"
                >
                  {{ c.enabled ? '停用' : '启用' }}
                </button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-if="data && !filtered.length" class="mg-empty">当前没有匹配的模型接入。</p>
      <p v-if="notice" role="status">{{ notice }}</p>
      <p v-if="problem && !dialog" role="alert">{{ problem }}</p>
    </section>
    <aside class="mg-stack">
      <section class="mg-card mg-side">
        <h2>模型用量</h2>
        <div class="mg-total">
          <small>本月已报告用量</small>
          <div class="mg-budget">
            <strong>{{ data ? total.toLocaleString() : '—' }} <small>tokens</small></strong
            ><span v-if="budget">{{ ((usedBudget * 100) / budget).toFixed(1) }}% · 已设预算</span>
          </div>
          <small v-if="missingUsage">部分调用尚无用量回执</small>
        </div>
        <div v-for="c in rows" :key="c.id" class="mg-meter">
          <div>
            <b>{{ c.model }}</b
            ><span
              >{{ c.tokens === null ? '暂无回执' : Number(c.tokens).toLocaleString() }} /
              {{ c.quota ? Number(c.quota).toLocaleString() : '未设预算' }}</span
            >
          </div>
          <progress :value="Number(c.tokens ?? 0)" :max="Number(c.quota) || Math.max(1, total)" />
          <div>
            <small>{{
              c.quota && Number(c.tokens) * 100 >= c.quota * c.warningPercent ? '已达预警阈值' : '本月累计'
            }}</small
            ><button class="mg-link" @click="model(c, 'quota')">调整预算与预警</button>
          </div>
        </div>
        <p v-if="data?.route.primaryId">当前路由 · {{ data.route.onBackup ? '备用模型' : '主模型' }}</p>
      </section>
      <CourseModelGrants :scope="scope" />
      <details class="mg-card mg-fold" @toggle="legacy = ($event.target as HTMLDetailsElement).open">
        <summary>部署凭据接入</summary>
        <p>保存后将选择该端点作为主模型，并关闭现有主备策略。</p>
        <ModelAndSources v-if="legacy" :scope="scope" pane="model" @updated="refresh" />
      </details>
    </aside>
    <ManagementDialog
      v-if="dialog"
      :title="
        dialog === 'route'
          ? '模型路由策略'
          : dialog === 'quota'
            ? '调整预算与预警'
            : editing
              ? '配置模型接入'
              : '新增模型接入'
      "
      :busy="busy"
      :description="
        dialog === 'route'
          ? '主模型连续调用失败时，按策略切换至备用模型。'
          : dialog === 'model'
            ? '填写服务商与调用信息，凭据加密保存。'
            : '按月统计服务商回传的 token 用量。'
      "
      @close="close"
    >
      <form
        v-if="dialog === 'route'"
        id="mg-model-form"
        class="mg-form"
        @submit.prevent="write('model-routing', 'PUT', routing)"
      >
        <label
          >主模型<select aria-label="主模型" v-model="routing.primaryId" required>
            <option v-for="c in rows.filter((c) => c.enabled)" :value="c.id">{{ c.model }}</option>
          </select></label
        >
        <label
          >备用模型<select aria-label="备用模型" v-model="routing.backupId" :required="routing.enabled">
            <option value="">未选择</option>
            <option v-for="c in rows.filter((c) => c.enabled && c.id !== routing.primaryId)" :value="c.id">
              {{ c.model }}
            </option>
          </select></label
        >
        <label
          >触发条件<select aria-label="触发条件" v-model.number="routing.thresholdCount">
            <option v-for="i in 5" :value="i">连续失败 {{ i }} 次</option>
          </select></label
        >
        <label
          >策略状态<select aria-label="策略状态" v-model="routing.enabled">
            <option :value="true">启用</option>
            <option :value="false">停用</option>
          </select></label
        >
        <label class="wide"
          >策略说明<textarea v-model.trim="routing.notes" maxlength="1000" placeholder="填写适用场景和切换原因" />
        </label>
        <p class="wide mg-tip">保存策略后从主模型开始，达到失败阈值时自动切换。</p>
      </form>
      <form v-else id="mg-model-form" class="mg-form" @submit.prevent="saveModel">
        <template v-if="dialog === 'model'"
          ><label
            >模型名称<input required v-model.trim="form.model" placeholder="如 DeepSeek-V3.2" maxlength="150" /></label
          ><label
            >服务商<input
              required
              v-model.trim="form.provider"
              list="mg-providers"
              maxlength="80"
              placeholder="选择或填写" /></label
          ><datalist id="mg-providers">
            <option v-for="p in ['深度求索', '阿里云百炼', '智谱 AI', 'TokEasy']">{{ p }}</option>
          </datalist>
          <label
            >接入方式<select aria-label="接入方式">
              <option>API 接口</option>
            </select></label
          ><label class="wide"
            >API Base URL<select required v-model="form.endpoint">
              <option v-for="url in data?.allowedEndpoints" :value="url">{{ url }}</option>
            </select></label
          >
          <label class="wide"
            >API Key<input
              type="password"
              autocomplete="new-password"
              v-model="form.apiKey"
              :required="!editing || editing.endpoint !== form.endpoint"
              maxlength="4096"
              :placeholder="editing ? '留空保留已存凭据' : '仅写入保存，保存后不可查看'"
          /></label>
          <label
            >初始状态<select aria-label="初始状态" v-model="form.enabled">
              <option :value="true">启用</option>
              <option :value="false">停用</option>
            </select></label
          ><label class="wide"
            >备注<textarea v-model.trim="form.notes" maxlength="1000" placeholder="填写调用用途或联系人" /></label
        ></template>
        <template v-else
          ><label
            >月度预算（tokens）<input
              type="number"
              min="0"
              max="1000000000000"
              step="1"
              required
              v-model.number="form.quota" /></label
          ><label
            >预警阈值（%）<input type="number" min="1" max="100" required v-model.number="form.warningPercent"
          /></label>
          <p class="mg-tip wide">月度预算用于用量预警，设为 0 可取消预算。</p></template
        >
      </form>
      <p v-if="problem" role="alert">{{ problem }}</p>
      <template #actions
        ><button :disabled="busy" @click="close">取消</button
        ><button form="mg-model-form" class="mg-primary" :disabled="busy">
          {{ dialog === 'route' ? '保存策略' : dialog === 'quota' ? '保存预算' : '保存模型' }}
        </button></template
      >
    </ManagementDialog>
  </div>
</template>
