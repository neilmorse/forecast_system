import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { createPinia, disposePinia } from 'pinia'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createMemoryHistory } from 'vue-router'
import batch from '../../../tests/fixtures/contracts/batch.json'
import examples from '../../../tests/fixtures/contracts/confirmations.json'
import results from '../../../tests/fixtures/contracts/review-result.json'
import session from '../../../tests/fixtures/contracts/session.json'
import { mockFetch } from '../../tests/mocks/http'
import App from '../App.vue'
import { createAppRouter } from '../router'
import { useSessionStore } from '../stores/session'

let view: VueWrapper
let pinia: ReturnType<typeof createPinia>
let fetch: ReturnType<typeof mockFetch>
const row = examples.rebuiltRow
const page = { page: 1, size: 20, total: 1, items: [row] }
const receipt = { ...batch.ready, status: 'REVIEW_REQUIRED', counts: { ...batch.ready.counts, update: 1 } }
beforeEach(async () => {
  vi.useFakeTimers({ toFake: ['Date', 'setTimeout', 'clearTimeout'] })
  vi.setSystemTime(Date.parse(session.loginResponse.expiresAt) - 60000)
  pinia = createPinia()
  const router = createAppRouter(pinia, createMemoryHistory())
  fetch = mockFetch()
  fetch.mockResolvedValueOnce(Response.json(session.loginResponse))
  await useSessionStore(pinia).login(session.loginRequest)
  fetch.mockResolvedValueOnce(Response.json(receipt))
  fetch.mockResolvedValueOnce(Response.json(page))
  await router.push('/scopes/101/imports/42')
  view = mount(App, { global: { plugins: [pinia, router] } })
  await flushPromises()
})
afterEach(() => { view.unmount(); disposePinia(pinia); vi.useRealTimers(); vi.unstubAllGlobals() })

// Implements: [AC-21] [AC-22] [AC-30]
it('AC-21/30 同批重建后显示获准出处及旧/拟值，沿用依据可撤回，补齐后按回执重查', async () => {
  expect(view.text()).toContain('合成人数勘误')
  expect(view.text()).toContain('9007199254740993')
  expect(view.text()).toContain('10101')
  expect(view.text()).toContain('2026-11-26T02:00:00Z')
  const education = view.get('textarea[aria-label="第 2 行学历核验依据"]')
  expect((education.element as HTMLTextAreaElement).value).toBe('核对学历要求')
  await education.setValue('')
  await view.get('textarea[aria-label="第 2 行招聘人数核验依据"]').setValue('人数复核')
  fetch.mockResolvedValueOnce(Response.json({ ...receipt, revision: '2' }))
  fetch.mockResolvedValueOnce(Response.json({ ...page, items: [{ ...row, changes: row.changes.map(c => ({
    ...c, confirmation: c.field === 'headcount' ? { ...examples.headcountChange.confirmation, basis: '人数复核' } : null,
  })) }] }))
  const save = view.findAll('button').find(b => b.text() === '保存本页核验')!
  await save.trigger('click')
  await flushPromises()
  const put = fetch.mock.calls.find(([, options]) => options?.method === 'PUT')
  expect(JSON.parse(String(put?.[1]?.body))).toEqual({ revision: '1', confirmations: [{ rowNumber: 2, field: 'headcount', basis: '人数复核' }] })
  expect(view.text()).toContain('待核验')
  expect((view.get('textarea[aria-label="第 2 行学历核验依据"]').element as HTMLTextAreaElement).value).toBe('')
})

// Implements: [AC-20] [AC-22] [AC-26]
it('AC-22 未核验整批提交后查询退回结果，显示待核验的行及字段', async () => {
  const submit = view.findAll('button').find(b => b.text() === '提交整批')
  expect(submit).toBeDefined()
  fetch.mockResolvedValueOnce(Response.json(results.unconfirmed, { status: 422 }))
  fetch.mockResolvedValueOnce(Response.json({ ...receipt, status: 'REJECTED', counts: { ...receipt.counts, update: 0, insert: 0 } }))
  fetch.mockResolvedValueOnce(Response.json({ ...page, total: 1, items: results.unconfirmed.issues.map(issue => ({
    ...row, rowNumber: issue.rowNumber, issues: [issue], changes: [], warnings: [],
  })) }))
  await submit!.trigger('click')
  await flushPromises()
  expect(view.text()).toContain('整批退回')
  expect(view.text()).toContain('第 3 行')
  expect(view.text()).toContain(results.unconfirmed.issues[0].message)
  expect(view.text()).toContain('字段 招聘人数')
  expect(view.find('textarea').exists()).toBe(false)
})
