import { mount } from '@vue/test-utils'
import { beforeAll, afterAll, expect, it, vi } from 'vitest'
import CourseCreateDialog from './CourseCreateDialog.vue'

beforeAll(() => Object.defineProperty(HTMLDialogElement.prototype, 'showModal', { configurable: true, value: vi.fn() }))
afterAll(() => Reflect.deleteProperty(HTMLDialogElement.prototype, 'showModal'))

it('[AC-41] 创建空白课程体系时提交专业、学年及版本', async () => {
  const dialog = mount(CourseCreateDialog, { props: { mode: 'system', context: '', busy: false, error: '' } })
  await dialog.get('[name=major]').setValue('智能制造')
  await dialog.get('[name=academicYear]').setValue('2027-2028')
  await dialog.get('[name=version]').setValue('V4.0')
  await dialog.get('form').trigger('submit')
  expect(dialog.emitted('save')?.[0]?.[0]).toMatchObject({ major: '智能制造', academicYear: '2027-2028', version: 'V4.0' })
})
it('[AC-41] 教师直接新增课程草稿保留目录、学期及大纲', async () => {
  const dialog = mount(CourseCreateDialog, { props: { mode: 'course', context: '智能制造', busy: false, error: '' } })
  await dialog.get('[name=name]').setValue('控制工程')
  await dialog.get('[name=code]').setValue('CE-101')
  await dialog.get('[name=outline]').setValue('单元一 建模与实验')
  await dialog.get('form').trigger('submit')
  expect(dialog.emitted('save')?.[0]?.[0]).toMatchObject({ name: '控制工程', code: 'CE-101', category: '专业核心课', semester: 1, outline: '单元一 建模与实验' })
})
