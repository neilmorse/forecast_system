import type { Issue } from './error'
import type { PublicationField, PublicationFields, SourceView } from './publications'

// Implements: [REQ-02] [AC-02] [AC-18] [INV-07]
export interface ImportBatchView {
  id: string
  scopeId: string
  status: 'MAPPING_REQUIRED' | 'PENDING_VALIDATION' | 'REVIEW_REQUIRED' | 'READY' | 'REJECTED' | 'COMMITTED'
  revision: string
  fileName: string | null
  processedAt: string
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
  missingAnalysisFields: AnalysisField[]
  warnings: Issue[]
  issues: Issue[]
}

export interface FieldChange {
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

// Implements: [AC-21] [AC-22] [AC-30]
export interface FieldConfirmation {
  rowNumber: number
  field: PublicationField
  basis: string
}

export interface ConfirmationsRequest {
  revision: string
  confirmations: FieldConfirmation[]
}

export interface SubmitImportRequest {
  revision: string
}

// Implements: [AC-02] [AC-27] [AC-28] [AC-29]
export const analysisFieldNames = ['workCity', 'industryCategory', 'skillRequirements', 'publishedOn'] as const
export type AnalysisField = typeof analysisFieldNames[number]
export type MappingTarget = PublicationField | keyof SourceView
export type ImportTemplateFormat = 'xlsx' | 'csv'

export interface ColumnMapping {
  sourceIndex: number
  sourceName: string | null
  targetField: MappingTarget | null
  matchMethod: 'SAME_NAME' | 'MANUAL' | 'UNMATCHED'
  confirmed: boolean
  sampleValues: string[]
}

export interface MappingView {
  batchId: string
  revision: string
  columns: ColumnMapping[]
}

export interface SaveMappingRequest {
  revision: string
  columns: { sourceIndex: number; targetField: MappingTarget | null; identityBasis?: string | null }[]
}
