import { request } from '../api/http'
import type { PublicationView } from '../api/types/publications'
import { invalidResponse, mapPublicationFields, mapSources, responseCount, responseRecord } from './response'

export interface IndustryAnalysis {
  filterOptions?: Record<'months'|'regions'|'cities'|'industries'|'jobFamilies', string[]>
  collaborationReviewed?: number
  collaborationRequired?: number
  companyCount?: number
  workCities?: Record<string, number>
  industries?: Record<string, number>
  skillMentions?: Record<string, number>
  monthlySkills?: Record<string, Record<string, number>>
  regions?: Record<string, number>
  familyDays?: Record<string, Record<string, number>>
  publicationCount: number
  knownHeadcount: string
  missingHeadcountCount: number
  trend: Record<string, number>
  skills: Record<string, number>
  items: (PublicationView & { jobFamily: string; mentions?:string[]; skills: string[]; possibleDuplicate?: boolean })[]
}

function counts(value: unknown) {
  return Object.fromEntries(Object.entries(responseRecord(value, '指标')).map(([key, count]) => [key, responseCount(count, '发布条数')]))
}

function choices(value: unknown): string[] {
  if (!Array.isArray(value) || !value.every(item => typeof item === 'string')) invalidResponse('筛选选项')
  return value
}

export async function queryIndustry(scopeId: string, teaching: boolean, params: URLSearchParams, token: string): Promise<IndustryAnalysis> {
  const path = teaching ? 'teaching-analysis' : 'industry-analysis'
  const data = responseRecord(await request(`/scopes/${encodeURIComponent(scopeId)}/${path}?${params}`, { accessToken: token }), '岗位分析')
  if (typeof data.knownHeadcount !== 'string' || !/^\d+$/.test(data.knownHeadcount) || !Array.isArray(data.items)) invalidResponse('岗位分析')
  const options = data.filterOptions === undefined ? undefined : responseRecord(data.filterOptions, '筛选选项')
  return {
    filterOptions: options && {months:choices(options.months), regions:choices(options.regions),
      cities:choices(options.cities), industries:choices(options.industries), jobFamilies:choices(options.jobFamilies)},
    collaborationReviewed: data.collaborationReviewed === undefined ? undefined : responseCount(data.collaborationReviewed,'已核实发布数'),
    collaborationRequired: data.collaborationRequired === undefined ? undefined : responseCount(data.collaborationRequired,'有协作要求发布数'),
    companyCount: data.companyCount === undefined ? undefined : responseCount(data.companyCount,'企业数'),
    workCities: data.workCities===undefined?undefined:counts(data.workCities),
    industries: data.industries===undefined?undefined:counts(data.industries),
    skillMentions: data.skillMentions===undefined?undefined:counts(data.skillMentions),
    monthlySkills: data.monthlySkills===undefined?undefined:Object.fromEntries(Object.entries(responseRecord(data.monthlySkills,'逐月技能')).map(([m,r])=>[m,counts(r)])),
    regions: data.regions === undefined ? undefined : counts(data.regions),
    familyDays: data.familyDays === undefined ? undefined : Object.fromEntries(Object.entries(responseRecord(data.familyDays,'岗位族趋势')).map(([family, days]) => [family,counts(days)])),
    knownHeadcount: data.knownHeadcount, publicationCount: responseCount(data.publicationCount, '发布条数'),
    missingHeadcountCount: responseCount(data.missingHeadcountCount, '缺失条数'), skills: counts(data.skills), trend: counts(data.trend),
    items: data.items.map(value => {
      const item = responseRecord(value, '岗位明细')
      if (typeof item.id !== 'string' || typeof item.jobFamily !== 'string' || !Array.isArray(item.skills)
        || !item.skills.every(skill => typeof skill === 'string')) invalidResponse('岗位明细')
      if(item.mentions!==undefined && (!Array.isArray(item.mentions) || !item.mentions.every(t=>typeof t==='string'))) invalidResponse('岗位原文提及')
      return { id: item.id, mentions:item.mentions as string[]|undefined, possibleDuplicate: item.possibleDuplicate === true, jobFamily: item.jobFamily, skills: item.skills, fields: mapPublicationFields(item.fields), sources: mapSources(item.sources) }
    }),
  }
}
