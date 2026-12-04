import { computed, onScopeDispose, ref, shallowRef, watchEffect, type InjectionKey, type ShallowRef } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { HttpError } from '../../api/http'
import type { ImportBatchView } from '../../api/types/imports'
import type { Page } from '../../api/types/page'
import { useSessionStore } from '../../stores/session'

export const uploadRejectionKey: InjectionKey<ShallowRef<HttpError | undefined>> = Symbol('uploadRejection')

export function useWorkspace() {
  const route = useRoute()
  const router = useRouter()
  const session = useSessionStore()
  const scopeId = computed(() => String(route.params.scopeId))
  let active = true
  onScopeDispose(() => { active = false })

  function current(path: string, token: string) {
    return active && route.path === path && session.accessToken === token
  }

  function requestError(reason: unknown, token: string) {
    if (reason instanceof HttpError && reason.status === 401) session.invalidateSession(token)
    return reason instanceof Error ? reason : new Error('请求失败，请稍后重试。', { cause: reason })
  }

  return { route, router, session, scopeId, current, requestError }
}

export function requestMessage(error: Error) {
  if (!(error instanceof HttpError)) return error.message
  const message = error.status === 403 ? '权限不足，无法完成操作。'
    : error.status === 404 ? '记录不存在或不可查看。' : error.message
  return error.requestId ? `${message}（请求标识 ${error.requestId}）` : message
}

export function canRetry(error: Error) {
  return !(error instanceof HttpError && (error.status === 403 || error.status === 404))
}

export function checkBatch(batch: ImportBatchView, scopeId: string, batchId = batch.id) {
  if (batch.scopeId !== scopeId || batch.id !== batchId) {
    throw new HttpError('INVALID_RESPONSE', '响应中的批次与请求不符', { kind: 'parse' })
  }
  return batch
}

export function useWorkspaceQuery<T>(load: (token: string) => Promise<T> | undefined) {
  const { session, route, current, requestError } = useWorkspace()
  const routePath = computed(() => route.path)
  const data = shallowRef<T>()
  const error = shallowRef<Error>()
  const pending = ref(false)
  const attempt = ref(0)

  watchEffect((onCleanup) => {
    const token = session.accessToken
    const path = routePath.value
    void attempt.value
    data.value = undefined
    error.value = undefined
    const request = token ? load(token) : undefined
    pending.value = request !== undefined
    if (!request || !token) return

    let valid = true
    onCleanup(() => { valid = false })
    const canApply = () => valid && current(path, token)

    void request.then((value) => {
      if (canApply()) data.value = value
    }, (reason: unknown) => {
      if (canApply()) error.value = requestError(reason, token)
    }).finally(() => {
      if (canApply()) pending.value = false
    })
  })

  return { data, error, pending, reload: () => { attempt.value++ } }
}

export const pageSize = 20

export function useWorkspacePagination() {
  const route = useRoute()
  const router = useRouter()
  const page = computed(() => {
    const value = route.query.page
    const number = typeof value === 'string' && /^\d+$/.test(value) ? Number(value) : 1
    return Number.isSafeInteger(number) && number > 0 ? number : 1
  })

  async function changePage(next: number) {
    await router.push({ query: { ...route.query, page: next === 1 ? undefined : String(next) } })
  }

  return { page, changePage }
}

export function pages(result: Page<unknown> | undefined) {
  return result ? Math.max(1, Math.ceil(result.total / result.size)) : 1
}
