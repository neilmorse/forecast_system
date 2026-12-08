import { request } from '../api/http'
import type { PublicationView } from '../api/types/publications'
import { invalidResponse, mapPublicationFields, mapSources, responseCount, responseRecord } from './response'

export interface IndustryAnalysis {
  companyCount?: number
  regions?: Record<string, number>
  familyDays?: Record<string, Record<string, number>>
  publicationCount: number
  knownHeadcount: string
  missingHeadcountCount: number
  trend: Record<string, number>
  skills: Record<string, number>
  items: (PublicationView & { jobFamily: string; skills: string[] })[]
}

function counts(value: unknown) {
  return Object.fromEntries(Object.entries(responseRecord(value, '指标')).map(([key, count]) => [key, responseCount(count, '发布条数')]))
}

export async function queryIndustry(scopeId: string, teaching: boolean, params: URLSearchParams, token: string): Promise<IndustryAnalysis> {
  const path = teaching ? 'teaching-analysis' : 'industry-analysis'
  const data = responseRecord(await request(`/scopes/${encodeURIComponent(scopeId)}/${path}?${params}`, { accessToken: token }), '岗位分析')
  if (typeof data.knownHeadcount !== 'string' || !/^\d+$/.test(data.knownHeadcount) || !Array.isArray(data.items)) invalidResponse('岗位分析')
  return {
    companyCount: data.companyCount === undefined ? undefined : responseCount(data.companyCount,'企业数'),
    regions: data.regions === undefined ? undefined : counts(data.regions),
    familyDays: data.familyDays === undefined ? undefined : Object.fromEntries(Object.entries(responseRecord(data.familyDays,'岗位族趋势')).map(([family, days]) => [family,counts(days)])),
    knownHeadcount: data.knownHeadcount, publicationCount: responseCount(data.publicationCount, '发布条数'),
    missingHeadcountCount: responseCount(data.missingHeadcountCount, '缺失条数'), skills: counts(data.skills), trend: counts(data.trend),
    items: data.items.map(value => {
      const item = responseRecord(value, '岗位明细')
      if (typeof item.id !== 'string' || typeof item.jobFamily !== 'string' || !Array.isArray(item.skills)
        || !item.skills.every(skill => typeof skill === 'string')) invalidResponse('岗位明细')
      return { id: item.id, jobFamily: item.jobFamily, skills: item.skills, fields: mapPublicationFields(item.fields), sources: mapSources(item.sources) }
    }),
  }
}
