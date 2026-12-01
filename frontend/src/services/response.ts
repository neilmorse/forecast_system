import { HttpError } from '../api/http'
import type { Page } from '../api/types/page'
import {
  publicationFieldNames,
  sourceFieldNames,
  type PublicationFields,
  type SourceView,
} from '../api/types/publications'

export function invalidResponse(dto: string): never {
  throw new HttpError('INVALID_RESPONSE', `响应不符合 ${dto} 契约`, { kind: 'parse' })
}

export function responseRecord(value: unknown, dto: string): Record<string, unknown> {
  if (typeof value !== 'object' || value === null || Array.isArray(value)) invalidResponse(dto)
  return value as Record<string, unknown>
}

export function responseCount(value: unknown, dto: string): number {
  if (typeof value !== 'number' || !Number.isInteger(value) || value < 0) invalidResponse(dto)
  return value
}

// Implements: [AC-02] [AC-18] [AC-24]
export function mapPage<T>(value: unknown, mapItem: (item: unknown) => T): Page<T> {
  const page = responseRecord(value, 'Page')
  const pageNumber = responseCount(page.page, 'Page.page')
  const size = responseCount(page.size, 'Page.size')
  const total = responseCount(page.total, 'Page.total')
  if (pageNumber === 0 || size === 0 || !Array.isArray(page.items)) invalidResponse('Page')
  return { items: page.items.map(mapItem), page: pageNumber, size, total }
}

function projectFields<K extends string>(
  value: unknown, fields: readonly K[], dto: string,
): Partial<Record<K, string | null>> {
  const source = responseRecord(value, dto)
  const result: Partial<Record<K, string | null>> = {}
  for (const field of fields) {
    if (!Object.hasOwn(source, field)) continue
    const fieldValue = source[field]
    if (typeof fieldValue !== 'string' && fieldValue !== null) invalidResponse(`${dto}.${field}`)
    result[field] = fieldValue
  }
  return result
}

// Implements: [AC-02] [AC-24] [INV-01]
export function mapPublicationFields(value: unknown): PublicationFields {
  return projectFields(value, publicationFieldNames, 'PublicationFields')
}

// Implements: [AC-02] [AC-24] [INV-01]
export function mapSources(value: unknown): SourceView[] {
  if (!Array.isArray(value)) invalidResponse('SourceView[]')
  return value.map((source) => projectFields(source, sourceFieldNames, 'SourceView'))
}
