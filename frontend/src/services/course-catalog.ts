export interface CourseSystem {
  id: string; major: string; academicYear: string; version: string; notes: string; syncedAt: string | null; tagRevision: string
}
export interface Point { code: string; name: string; module: string; goal: string; tagIds?: string[] }
export interface IndustryTag { id: string; name: string }
export interface Unit { name: string; hours: number }
export interface Syllabus { outline: string; points: Point[]; units: Unit[] }
export interface Course {
  id: string; name: string; version: string; body: string; skills: string | null
  systemId: string | null; code: string | null; category: string | null; semester: number | null
  credits: number | null; hours: number | null; owner: string | null; syllabus: string | null
  approvedBy?: string; effectiveAt?: string
}
export interface Draft extends Course {
  courseId: string; baseVersion: string; suggestionId: string | null; publicationId: string | null
  status: string; teacherId: string | null; reason: string | null
}
export function readSyllabus(course?: Course): Syllabus {
  return course?.syllabus ? JSON.parse(course.syllabus) : { outline: '', units: [], points: [] }
}
export function coursePoints(course: Course): Point[] {
  const points = readSyllabus(course).points
  return points.length ? points : (course.skills ?? '').split(/[、，,；;\n]/).map(name => name.trim()).filter(Boolean)
    .map((name, i) => ({ code: (course.code || course.id) + '-K' + (i + 1), name, module: '', goal: '' }))
}
export function changedPointCodes(draft: Draft, published?: Course): Set<string> {
  const previous = new Map((published ? coursePoints(published) : []).map(point => [point.code, point]))
  const changed = new Set<string>()
  for (const point of coursePoints(draft)) {
    const old = previous.get(point.code)
    if (!old || old.name !== point.name || old.module !== point.module || old.goal !== point.goal
      || JSON.stringify(old.tagIds) !== JSON.stringify(point.tagIds)) changed.add(point.code)
    previous.delete(point.code)
  }
  for (const removed of previous.keys()) changed.add(removed)
  return changed
}
export async function industryTags(names: string[]): Promise<IndustryTag[]> {
  return Promise.all(names.map(async name => {
    const hash = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(name))
    const id = Array.from(new Uint8Array(hash), n => n.toString(16).padStart(2,'0')).join('')
    return { id, name }
  }))
}
export function relatedTags(point: Point, tags: IndustryTag[]) {
  const text = [point.name, point.module, point.goal].join(' ').toLowerCase()
  return tags.filter(tag => point.tagIds ? point.tagIds.includes(tag.id) : text.includes(tag.name.toLowerCase()))
}
export function outlineText(course: Course, context: string, status: string, tags: IndustryTag[] = []) {
  const syllabus = readSyllabus(course)
  return [
    course.name + ' · 课程大纲', context, status + ' · 版本 ' + course.version,
    '课程编码　' + (course.code || course.id), '课程目录　' + (course.category || '历史课程'),
    '开课学期　' + (course.semester ?? '未填写'), '学分 / 学时　' + (course.credits ?? '—') + ' / ' + (course.hours ?? '—'),
    '课程负责人　' + (course.owner || '未填写'), '', '课程定位与能力目标', course.body || '尚未填写',
    '', '课程大纲', syllabus.outline || '尚未单列大纲', '', '知识技能点',
    ...coursePoints(course).map(p => [p.code, p.name, p.module, p.goal, relatedTags(p,tags).map(t=>t.name).join('、')].filter(Boolean).join('　')),
    '', '课程单元与课时结构', ...syllabus.units.map(u => u.name + '　' + u.hours + ' 学时'),
  ].join('\n')
}
