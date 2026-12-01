// Implements: [REQ-01] [AC-25]
export interface LoginRequest {
  username: string
  password: string
}

export interface SessionView {
  userId: string
  roles: string[]
  scopes: Array<{ id: string; label: string }>
}

export interface LoginResponse {
  accessToken: string
  tokenType: 'Bearer'
  expiresAt: string
  session: SessionView
}
