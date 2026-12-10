<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { useSessionStore } from '../stores/session'
import { request } from '../api/http'
import { useManagementResource, type DictionaryTag } from '../services/management-overview'
import ManagementDialog from './ManagementDialog.vue'
import SkillCandidates from './SkillCandidates.vue'
const props = defineProps<{ scope: string; tags: DictionaryTag[]; query: string }>()
const emit = defineEmits<{ updated: [] }>()
const session = useSessionStore()
const analyst = computed(() => session.session?.roles.includes('DATA_ANALYST'))
const evidence = useManagementResource<{ skills: Record<string, number> }>(() =>
  analyst.value ? `/scopes/${props.scope}/industry-analysis?page=1&size=1` : undefined,
)
const search = ref(''),
  category = ref(''),
  status = ref(''),
  mode = ref<'' | 'edit' | 'merge'>(''),
  busy = ref(false),
  error = ref('')
const rows = computed(() => {
  const counts = evidence.data.value?.skills ?? {}
  const existing = new Set(props.tags.flatMap((t) => [t.label, ...(t.aliases ?? [])]))
  return [
    ...props.tags.map((t) => ({ ...t, n: counts[t.label], state: '已入库' })),
    ...Object.keys(counts)
      .filter((k) => !existing.has(k))
      .map((label) => ({
        id: '',
        label,
        aliases: [],
        category: '未分类',
        version: '',
        n: counts[label],
        state: '待归类',
      })),
  ]
})
const categories = computed(() => Array.from(new Set(rows.value.map((r) => r.category))))
const visible = computed(() =>
  rows.value.filter(
    (r) =>
      (!category.value || r.category === category.value) &&
      (!status.value || r.state === status.value) &&
      [props.query, search.value].every((q) =>
        [r.label, r.id, ...r.aliases].join(' ').toLowerCase().includes(q.toLowerCase()),
      ),
  ),
)
const draft = reactive({ id: '', version: '', label: '', category: '', aliases: '' })
const from = ref(''),
  to = ref('')
function edit(t?: DictionaryTag) {
  Object.assign(draft, {
    id: t?.id ?? '',
    version: t?.version ?? '',
    label: t?.label ?? '',
    category: t?.category ?? '',
    aliases: (t?.aliases ?? []).filter((a) => a !== t?.label).join('、'),
  })
  mode.value = 'edit'
  error.value = ''
}
function merge() {
  from.value = ''
  to.value = ''
  error.value = ''
  mode.value = 'merge'
}
async function save() {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    const merging = mode.value === 'merge'
    const body = merging
      ? {
          from: from.value,
          to: to.value,
          fromVersion: props.tags.find((t) => t.id === from.value)?.version,
          toVersion: props.tags.find((t) => t.id === to.value)?.version,
        }
      : {
          ...draft,
          aliases: draft.aliases
            .split(/[、，,\n]/)
            .map((a) => a.trim())
            .filter(Boolean),
        }
    await request(`/scopes/${props.scope}/skill-dictionary`, {
      accessToken: session.accessToken,
      method: merging ? 'PUT' : 'POST',
      body,
    })
    mode.value = ''
    emit('updated')
    evidence.refresh()
  } catch (e) {
    error.value = e instanceof Error ? e.message : '保存失败'
  } finally {
    busy.value = false
  }
}
</script>
<template>
  <div class="mg-columns">
    <section class="mg-card">
      <header>
        <div>
          <h2>技能标签列表</h2>
          <p>维护标准名称、分类、同义词与关联岗位</p>
        </div>
        <div class="mg-actions">
          <button :disabled="tags.length < 2" @click="merge">合并标签</button
          ><button @click="edit()">⊕ 新增标签</button>
        </div>
      </header>
      <div class="mg-filters">
        <input type="search" v-model="search" aria-label="搜索标签" placeholder="搜索标签名称 / 编码" /><select
          aria-label="标签分类"
          v-model="category"
        >
          <option value="">全部分类</option>
          <option v-for="c in categories">{{ c }}</option></select
        ><select aria-label="标签状态" v-model="status">
          <option value="">全部状态</option>
          <option>已入库</option>
          <option>待归类</option>
        </select>
      </div>
      <p v-if="evidence.error.value" role="alert">
        {{ evidence.error.value }} <button @click="evidence.refresh">重新查询关联岗位</button>
      </p>
      <div class="mg-scroll">
        <table>
          <thead>
            <tr>
              <th>标签编码</th>
              <th>技能标签</th>
              <th>分类</th>
              <th>关联发布</th>
              <th>同义词</th>
              <th>状态</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="r in visible" :key="r.label">
              <td>
                <code>{{ r.id || '—' }}</code>
              </td>
              <td>
                <b>{{ r.label }}</b>
              </td>
              <td>
                <span class="mg-tag">{{ r.category }}</span>
              </td>
              <td>{{ r.n ?? '—' }}</td>
              <td>{{ r.aliases.filter((a) => a !== r.label).join('、') || '—' }}</td>
              <td>
                <span class="mg-tag" :class="{ good: r.id }">{{ r.state }}</span>
              </td>
              <td>
                <button class="mg-link" @click="edit(r)">{{ r.id ? '编辑' : '纳入词库' }}</button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <p class="mg-foot">{{ visible.length ? '显示 ' + visible.length + ' 项技能标签' : '暂无匹配的技能标签' }}</p>
    </section>
    <aside class="mg-stack">
      <section class="mg-card mg-side">
        <h2>标签体系概览</h2>
        <div v-for="c in categories" class="mg-meter">
          <div>
            {{ c }}<span>{{ rows.filter((r) => r.category === c).length }} 项</span>
          </div>
          <progress :max="rows.length" :value="rows.filter((r) => r.category === c).length" />
        </div>
        <p v-if="!rows.length" class="mg-empty">尚无分类统计。</p>
      </section>
      <section class="mg-card mg-side">
        <h2>待处理事项</h2>
        <p>待归类技能 · {{ rows.filter((r) => !r.id).length }} 项</p>
        <SkillCandidates v-if="analyst" :scope="scope" @updated="evidence.refresh" />
      </section>
    </aside>
    <ManagementDialog
      v-if="mode"
      :title="mode === 'merge' ? '合并标签' : draft.id ? '编辑标签' : '新增标签'"
      :busy="busy"
      @close="mode = ''"
      ><form class="mg-form" id="mg-tag" @submit.prevent="save">
        <template v-if="mode === 'edit'"
          ><label>技能名称<input v-model.trim="draft.label" required maxlength="191" /></label
          ><label>分类<input v-model.trim="draft.category" required maxlength="64" list="mg-categories" /></label
          ><datalist id="mg-categories">
            <option v-for="c in categories">{{ c }}</option></datalist
          ><label class="wide"
            >同义词<textarea v-model="draft.aliases" placeholder="多个词可用顿号分隔" /></label></template
        ><template v-else
          ><label
            >来源标签<select aria-label="来源标签" v-model="from" required>
              <option value="">请选择</option>
              <option v-for="t in tags" :value="t.id">{{ t.label }}</option>
            </select></label
          ><label
            >保留标签<select aria-label="保留标签" v-model="to" required>
              <option value="">请选择</option>
              <option v-for="t in tags.filter((t) => t.id !== from)" :value="t.id">{{ t.label }}</option>
            </select></label
          >
          <p class="mg-tip wide">来源标签及其同义词将归入保留标签。</p></template
        >
      </form>
      <p v-if="error" role="alert">{{ error }}</p>
      <template #actions
        ><button @click="mode = ''" :disabled="busy">取消</button
        ><button class="mg-primary" form="mg-tag" :disabled="busy">保存标签</button></template
      ></ManagementDialog
    >
  </div>
</template>
