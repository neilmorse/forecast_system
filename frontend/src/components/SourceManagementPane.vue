<script setup lang="ts">
import { computed, ref } from 'vue'
import { useSessionStore } from '../stores/session'
import { request } from '../api/http'
import { useManagementResource, type Schedule, type SourcePolicy } from '../services/management-overview'
import ScheduledSources from './ScheduledSources.vue'
import ModelAndSources from './ModelAndSources.vue'
const props = defineProps<{ scope: string; policies: SourcePolicy[]; query: string }>()
const emit = defineEmits<{ updated: [] }>()
const scheduler = ref<InstanceType<typeof ScheduledSources>>()
const session = useSessionStore(),
  busy = ref(false),
  error = ref(''),
  notice = ref('')
const {
  data,
  error: loadError,
  refresh,
} = useManagementResource<Schedule[]>(() => `/scopes/${props.scope}/scheduled-sources`)
const rows = computed(() => (data.value ?? []).filter((s) => s.name.toLowerCase().includes(props.query.toLowerCase())))
const scheduled = computed(() => (data.value ?? []).filter((s) => s.workerId))
async function queue(s: Schedule) {
  busy.value = true
  error.value = ''
  notice.value = ''
  try {
    await request(`/scopes/${props.scope}/scheduled-sources/${s.id}`, {
      accessToken: session.accessToken,
      method: 'PUT',
      body: { action: 'QUEUE', version: s.version },
    })
    notice.value = s.name + ' 已加入调度队列'
    refresh()
  } catch (e) {
    error.value = e instanceof Error ? e.message : '调度失败'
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
          <h2>数据源配置</h2>
          <p>管理来源的接入配置、更新频率与同步状态</p>
        </div>
      </header>
      <p v-if="loadError || error" role="alert">{{ loadError || error }} <button @click="refresh">刷新</button></p>
      <div class="mg-scroll">
        <table>
          <thead>
            <tr>
              <th>数据源</th>
              <th>接入方式</th>
              <th>更新频率</th>
              <th>最近同步成功</th>
              <th>状态</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="s in rows" :key="s.id">
              <td>
                <div class="mg-identity">
                  <i class="mg-symbol">▦</i><b>{{ s.name }}</b>
                </div>
              </td>
              <td>{{ s.workerId ? '定期接入' : '未配置调度' }}</td>
              <td>{{ s.periodSeconds ? s.periodSeconds + ' 秒' : '按需' }}</td>
              <td>{{ s.lastSuccess?.replace('T', ' ') ?? '—' }}</td>
              <td>
                <span class="mg-tag" :class="{ good: s.workerId && !s.pauseReason }">{{
                  s.pauseReason ? '已暂停' : s.workerId ? '已启用' : '未调度'
                }}</span>
              </td>
              <td>
                <button v-if="s.workerId && !s.pauseReason" class="mg-link" :disabled="busy" @click="queue(s)">
                  立即同步</button
                ><button v-else class="mg-link" @click="scheduler?.configure(s.id)">管理接入</button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <p class="mg-foot">共 {{ rows.length }} 个匹配来源</p>
      <p v-if="notice" role="status">{{ notice }}</p>
      <details class="mg-fold">
        <summary>管理来源用途</summary>
        <ModelAndSources :scope="scope" pane="sources" @updated="emit('updated')" />
      </details>
    </section>
    <aside class="mg-stack">
      <section class="mg-card mg-side">
        <h2>同步队列</h2>
        <div v-for="s in scheduled" class="mg-tip">
          <b>{{ s.name }}</b
          ><small>{{ s.pauseReason ? '已暂停 · ' + s.pauseReason : '下次调度 · ' + (s.dueAt ?? '待安排') }}</small>
        </div>
        <p v-if="!scheduled.length">当前没有定期同步任务。</p>
      </section>
      <section class="mg-card mg-side">
        <h2>来源接入状态</h2>
        <div v-for="p in policies" class="mg-meter">
          <div>
            {{ p.name }}<span>{{ p.teachingFields.length }} 个教学字段</span>
          </div>
          <progress :max="p.availableFields.length || 1" :value="p.teachingFields.length" />
        </div>
        <button class="mg-wide-btn" @click="refresh">刷新同步状态</button>
      </section>
      <div id="mg-schedules"><ScheduledSources ref="scheduler" :scope="scope" @updated="refresh" /></div>
    </aside>
  </div>
</template>
