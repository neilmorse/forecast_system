import { request } from '../api/http'
import { isIssue, projectIssue, type Issue } from '../api/types/error'
import {
  analysisFieldNames, type AnalysisField, type ColumnMapping, type ConfirmationsRequest, type FieldChange, type ImportBatchView, type ImportRowView,
  type ImportTemplateFormat, type MappingTarget, type MappingView, type SaveMappingRequest, type SubmitImportRequest,
} from '../api/types/imports'
import { publicationFieldNames, sourceFieldNames } from '../api/types/publications'
import type { Page, PageRequest } from '../api/types/page'
import { invalidResponse, mapPage, mapPublicationFields, mapSources, responseCount, responseRecord } from './response'

function importBatchesPath(scopeId: string): `/${string}` {
  return `/scopes/${encodeURIComponent(scopeId)}/import-batches`
}

// Implements: [REQ-02] [AC-02] [AC-18] [INV-07]
function mapImportBatch(value: unknown): ImportBatchView {
  const { id, scopeId, status, revision, fileName, processedAt, createdAt, completedAt, counts } = responseRecord(value, 'ImportBatchView')
  if (typeof id !== 'string' || typeof scopeId !== 'string' || typeof revision !== 'string'
    || (fileName !== null && typeof fileName !== 'string') || typeof processedAt !== 'string'
    || typeof createdAt !== 'string' || (completedAt !== null && typeof completedAt !== 'string')
    || (status !== 'MAPPING_REQUIRED' && status !== 'PENDING_VALIDATION'
      && status !== 'REVIEW_REQUIRED' && status !== 'READY' && status !== 'REJECTED' && status !== 'COMMITTED')) {
    invalidResponse('ImportBatchView')
  }

  const result = responseRecord(counts, 'ImportBatchView.counts')
  return {
    id, scopeId, status, revision, fileName, processedAt, createdAt, completedAt,
    counts: {
      insert: responseCount(result.insert, 'ImportBatchView.counts.insert'),
      update: responseCount(result.update, 'ImportBatchView.counts.update'),
      skip: responseCount(result.skip, 'ImportBatchView.counts.skip'),
      warningRows: responseCount(result.warningRows, 'ImportBatchView.counts.warningRows'),
      errorRows: responseCount(result.errorRows, 'ImportBatchView.counts.errorRows'),
    },
  }
}

// Implements: [AC-18]
function mapIssues(value: unknown): Issue[] {
  if (!Array.isArray(value) || !value.every(isIssue)) invalidResponse('Issue[]')
  return value.map(projectIssue)
}

function isField<T extends string>(names: readonly T[], value: unknown): value is T {
  return typeof value === 'string' && (names as readonly string[]).includes(value)
}

// Implements: [AC-02] [AC-24]. Keep only the authorized change and its confirmation.
function mapChange(value: unknown): FieldChange {
  const { field, previousValue, proposedValue, confirmation } = responseRecord(value, 'FieldChange')
  if (!isField(publicationFieldNames, field)
    || (previousValue !== null && typeof previousValue !== 'string')
    || (proposedValue !== null && typeof proposedValue !== 'string')) invalidResponse('FieldChange')
  if (confirmation === null) return { field, previousValue, proposedValue, confirmation }
  const { basis, confirmedBy, confirmedAt } = responseRecord(confirmation, 'Confirmation')
  if (typeof basis !== 'string' || typeof confirmedBy !== 'string' || typeof confirmedAt !== 'string') {
    invalidResponse('Confirmation')
  }
  return { field, previousValue, proposedValue, confirmation: { basis, confirmedBy, confirmedAt } }
}

// Implements: [AC-02] [AC-18] [INV-01]
function mapImportRow(value: unknown): ImportRowView {
  const { rowNumber, action, publicationId, fields, sources, changes, missingAnalysisFields, warnings, issues } =
    responseRecord(value, 'ImportRowView')
  if (typeof rowNumber !== 'number' || !Number.isInteger(rowNumber) || rowNumber < 1
    || (action !== null && action !== 'INSERT' && action !== 'UPDATE' && action !== 'SKIP')
    || (publicationId !== null && typeof publicationId !== 'string') || !Array.isArray(changes)) {
    invalidResponse('ImportRowView')
  }
  if (!Array.isArray(missingAnalysisFields)
    || !missingAnalysisFields.every((field): field is AnalysisField => isField(analysisFieldNames, field))) {
    invalidResponse('ImportRowView.missingAnalysisFields')
  }
  return {
    rowNumber, action, publicationId, changes: changes.map(mapChange), missingAnalysisFields,
    fields: mapPublicationFields(fields), sources: mapSources(sources),
    warnings: mapIssues(warnings), issues: mapIssues(issues),
  }
}

// Implements: [AC-02] [AC-24] [AC-27]
export function downloadImportTemplate(scopeId: string, accessToken: string, format?: ImportTemplateFormat): Promise<Blob> {
  const path = `/scopes/${encodeURIComponent(scopeId)}/import-template` as const
  return request(format ? `${path}?format=${format}` : path, {
    accessToken,
    binaryMediaType: format === 'csv' ? 'text/csv' : 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
  })
}

const mappingTargets: readonly MappingTarget[] = [...publicationFieldNames, ...sourceFieldNames]

function mapColumn(value: unknown): ColumnMapping {
  const { sourceIndex, sourceName, targetField, matchMethod, confirmed, sampleValues } = responseRecord(value, 'ColumnMapping')
  if (typeof sourceIndex !== 'number' || !Number.isSafeInteger(sourceIndex) || sourceIndex < 1
    || (sourceName !== null && typeof sourceName !== 'string')
    || (targetField !== null && !isField(mappingTargets, targetField))
    || (matchMethod !== 'SAME_NAME' && matchMethod !== 'MANUAL' && matchMethod !== 'UNMATCHED')
    || typeof confirmed !== 'boolean' || !Array.isArray(sampleValues) || !sampleValues.every(v => typeof v === 'string')) {
    invalidResponse('ColumnMapping')
  }
  return { sourceIndex, sourceName, targetField, matchMethod, confirmed, sampleValues }
}

function mapMapping(value: unknown, expectedBatchId: string): MappingView {
  const { batchId, revision, columns } = responseRecord(value, 'MappingView')
  if (batchId !== expectedBatchId || typeof revision !== 'string' || !Array.isArray(columns)) invalidResponse('MappingView')
  return { batchId, revision, columns: columns.map(mapColumn) }
}

// Implements: [AC-24] [AC-27]
export async function readSourceHeaders(scopeId: string, id: string, revision: string, file: File, accessToken: string) {
  const body = new FormData()
  body.append('file', file)
  body.append('revision', revision)
  const result = await request(`${importBatchesPath(scopeId)}/${encodeURIComponent(id)}/mapping`, { method: 'POST', body, accessToken })
  if (!Array.isArray(result) || !result.every(value => value === null || typeof value === 'string')) invalidResponse('sourceHeaders')
  return result as (string | null)[]
}

export interface SkillTagSuggestion { term: string; label: string }

export async function matchImportTags(scope: string, id: string, revision: string, file: File, token: string,
  offset: number, snapshot?: string) {
  const body = new FormData()
  body.append('file', file)
  body.append('revision', revision)
  body.append('offset', String(offset))
  if (snapshot) body.append('snapshot', snapshot)
  const result = responseRecord(await request(`${importBatchesPath(scope)}/${encodeURIComponent(id)}/skill-tags`,
    { method: 'POST', body, accessToken: token }), 'ImportTags')
  if (!Array.isArray(result.tags) || typeof result.hasEvidence !== 'boolean' || typeof result.snapshot !== 'string'
      || (result.next !== null && (typeof result.next !== 'number' || !Number.isSafeInteger(result.next) || result.next <= offset))) {
    invalidResponse('ImportTags')
  }
  const tags = result.tags.map(value => {
    const { term, label } = responseRecord(value, 'ImportTag')
    if (typeof term !== 'string' || typeof label !== 'string' || !term || !label) invalidResponse('ImportTag')
    return { term, label }
  })
  return { tags, next: result.next, snapshot: result.snapshot, hasEvidence: result.hasEvidence }
}

export async function getImportMapping(scopeId: string, batchId: string, accessToken: string): Promise<MappingView> {
  const path = `${importBatchesPath(scopeId)}/${encodeURIComponent(batchId)}/mapping` as const
  return mapMapping(await request(path, { accessToken }), batchId)
}

// Implements: [AC-27] [AC-28]. Send only the selection for each source column.
export async function saveImportMapping(
  scopeId: string, batchId: string, { revision, columns }: SaveMappingRequest, accessToken: string,
): Promise<MappingView> {
  const body = { revision, columns: columns.map(({ sourceIndex, targetField, identityBasis }) => ({ sourceIndex, targetField, identityBasis })) }
  const path = `${importBatchesPath(scopeId)}/${encodeURIComponent(batchId)}/mapping` as const
  return mapMapping(await request(path, { method: 'PUT', accessToken, body }), batchId)
}

// Implements: [AC-02] [AC-27] [AC-28]
export async function previewImportBatch(
  scopeId: string, batchId: string, file: File, revision: string, accessToken: string,
): Promise<ImportBatchView> {
  const body = new FormData()
  body.append('file', file)
  body.append('revision', revision)
  const path = `${importBatchesPath(scopeId)}/${encodeURIComponent(batchId)}/preview` as const
  const result = responseRecord(await request(path, { method: 'POST', accessToken, body }), 'ImportPreview')
  return mapImportBatch(result)
}

// Implements: [REQ-02] [AC-02] [AC-18]
export async function uploadImportBatch(scopeId: string, file: File, accessToken: string, sheetIndex?: number): Promise<ImportBatchView | { worksheets: string[] }> {
  const body = new FormData()
  body.append('file', file)
  if (sheetIndex !== undefined) body.append('sheetIndex', String(sheetIndex))
  const response = responseRecord(await request(importBatchesPath(scopeId), { method: 'POST', accessToken, body }), 'Upload')
  if ('worksheets' in response) {
    const names = response.worksheets
    if (!Array.isArray(names) || names.length < 2 || !names.every(name => typeof name === 'string')) invalidResponse('worksheets')
    return { worksheets: names }
  }
  return mapImportBatch(response)
}

// Implements: [REQ-02] [AC-02]
export async function listImportBatches(
  scopeId: string, { page, size }: PageRequest, accessToken: string,
): Promise<Page<ImportBatchView>> {
  const response = await request(`${importBatchesPath(scopeId)}?page=${page}&size=${size}`, { accessToken })
  return mapPage(response, mapImportBatch)
}

// Implements: [REQ-02] [AC-02] [AC-18]
export async function getImportBatch(scopeId: string, batchId: string, accessToken: string): Promise<ImportBatchView> {
  const response = await request(`${importBatchesPath(scopeId)}/${encodeURIComponent(batchId)}`, { accessToken })
  return mapImportBatch(response)
}

// Implements: [REQ-02] [AC-02] [AC-18]
export async function listImportRows(
  scopeId: string, batchId: string, { page, size }: PageRequest, accessToken: string,
): Promise<Page<ImportRowView>> {
  const path = `${importBatchesPath(scopeId)}/${encodeURIComponent(batchId)}/rows?page=${page}&size=${size}` as const
  return mapPage(await request(path, { accessToken }), mapImportRow)
}

// Implements: [REQ-02] [AC-02] [AC-18] [INV-07]
export async function submitImportBatch(
  scopeId: string, batchId: string, revision: string, accessToken: string,
): Promise<ImportBatchView> {
  const body: SubmitImportRequest = { revision }
  const path = `${importBatchesPath(scopeId)}/${encodeURIComponent(batchId)}/submit` as const
  return mapImportBatch(await request(path, { method: 'POST', accessToken, body }))
}

// Implements: [AC-21] [AC-22] [AC-30]
export async function saveConfirmations(
  scopeId: string, batchId: string, { revision, confirmations }: ConfirmationsRequest, accessToken: string,
): Promise<ImportBatchView> {
  const path = `${importBatchesPath(scopeId)}/${encodeURIComponent(batchId)}/confirmations` as const
  const body = { revision, confirmations: confirmations.map(({ rowNumber, field, basis }) => ({ rowNumber, field, basis })) }
  return mapImportBatch(await request(path, { method: 'PUT', accessToken, body }))
}
