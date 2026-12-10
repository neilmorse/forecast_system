import { flushPromises, mount, RouterLinkStub } from '@vue/test-utils'
import { afterEach, expect, it, vi } from 'vitest'
import SuggestionsPage from './SuggestionsPage.vue'

vi.mock('vue-router', async original => ({
  ...await original<typeof import('vue-router')>(),
  useRoute: () => ({ params: { scopeId: '101' }, query: {} }),
}))
vi.mock('../../stores/session', () => ({
  useSessionStore: () => ({ accessToken: 'test', session: { roles: ['PROGRAM_LEAD'], scopes: [{id:'101',label:'测试范围'}] } }),
}))
afterEach(() => vi.unstubAllGlobals())

it('AC-36 无法引用的岗位在创建表单内反馈，保留建议统计与草稿，改用获准依据后可提交', async () => {
  const row = {id:'12',publicationId:'603',title:'原建议',body:'原建议内容',status:'PROPOSED',version:'1'}
  const added = {...row,id:'13',title:'新的建议'}
  const api = vi.fn()
    .mockResolvedValueOnce(Response.json([row]))
    .mockResolvedValueOnce(Response.json({code:'NOT_FOUND',message:'Not Found',issues:[],requestId:'test'}, {status:404}))
    .mockResolvedValueOnce(Response.json(added))
    .mockResolvedValueOnce(Response.json([added,row]))
  vi.stubGlobal('fetch', api)
  const page = mount(SuggestionsPage, {global:{stubs:{RouterLink:RouterLinkStub}}})
  await flushPromises()
  const form = page.get('#suggestion-form form')
  const [evidence,title] = form.findAll('input')
  await evidence.setValue('111')
  await title.setValue(added.title)
  await form.get('textarea').setValue('保留输入的说明')
  await form.trigger('submit')
  await flushPromises()
  expect(form.get('[role=alert]').text()).toContain('当前范围没有可引用的发布')
  expect(page.get('.kpi-value strong').text()).toBe('1')
  expect(form.get('textarea').element.value).toBe('保留输入的说明')
  expect(form.get('datalist option').attributes('value')).toBe('603')
  await evidence.setValue('603')
  await form.trigger('submit')
  await flushPromises()
  expect(JSON.parse(api.mock.calls[2][1].body).publicationId).toBe('603')
  expect(page.get('.kpi-value strong').text()).toBe('2')
  expect(form.find('[role=alert]').exists()).toBe(false)
  expect(form.get('textarea').element.value).toBe('')
  page.unmount()
})
