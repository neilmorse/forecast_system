import { request } from '../api/http'
import type { Issue } from '../api/types/error'
import type { ImportBatchView, ImportRowView, SubmitImportRequest } from '../api/types/imports'
import type { Page, PageRequest } from '../api/types/page'
import { invalidResponse, mapPage, mapPublicationFields, mapSources, responseCount, responseRecord } from './response'

function importBatchesPath(scopeId: string): `/${string}` {
  return `/scopes/${encodeURIComponent(scopeId)}/import-batches`
}

// Implements: [REQ-02] [AC-02] [AC-18] [INV-07]
function mapImportBatch(value: unknown): ImportBatchView {
  const { id, scopeId, status, revision, createdAt, completedAt, counts } = responseRecord(value, 'ImportBatchView')
  if (typeof id !== 'string' || typeof scopeId !== 'string' || typeof revision !== 'string'
    || typeof createdAt !== 'string' || (completedAt !== null && typeof completedAt !== 'string')
    || (status !== 'REVIEW_REQUIRED' && status !== 'READY' && status !== 'REJECTED' && status !== 'COMMITTED')) {
    invalidResponse('ImportBatchView')
  }

  const result = responseRecord(counts, 'ImportBatchView.counts')
  return {
    id, scopeId, status, revision, createdAt, completedAt,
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
  if (!Array.isArray(value)) invalidResponse('Issue[]')
  return value.map((item) => {
    const { code, message, rowNumber, field } = responseRecord(item, 'Issue')
    if (typeof code !== 'string' || typeof message !== 'string'
      || (field !== undefined && typeof field !== 'string')
      || (rowNumber !== undefined && (typeof rowNumber !== 'number' || !Number.isInteger(rowNumber) || rowNumber < 1))) {
      invalidResponse('Issue')
    }
    return {
      code, message,
      ...(rowNumber === undefined ? {} : { rowNumber }),
      ...(field === undefined ? {} : { field }),
    }
  })
}

// Implements: [AC-02] [AC-18] [INV-01]
function mapImportRow(value: unknown): ImportRowView {
  const { rowNumber, action, publicationId, fields, sources, changes, warnings, issues } =
    responseRecord(value, 'ImportRowView')
  if (typeof rowNumber !== 'number' || !Number.isInteger(rowNumber) || rowNumber < 1
    || (action !== null && action !== 'INSERT' && action !== 'UPDATE' && action !== 'SKIP')
    || (publicationId !== null && typeof publicationId !== 'string') || !Array.isArray(changes)) {
    invalidResponse('ImportRowView')
  }
  return {
    rowNumber, action, publicationId, changes,
    fields: mapPublicationFields(fields), sources: mapSources(sources),
    warnings: mapIssues(warnings), issues: mapIssues(issues),
  }
}

// Implements: [REQ-02] [AC-02] [AC-18]
export async function uploadImportBatch(scopeId: string, file: File, accessToken: string): Promise<ImportBatchView> {
  const body = new FormData()
  body.append('file', file)
  return mapImportBatch(await request(importBatchesPath(scopeId), { method: 'POST', accessToken, body }))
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
