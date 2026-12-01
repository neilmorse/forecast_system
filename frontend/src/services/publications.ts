import { request } from '../api/http'
import type { Page, PageRequest } from '../api/types/page'
import type { PublicationView } from '../api/types/publications'
import { invalidResponse, mapPage, mapPublicationFields, mapSources, responseRecord } from './response'

function publicationsPath(scopeId: string): `/${string}` {
  return `/scopes/${encodeURIComponent(scopeId)}/recruitment-publications`
}

// Implements: [REQ-02] [AC-02] [AC-24] [INV-01]
function mapPublication(value: unknown): PublicationView {
  const { id, fields, sources } = responseRecord(value, 'PublicationView')
  if (typeof id !== 'string') invalidResponse('PublicationView.id')
  return { id, fields: mapPublicationFields(fields), sources: mapSources(sources) }
}

// Implements: [REQ-02] [AC-02] [AC-24]
export async function listPublications(
  scopeId: string, { page, size }: PageRequest, accessToken: string,
): Promise<Page<PublicationView>> {
  const response = await request(`${publicationsPath(scopeId)}?page=${page}&size=${size}`, { accessToken })
  return mapPage(response, mapPublication)
}

// Implements: [REQ-02] [AC-02] [AC-24]
export async function getPublication(scopeId: string, publicationId: string, accessToken: string): Promise<PublicationView> {
  const response = await request(`${publicationsPath(scopeId)}/${encodeURIComponent(publicationId)}`, { accessToken })
  return mapPublication(response)
}
