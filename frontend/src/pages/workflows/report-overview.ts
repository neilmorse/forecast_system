import { computed, ref, shallowRef, watch, type Ref } from 'vue'
import { HttpError, request } from '../../api/http'
import { coursePoints, type Course, type Draft } from '../../services/course-catalog'
import { useSessionStore } from '../../stores/session'

export interface Report {
  id: string; publicationId: string; title: string; body: string; status: string; reason: string | null
  version: string; authorId: string; reviewerId: string | null; publishedAt: string | null
}
interface Suggestion { id: string; status: string }
interface TeachingResults { courses: Course[]; drafts: Draft[]; suggestions: Suggestion[] }

export function useReportOverview(scopeId: () => string, session: ReturnType<typeof useSessionStore>, published: Ref<Report[]>) {
  const teaching = computed(() => session.session?.roles.some(role => role === 'TEACHER' || role === 'PROGRAM_LEAD'))
  const source = shallowRef<TeachingResults>()
  const error = ref('')
  const retry = ref(0)
  watch([scopeId, () => session.accessToken, teaching, retry], async ([scope, token, allowed], _, cleanup) => {
    let active = true
    cleanup(() => { active = false })
    source.value = undefined
    error.value = ''
    if (!allowed || !token) return
    async function list<T>(resource: string) {
      const rows = await request<T[]>(`/scopes/${scope}/${resource}`, { accessToken: token })
      if (!Array.isArray(rows)) throw new Error('建设成果数据响应不完整')
      return rows
    }
    try {
      const [courses, drafts, suggestions] = await Promise.all([list<Course>('courses'), list<Draft>('course-drafts'), list<Suggestion>('suggestions')])
      if (active) source.value = { courses, drafts, suggestions }
    } catch (e) {
      if (active) {
        error.value = e instanceof Error ? e.message : '建设成果读取失败'
        if (e instanceof HttpError && e.status === 401) session.invalidateSession(token)
      }
    }
  }, { immediate: true })
  const year = new Date().getFullYear()
  const years = [year - 2, year - 1, year]
  const annual = computed(() => published.value.filter(r => Number(r.publishedAt?.slice(0, 4)) === year))
  const series = computed(() => {
    const reports = { name: '已发布报告', color: '#216d9f', values: years.map(y => published.value.filter(r => Number(r.publishedAt?.slice(0, 4)) === y).length) }
    if (!source.value) return [reports]
    const groups = years.map(y => source.value!.courses.filter(c => Number(c.effectiveAt?.slice(0, 4)) === y))
    return [reports, { name: '生效课程', color: '#469e91', values: groups.map(c => c.length) },
      { name: '知识技能点', color: '#b68d53', values: groups.map(c => c.reduce((n, course) => n + coursePoints(course).length, 0)) }]
  })
  const progress = computed(() => {
    if (!source.value) return
    const { suggestions, drafts } = source.value
    const accepted = suggestions.filter(s => s.status === 'ACCEPTED')
    const approved = drafts.filter(d => d.status === 'APPROVED')
    const completed = new Set(approved.map(d => d.suggestionId))
    return { advice: accepted.filter(s => completed.has(s.id)).length, accepted: accepted.length, completed: approved.length, drafts: drafts.length }
  })
  return { year, years, annual, series, progress, teaching, error, retry }
}
