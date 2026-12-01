import type { Issue } from './error'
import type { PublicationField, PublicationFields, SourceView } from './publications'

// Implements: [REQ-02] [AC-02] [AC-18] [INV-07]
export interface ImportBatchView {
  id: string
  scopeId: string
  status: 'REVIEW_REQUIRED' | 'READY' | 'REJECTED' | 'COMMITTED'
  revision: string
  createdAt: string
  completedAt: string | null
  counts: {
    insert: number
    update: number
    skip: number
    warningRows: number
    errorRows: number
  }
}

export interface ImportRowView {
  rowNumber: number
  action: 'INSERT' | 'UPDATE' | 'SKIP' | null
  publicationId: string | null
  fields: PublicationFields
  sources: SourceView[]
  changes: FieldChange[]
  warnings: Issue[]
  issues: Issue[]
}

interface FieldChange {
  field: PublicationField
  previousValue: string | null
  proposedValue: string | null
  confirmation: Confirmation | null
}

interface Confirmation {
  basis: string
  confirmedBy: string
  confirmedAt: string
}

export interface SubmitImportRequest {
  revision: string
}
