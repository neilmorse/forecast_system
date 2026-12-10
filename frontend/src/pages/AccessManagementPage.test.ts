import { mount, flushPromises } from '@vue/test-utils'
import { afterAll, beforeAll, expect, it, vi } from 'vitest'
import { ref } from 'vue'
import AccessManagementPage from './AccessManagementPage.vue'

const state = vi.hoisted(() => ({ roles: ['SYSTEM_ADMIN'], requests: [] as string[] }))
vi.mock('vue-router', () => ({ useRoute: () => ({ params:{scopeId:'101'}, query:{} }) }))
vi.mock('../stores/session', () => ({ useSessionStore: () => ({ accessToken:'test',session:{roles:state.roles,scopes:[{id:'101',label:'校内'}]} }) }))
vi.mock('../services/usePagedHistory', () => ({ usePagedHistory: () => ({ rows:ref([]),loading:ref(false),error:ref(''),refresh:vi.fn() }) }))
vi.mock('../api/http', async (original) => ({ ...await original<typeof import('../api/http')>(), request: async (path:string) => { state.requests.push(path); return [] } }))
const mountPage = () => mount(AccessManagementPage, { global:{stubs:{Teleport:true,AuditPageControls:true}} })
beforeAll(() => Object.defineProperty(HTMLDialogElement.prototype, 'showModal', { configurable: true, value: vi.fn() }))
afterAll(() => Reflect.deleteProperty(HTMLDialogElement.prototype, 'showModal'))

it('AC-35 管理员按操作授权查看账号、技能标签、数据源和模型配置', async () => {
  state.roles=['SYSTEM_ADMIN']; const page=mountPage(); await flushPromises()
  expect(page.get('nav[aria-label="管理模块"]').findAll('button').map(b=>b.text())).toEqual(['账号与角色','技能标签体系','数据源配置','AI 大模型配置'])
  expect(page.text()).toContain('账号列表')
  expect(page.text()).toContain('权限矩阵')
  expect(state.requests.some(p=>p.includes('skill-candidates'))).toBe(false)
  page.unmount()
})
it('AC-10 审计员只读查阅审计记录', async () => {
  state.roles=['AUDITOR'];state.requests=[];const page=mountPage();await flushPromises()
  expect(page.text()).toContain('登录审计')
  expect(page.find('nav[aria-label="管理模块"]').exists()).toBe(false)
  expect(page.findAll('button').some(button=>button.text()==='新增账号')).toBe(false)
  expect(state.requests).toEqual([])
  page.unmount()
})

it('AC-42 管理员可直接从账号列表打开新增账号表单', async () => {
  state.roles=['SYSTEM_ADMIN']
  const page=mountPage()
  await flushPromises()
  const list=page.get('section[aria-labelledby="mg-account-list-title"]')
  const add=list.findAll('header button').find(button=>button.text()==='新增账号')
  expect(add).toBeDefined()
  await add!.trigger('click')
  expect(page.get('dialog h2').text()).toBe('新增账号')
  expect(page.get('dialog input[autocomplete="new-password"]').attributes('type')).toBe('password')
  expect(page.get('dialog form').text()).toContain('全局角色')
  page.unmount()
})
