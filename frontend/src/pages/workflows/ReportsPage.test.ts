import { mount, RouterLinkStub } from '@vue/test-utils'
import { computed, ref } from 'vue'
import { expect, it, vi } from 'vitest'
import ReportsPage from './ReportsPage.vue'
import { routerKey } from 'vue-router'

const report = { id: '8', title: '校内年度分析', status: 'PUBLISHED', version: '3', body: '已核对课程与岗位依据。', publishedAt: '2026-11-10T01:00:00Z', authorId: '11', reviewerId: '12', publicationId: '51' }
vi.mock('./useWorkflow', async (original) => ({
  ...await original<typeof import('./useWorkflow')>(),
  useWorkflow: () => ({ rows: ref([report]), error: ref(''), loading: ref(false), busy: ref(false), refresh: ref(0),
    path: computed(() => '/scopes/101/reports'), session: { session: { roles: ['AUDITOR'] } }, route: { params: { scopeId: '101' }, query: {} } }),
}))
it('AC-37 获授权的校内用户可阅读、下载 PDF 并按权限导出成果', () => {
  const page = mount(ReportsPage, { global: { provide: { [routerKey as symbol]: {} }, stubs: { RouterLink: RouterLinkStub, Teleport: true, PublicationChart: true } } })
  for (const name of ['年度关键结论', '年度报告库', '近三年专业建设成效', '评审与发布', '年度建设成果台账']) {
    expect(page.findAll('h2').map(h => h.text())).toContain(name)
  }
  expect(page.get('.report-hero').text()).toContain(report.title)
  expect(page.get('.report-hero').text()).toContain('下载 PDF')
  expect(page.get('.ledger tbody').text()).toContain(report.title)
  expect(page.find('form').exists()).toBe(false)
})
