import { ref, shallowRef, watch } from 'vue'
import { HttpError, request } from '../api/http'
import { useSessionStore } from '../stores/session'

export interface SourcePolicy {
  id: string
  name: string
  version: string
  originalAvailable: boolean
  leadVerifyOriginal: boolean
  availableFields: string[]
  teachingFields: string[]
  modelFields: string[]
}
export interface Schedule {
  id: string
  name: string
  version: string
  workerId: string | null
  periodSeconds: number | null
  lastSuccess: string | null
  gapSince: string | null
  pauseReason: string | null
  dueAt: string | null
}

export function useManagementResource<T>(path: () => `/${string}` | undefined) {
  const session = useSessionStore()
  const data = shallowRef<T>(),
    error = ref(''),
    loading = ref(false),
    revision = ref(0)
  watch(
    [path, () => session.accessToken, revision],
    async ([url, token], _, cleanup) => {
      let current = true
      cleanup(() => {
        current = false
      })
      data.value = undefined
      error.value = ''
      loading.value = !!url && !!token
      if (!url || !token) return
      try {
        const result = await request<T>(url, { accessToken: token })
        if (result === undefined) throw new Error('查询未返回数据')
        if (current) data.value = result
      } catch (cause) {
        if (current) {
          error.value = cause instanceof Error ? cause.message : '查询失败'
          if (cause instanceof HttpError && cause.status === 401) session.invalidateSession(token)
        }
      } finally {
        if (current) loading.value = false
      }
    },
    { immediate: true },
  )
  return { data, error, loading, refresh: () => revision.value++ }
}
export interface DictionaryTag {
  id: string
  label: string
  category: string
  version: string
  aliases: string[]
}
export interface Connection {
  id: string
  model: string
  provider: string
  endpoint: string
  enabled: boolean
  notes: string
  version: string
  calls: number
  tokens: number | null
  quota: number
  warningPercent: number
}
export interface Routing {
  primaryId?: string
  backupId?: string
  enabled: boolean
  thresholdCount: number
  notes?: string
  version: string
  onBackup?: boolean
}
export interface Inventory {
  connections: Connection[]
  route: Routing
  allowedEndpoints: string[]
}
