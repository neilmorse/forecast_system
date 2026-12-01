// Implements: [AC-18] [AC-25]
export interface Issue {
  code: string
  rowNumber?: number
  field?: string
  message: string
}

export interface ErrorResponse {
  code: string
  message: string
  requestId: string
  batchId?: string
  issues: Issue[]
}
