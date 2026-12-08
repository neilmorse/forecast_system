import { defineStore } from 'pinia'
import { computed, onScopeDispose, ref } from 'vue'
import { HttpError } from '../api/http'
import type { LoginRequest, LoginResponse } from '../api/types/session'
import * as sessionService from '../services/session'

// Implements: [REQ-01] [AC-25] [INV-01]
export const useSessionStore = defineStore('session', () => {
  const loginResponse = ref<LoginResponse>()
  const selectedScopeId = ref<string>()
  const accessToken = computed(() => loginResponse.value?.accessToken)
  const tokenType = computed(() => loginResponse.value?.tokenType)
  const expiresAt = computed(() => loginResponse.value?.expiresAt)
  const session = computed(() => loginResponse.value?.session)
  const isAuthenticated = computed(() => loginResponse.value !== undefined)
  const canImport = computed(() => session.value?.roles.includes('DATA_ANALYST') === true)
  const canAnalyze = computed(() => session.value?.roles.some(role => ['DATA_ANALYST', 'TEACHER', 'PROGRAM_LEAD'].includes(role)) === true)
  let expiryTimer: ReturnType<typeof setTimeout> | undefined
  let loginAttempt = 0
  let sessionQuery = 0

  function clearSession() {
    clearTimeout(expiryTimer)
    expiryTimer = undefined
    loginResponse.value = undefined
    selectedScopeId.value = undefined
  }

  // Implements: [REQ-01] [AC-25]. A delayed 401 for an earlier JWT cannot clear a new session.
  function invalidateSession(accessToken: string) {
    if (loginResponse.value?.accessToken === accessToken) clearSession()
  }

  function requireSession(): LoginResponse {
    const current = loginResponse.value
    if (current === undefined) throw new Error('请重新登录')
    if (Date.parse(current.expiresAt) <= Date.now()) {
      clearSession()
      throw new Error('会话已过期，请重新登录')
    }
    return current
  }

  async function login(credentials: LoginRequest): Promise<void> {
    const attempt = ++loginAttempt
    const response = await sessionService.login(credentials)
    if (attempt !== loginAttempt) throw new Error('登录请求已失效')
    const remaining = Date.parse(response.expiresAt) - Date.now()
    if (remaining <= 0) throw new Error('会话已过期，请重新登录')

    clearTimeout(expiryTimer)
    selectedScopeId.value = undefined
    loginResponse.value = response
    expiryTimer = setTimeout(clearSession, remaining)
  }

  async function refreshSession(): Promise<void> {
    const current = requireSession()
    const query = ++sessionQuery
    try {
      const view = await sessionService.getSession(current.accessToken)
      if (loginResponse.value !== current) throw new Error('会话已变更，请重新查询')
      if (query !== sessionQuery) throw new Error('会话查询已被更新的请求取代')
      requireSession()

      if (!view.scopes.some(({ id }) => id === selectedScopeId.value)) {
        selectedScopeId.value = undefined
      }
      current.session = view
    } catch (error) {
      if (loginResponse.value === current && error instanceof HttpError && error.status === 401) {
        clearSession()
      }
      throw error
    }
  }

  function selectScope(scopeId: string) {
    const { session } = requireSession()
    if (!session.scopes.some(({ id }) => id === scopeId)) throw new Error('未获授权的范围')
    selectedScopeId.value = scopeId
  }

  async function logout(): Promise<void> {
    const token = accessToken.value
    loginAttempt++
    clearSession()
    if (token !== undefined) await sessionService.logout(token)
  }

  onScopeDispose(() => {
    loginAttempt++
    clearSession()
  })

  return {
    canImport, canAnalyze, loginResponse, selectedScopeId, accessToken, tokenType, expiresAt, session, isAuthenticated,
    login, refreshSession, selectScope, logout, invalidateSession,
  }
})
