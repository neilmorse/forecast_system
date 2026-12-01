import type { ErrorResponse, Issue } from './types/error'

interface RequestOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'DELETE'
  accessToken?: string
  body?: object
}

interface ErrorDetails {
  kind: 'http' | 'network' | 'parse'
  status?: number
  requestId?: string
  batchId?: string
  issues?: Issue[]
}

export class HttpError extends Error {
  readonly kind: ErrorDetails['kind']
  readonly status?: number
  readonly requestId?: string
  readonly batchId?: string
  readonly issues: Issue[]

  constructor(readonly code: string, message: string, details: ErrorDetails, cause?: unknown) {
    super(message, { cause })
    this.name = 'HttpError'
    this.kind = details.kind
    this.status = details.status
    this.requestId = details.requestId
    this.batchId = details.batchId
    this.issues = details.issues ?? []
  }
}

function isIssue(value: unknown): value is Issue {
  return typeof value === 'object' && value !== null
    && 'code' in value && typeof value.code === 'string'
    && 'message' in value && typeof value.message === 'string'
    && (!('rowNumber' in value) || (typeof value.rowNumber === 'number'
      && Number.isInteger(value.rowNumber) && value.rowNumber > 0))
    && (!('field' in value) || typeof value.field === 'string')
}

function isErrorResponse(value: unknown): value is ErrorResponse {
  return typeof value === 'object' && value !== null
    && 'code' in value && typeof value.code === 'string'
    && 'message' in value && typeof value.message === 'string'
    && 'requestId' in value && typeof value.requestId === 'string'
    && (!('batchId' in value) || typeof value.batchId === 'string')
    && 'issues' in value && Array.isArray(value.issues) && value.issues.every(isIssue)
}

// Implements: [REQ-01] [REQ-02] [AC-02] [AC-18] [AC-25]
export async function request<T = unknown>(
  path: `/${string}`,
  { method = 'GET', accessToken, body }: RequestOptions = {},
): Promise<T | undefined> {
  const headers = new Headers({ Accept: 'application/json' })
  if (accessToken !== undefined) headers.set('Authorization', `Bearer ${accessToken}`)

  let requestBody: BodyInit | undefined
  if (body instanceof FormData) {
    requestBody = body
  } else if (body !== undefined) {
    headers.set('Content-Type', 'application/json')
    requestBody = JSON.stringify(body)
  }

  let response: Response
  try {
    response = await fetch(`/api${path}`, { method, headers, body: requestBody, mode: 'same-origin' })
  } catch (cause) {
    throw new HttpError('NETWORK_ERROR', '无法连接到服务', { kind: 'network' }, cause)
  }

  if (response.status === 204) return

  const { status } = response
  const requestId = response.headers.get('X-Request-Id') ?? undefined
  let payload: unknown
  try {
    payload = await response.json()
    if (!response.ok && !isErrorResponse(payload)) {
      throw new TypeError('响应不符合 ErrorResponse 契约')
    }
  } catch (cause) {
    if (response.ok) {
      throw new HttpError('INVALID_RESPONSE', '无法解析服务响应', {
        kind: 'parse', status, requestId,
      }, cause)
    }
    throw new HttpError('HTTP_ERROR', `请求失败（HTTP ${status}）`, {
      kind: 'http', status, requestId,
    }, cause)
  }

  if (response.ok) return payload as T
  const error = payload as ErrorResponse
  throw new HttpError(error.code, error.message, {
    kind: 'http',
    status,
    requestId: error.requestId,
    batchId: error.batchId,
    issues: error.issues.map(({ code, message, rowNumber, field }) => ({ code, message, rowNumber, field })),
  })
}
