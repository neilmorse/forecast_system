import type { Pinia } from 'pinia'
import { createRouter, createWebHistory, type RouteLocationRaw, type Router, type RouterHistory } from 'vue-router'
import type { SessionView } from '../api/types/session'
import { useImportsStore } from '../stores/imports'
import { useSessionStore } from '../stores/session'

export function authorizedScope(session: SessionView | undefined, scopeId: unknown) {
  return typeof scopeId === 'string' ? session?.scopes.find(({ id }) => id === scopeId) : undefined
}

export function loginLocation(redirect: string, reason?: 'expired' | 'scope-denied'): RouteLocationRaw {
  return { name: 'login', query: { redirect, reason } }
}

// Implements: [REQ-01] [AC-25]. A return address must resolve to a protected app route.
export function resolveReturnRoute(router: Router, value: unknown) {
  if (typeof value !== 'string' || !value.startsWith('/') || value.startsWith('//')) return
  const path = value.split(/[?#]/, 1)[0]
  if (/[\u0000-\u0020\u007f\\]|%2f|%5c/i.test(path)) return
  const target = router.resolve(value)
  if (target.meta.requiresSession) return target
}

// Implements: [REQ-01] [AC-25] [INV-01]
export function createAppRouter(pinia: Pinia, history: RouterHistory = createWebHistory()) {
  const scopePath = '/scopes/:scopeId(\\d+)'
  const router = createRouter({
    history,
    routes: [
      { path: '/', redirect: { name: 'login' } },
      { path: '/login', name: 'login', component: () => import('../pages/LoginPage.vue') },
      {
        path: '/prototype/talent', name: 'talent-workspace',
        component: () => import('../pages/talent/TalentWorkspace.vue'),
      },
      {
        path: `${scopePath}/dashboard`, name: 'dashboard',
        component: () => import('../pages/DashboardPage.vue'), meta: { requiresSession: true },
      },
      {
        path: `${scopePath}/advice`, name: 'advice', component: () => import('../pages/workflows/SuggestionsPage.vue'),
        meta: { requiresSession: true, requiresTeaching: true },
      },
      {
        path: `${scopePath}/courses`, name: 'courses', component: () => import('../pages/workflows/CoursesPage.vue'),
        meta: { requiresSession: true, requiresTeaching: true },
      },
      {
        path: `${scopePath}/reports`, name: 'reports', component: () => import('../pages/workflows/ReportsPage.vue'),
        meta: { requiresSession: true, requiresCampus: true },
      },
      {
        path: `${scopePath}/management`, name: 'management',
        component: () => import('../pages/AccessManagementPage.vue'), meta: { requiresSession: true, requiresManagement: true },
      },
      {
        path: `${scopePath}/analysis`, name: 'industry-analysis',
        component: () => import('../pages/IndustryAnalysisPage.vue'), meta: { requiresSession: true, requiresAnalysis: true },
      },
      {
        path: `${scopePath}/imports`, name: 'import-batches',
        component: () => import('../pages/ImportListPage.vue'), meta: { requiresSession: true, requiresAnalyst: true },
      },
      {
        path: `${scopePath}/imports/:batchId(\\d+)`, name: 'import-batch',
        component: () => import('../pages/ImportBatchPage.vue'), meta: { requiresSession: true, requiresAnalyst: true },
      },
      {
        path: `${scopePath}/recruitment-publications`, name: 'recruitment-publications',
        component: () => import('../pages/PublicationsPage.vue'), meta: { requiresSession: true, requiresAnalyst: true },
      },
      {
        path: `/prototype/manual-import${scopePath}`,
        component: () => import('../pages/manual-import/ManualImportLayout.vue'), meta: { requiresSession: true, requiresAnalyst: true },
        children: [
          { path: 'imports', name: 'manual-import-batches', component: () => import('../pages/manual-import/BatchesPage.vue') },
          { path: 'imports/:batchId(\\d+)', name: 'manual-import-batch', component: () => import('../pages/manual-import/BatchPage.vue') },
          { path: 'recruitment-publications', name: 'manual-import-publications', component: () => import('../pages/manual-import/PublicationsPage.vue') },
        ],
      },
      { path: '/:pathMatch(.*)*', redirect: { name: 'login' } },
    ],
  })

  router.beforeEach((to) => {
    if (!to.meta.requiresSession) return
    const session = useSessionStore(pinia)
    const { accessToken, expiresAt } = session
    if (accessToken === undefined || expiresAt === undefined) return loginLocation(to.fullPath)
    if (Date.parse(expiresAt) <= Date.now()) {
      session.invalidateSession(accessToken)
      return loginLocation(to.fullPath, 'expired')
    }

    const scope = authorizedScope(session.session, to.params.scopeId)
    if (scope === undefined) return loginLocation(to.fullPath, 'scope-denied')
    if ((to.meta.requiresTeaching && !session.session?.roles.some(role=>['TEACHER','PROGRAM_LEAD'].includes(role)))
        || (to.meta.requiresCampus && !session.session?.roles.length)
        || (to.meta.requiresManagement && !session.session?.roles.some(role => ['SYSTEM_ADMIN','AUDITOR'].includes(role)))
        || (to.meta.requiresAnalyst && !session.canImport) || (to.meta.requiresAnalysis && !session.canAnalyze)) {
      return { name: 'dashboard', params: { scopeId: scope.id } }
    }
    session.selectScope(scope.id)
  })

  // Implements: [AC-25] [AC-27]. Keep the file when opening its batch from the upload page.
  router.afterEach((to, from, failure) => {
    if (failure || (from.name !== 'import-batches' && from.name !== 'import-batch')) return
    if (to.name === from.name && to.params.scopeId === from.params.scopeId
      && to.params.batchId === from.params.batchId) return
    const imports = useImportsStore(pinia)
    if (to.name === 'import-batch' && to.params.scopeId === imports.scopeId
      && to.params.batchId === imports.batchId) return
    imports.leaveImport()
  })

  return router
}
