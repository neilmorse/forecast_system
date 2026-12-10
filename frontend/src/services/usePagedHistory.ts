import { ref, shallowRef, watch } from 'vue'
import { request, HttpError } from '../api/http'
import { useSessionStore } from '../stores/session'

export function usePagedHistory<T extends { id: string }>(path: () => `/${string}`) {
  const session = useSessionStore()
  const rows = shallowRef<T[]>([])
  const hasMore = ref(false)
  const loading = ref(false)
  const error = ref('')
  const revision = ref(0)
  let generation = 0

  async function load(beforeId?: string) {
    const token = session.accessToken
    if (!token) return
    const version = generation
    loading.value = true
    error.value = ''
    try {
      const base = path()
      const url = beforeId ? `${base}${base.includes('?') ? '&' : '?'}beforeId=${encodeURIComponent(beforeId)}` as const : base
      const entries = await request<T[]>(url, { accessToken: token })
      if (!Array.isArray(entries)) throw new Error('历史记录响应不完整')
      if (generation === version) {
        rows.value = beforeId ? [...rows.value, ...entries] : entries
        hasMore.value = entries.length === 100
      }
    } catch (e) {
      if (generation !== version) return
      if (e instanceof HttpError && e.status === 401) session.invalidateSession(token)
      if (e instanceof HttpError && e.status === 403) { rows.value = []; hasMore.value = false }
      error.value = e instanceof Error ? e.message : '历史记录查询失败'
    } finally {
      if (generation === version) loading.value = false
    }
  }
  watch([path, () => session.accessToken, revision], (_, __, cleanup) => {
    cleanup(() => { generation++ })
    rows.value = []; hasMore.value = false; loading.value = false; error.value = ''
    void load()
  }, { immediate: true })
  function more() {
    if (!loading.value && hasMore.value) return load(rows.value[rows.value.length - 1].id)
  }
  return { rows, hasMore, more, loading, error, refresh: () => revision.value++ }
}
