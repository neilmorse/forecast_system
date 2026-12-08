// Implements: [REQ-02] [AC-02] [AC-24] [INV-01]
export const publicationFieldNames = [
  'companyName', 'jobTitle', 'publishedOn', 'headcount', 'region', 'workCity', 'industryCategory', 'education',
  'experience', 'salary', 'descriptionExcerpt', 'skillRequirements', 'toolRequirements',
  'engineeringCapabilities',
] as const

export const sourceFieldNames = [
  'sourceChannel', 'obtainedAt', 'sourcePublicationNumber', 'originalUrl', 'provenance',
] as const

export type PublicationField = typeof publicationFieldNames[number]
export type PublicationFields = Partial<Record<PublicationField, string | null>>
export type SourceView = Partial<Record<typeof sourceFieldNames[number], string | null>>

export interface PublicationView {
  id: string
  fields: PublicationFields
  sources: SourceView[]
}
