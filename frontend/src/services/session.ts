import { HttpError, request } from '../api/http'
import type { LoginRequest, LoginResponse, SessionView } from '../api/types/session'

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null
}

function isSessionView(value: unknown): value is SessionView {
  return isRecord(value) && typeof value.userId === 'string'
    && Array.isArray(value.roles) && value.roles.every((role) => typeof role === 'string')
    && Array.isArray(value.scopes) && value.scopes.every((scope) => isRecord(scope)
      && typeof scope.id === 'string' && typeof scope.label === 'string')
}

// Implements: [REQ-01] [AC-25]
export async function login(credentials: LoginRequest): Promise<LoginResponse> {
  const response = await request('/session', { method: 'POST', body: credentials })
  if (!isRecord(response) || typeof response.accessToken !== 'string' || !response.accessToken.trim()
    || response.tokenType !== 'Bearer' || typeof response.expiresAt !== 'string'
    || !Number.isFinite(Date.parse(response.expiresAt)) || !isSessionView(response.session)) {
    throw new HttpError('INVALID_RESPONSE', '响应不符合 LoginResponse 契约', { kind: 'parse' })
  }
  const { accessToken, tokenType, expiresAt, session } = response
  return { accessToken, tokenType, expiresAt, session }
}

// Implements: [REQ-01] [AC-25]
export async function getSession(accessToken: string): Promise<SessionView> {
  const response = await request('/session', { accessToken })
  if (!isSessionView(response)) {
    throw new HttpError('INVALID_RESPONSE', '响应不符合 SessionView 契约', { kind: 'parse' })
  }
  return response
}

// Implements: [REQ-01] [AC-25]
export async function logout(accessToken: string): Promise<void> {
  const response = await request('/session', { method: 'DELETE', accessToken })
  if (response !== undefined) {
    throw new HttpError('INVALID_RESPONSE', '登出响应应为 204', { kind: 'parse' })
  }
}
