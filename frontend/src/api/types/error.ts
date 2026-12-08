// Implements: [AC-18] [AC-25]
export interface Issue {
  code: string
  rowNumber?: number
  sourceIndex?: number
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

// Implements: [AC-18] [AC-24] [AC-27] [AC-28]
export function isIssue(value: unknown): value is Issue {
  return typeof value === 'object' && value !== null
    && 'code' in value && typeof value.code === 'string'
    && 'message' in value && typeof value.message === 'string'
    && (!('rowNumber' in value) || (typeof value.rowNumber === 'number'
      && Number.isInteger(value.rowNumber) && value.rowNumber > 0))
    && (!('sourceIndex' in value) || (typeof value.sourceIndex === 'number'
      && Number.isSafeInteger(value.sourceIndex) && value.sourceIndex > 0))
    && (!('field' in value) || typeof value.field === 'string')
}

export function projectIssue({ code, message, rowNumber, sourceIndex, field }: Issue): Issue {
  return {
    code, message,
    ...(rowNumber === undefined ? {} : { rowNumber }),
    ...(sourceIndex === undefined ? {} : { sourceIndex }),
    ...(field === undefined ? {} : { field }),
  }
}
