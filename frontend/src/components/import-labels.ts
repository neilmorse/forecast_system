import type { ImportBatchView } from '../api/types/imports'
import type { PublicationField, SourceView } from '../api/types/publications'

// Implements: [AC-02] [AC-18] [AC-31]
export const importBatchStatusLabel: Record<ImportBatchView['status'], string> = {
  MAPPING_REQUIRED: '待确认映射',
  PENDING_VALIDATION: '待校验',
  REVIEW_REQUIRED: '待核验',
  READY: '可提交',
  REJECTED: '整批退回',
  COMMITTED: '导入成功',
}

const fieldLabels = {
  companyName: '企业名称',
  jobTitle: '岗位名称',
  publishedOn: '原始发布日期',
  headcount: '招聘人数',
  region: '地区',
  workCity: '工作城市',
  industryCategory: '行业分类',
  education: '学历',
  experience: '经验',
  salary: '薪资',
  descriptionExcerpt: '岗位证据片段',
  skillRequirements: '技能要求',
  toolRequirements: '工具要求',
  engineeringCapabilities: '工程能力',
  sourceChannel: '来源渠道',
  obtainedAt: '取得时间',
  sourcePublicationNumber: '发布编号',
  originalUrl: '原始链接',
  provenance: '出处',
} satisfies Record<PublicationField | keyof SourceView, string>

// Implements: [AC-02] [AC-18]
export function importFieldLabel(field: string): string {
  return Object.hasOwn(fieldLabels, field) ? fieldLabels[field as keyof typeof fieldLabels] : field
}
