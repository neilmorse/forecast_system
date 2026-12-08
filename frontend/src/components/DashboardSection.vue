<script setup lang="ts">
import { ref, shallowRef, watch } from 'vue'
import { RouterLink, type RouteLocationRaw } from 'vue-router'
import { HttpError } from '../api/http'
import { useSessionStore } from '../stores/session'

interface Overview {
  total: number
  rows: { id: string; label: string; detail?: string | null; to?: RouteLocationRaw }[]
}
const props = defineProps<{
  title: string; scopeId: string; destination: string
  load: (scope: string, token: string) => Promise<Overview>
}>()
const session = useSessionStore()
const overview = shallowRef<Overview>()
const errorMessage = ref('')
const retry = ref(0)
watch([() => props.scopeId, () => session.accessToken, retry], async ([scope, token], _, onCleanup) => {
  let current = true
  onCleanup(() => { current = false })
  overview.value = undefined
  errorMessage.value = ''
  if (!token) return
  try {
    const response = await props.load(scope, token)
    if (current) overview.value = response
  } catch (error) {
    if (!current) return
    if (error instanceof HttpError && error.status === 401) session.invalidateSession(token)
    errorMessage.value = error instanceof Error ? error.message : '加载失败'
  }
}, { immediate: true, flush: 'sync' })
</script>

<template>
  <section class="card">
    <header><h2>{{ title }}</h2><RouterLink :to="{ name: destination, params: { scopeId } }">查看{{ title }} →</RouterLink></header>
    <template v-if="overview">
      <p class="count"><strong>{{ overview.total.toLocaleString('zh-CN') }}</strong> 条</p>
      <ul v-if="overview.rows.length">
        <li v-for="row in overview.rows" :key="row.id">
          <RouterLink v-if="row.to" :to="row.to">{{ row.label }}</RouterLink><span v-else>{{ row.label }}</span>
          <small>{{ row.detail }}</small>
        </li>
      </ul>
      <p v-else>当前范围暂无{{ title }}。</p>
    </template>
    <p v-else-if="errorMessage" role="alert">{{ errorMessage }} <button type="button" @click="retry++">重试</button></p>
    <p v-else role="status">正在加载{{ title }}…</p>
  </section>
</template>

<style scoped>
.card { min-width: 0; padding: 18px 20px; background: white; border: 1px solid var(--line); border-radius: 6px; }
header, li { display: flex; align-items: baseline; justify-content: space-between; gap: 10px; }
h2 { font-size: 16px; margin: 0; }
a { color: var(--blue); }
header a, small, p { font-size: 12px; }
p { color: var(--muted); margin-bottom: 0; }
.count { margin: 12px 0; }
strong { color: var(--ink); font-size: 32px; }
ul { padding: 0; margin: 0; }
li { border-top: 1px solid var(--line); padding: 9px 0; overflow-wrap: anywhere; }
</style>
