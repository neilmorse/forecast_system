<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { useSessionStore } from '../stores/session'
import { routes } from '../workspace/navigation'
import brandImage from '../workspace/assets/brand.webp'

defineProps<{ scope: { id: string; label: string } }>()
const route = useRoute()
const session = useSessionStore()
const router = useRouter()
const shell = ref<HTMLElement>()
const navToggle = ref<HTMLButtonElement>()
const closeButton = ref<HTMLButtonElement>()
const compact = ref(false)
const navExpanded = ref(true)
let observer: ResizeObserver | undefined

function fitNavigation(width: number) {
  const useDrawer = width <= 950
  if (useDrawer !== compact.value) {
    compact.value = useDrawer
    navExpanded.value = !useDrawer
  }
}
function measureNavigation() {
  if (shell.value?.clientWidth) fitNavigation(shell.value.clientWidth)
}
onMounted(() => {
  measureNavigation()
  if (!window.ResizeObserver || !shell.value) {
    window.addEventListener('resize', measureNavigation)
    return
  }
  observer = new ResizeObserver(([entry]) => fitNavigation(entry.contentRect.width))
  observer.observe(shell.value)
})
onUnmounted(() => {
  observer?.disconnect()
  window.removeEventListener('resize', measureNavigation)
})

async function toggleNavigation() {
  navExpanded.value = !navExpanded.value
  await nextTick()
  if (compact.value && navExpanded.value) closeButton.value?.focus()
  else navToggle.value?.focus()
}
function closeDrawer() {
  if (compact.value && navExpanded.value) void toggleNavigation()
}
const groups = [...new Set(Object.values(routes).map(([, , group]) => group))]
const teaching = computed(()=>session.session?.roles.some(role=>['PROGRAM_LEAD','TEACHER'].includes(role)))
const destinations = computed<Record<string, string | undefined>>(() => ({
  advice: teaching.value ? 'advice' : undefined, courses: teaching.value ? 'courses' : undefined,
  reports: session.session?.roles.length ? 'reports' : undefined,
  admin: session.session?.roles.some(role => ['SYSTEM_ADMIN','AUDITOR'].includes(role)) ? 'management' : undefined,
  analysis: session.canAnalyze ? 'industry-analysis' : undefined,
  dashboard: 'dashboard', imports: session.canImport ? 'import-batches' : undefined,
}))
const current = computed(() => route.name === 'courses' ? 'courses' : route.name === 'reports' ? 'reports' : route.name === 'advice' ? 'advice' : route.name === 'management' ? 'admin' : route.name === 'dashboard' ? 'dashboard' : route.name === 'industry-analysis' ? 'analysis' : 'imports')
const roleNames: Record<string, string> = {
  DATA_ANALYST: '数据分析员', PROGRAM_LEAD: '专业负责人', SYSTEM_ADMIN: '系统管理员', AUDITOR: '审计员', TEACHER: '教师',
}
const roles = computed(() => (session.session?.roles ?? []).map(role => roleNames[role] ?? role))
async function signOut() {
  // Leave the protected route first so a voluntary logout opens a fresh login form.
  try {
    await router.replace({ name: 'login' })
  } finally {
    try {
      await session.logout()
    } catch (error) {
      if (!session.isAuthenticated && route.name === 'login') {
        await router.replace({ name: 'login', query: { reason: 'logout-unconfirmed' } })
      } else {
        throw error
      }
    }
  }
}
watch(() => route.fullPath, closeDrawer)
</script>

<template>
  <div ref="shell" class="talent-theme official-workspace" @keydown.esc="closeDrawer">
    <div class="shell" :class="{ 'compact-nav': compact }">
      <button v-if="compact && navExpanded" class="backdrop" tabindex="-1" aria-label="收起菜单" @click="closeDrawer" />
      <aside v-show="navExpanded" id="official-sidebar" class="sidebar">
        <div class="side-brand">
          <div class="brand"><img :src="brandImage" alt=""><div><strong>产业人才智库</strong><small>DATA · TALENT · FORECAST</small></div></div>
          <button v-if="compact" ref="closeButton" class="sidebar-close" aria-label="关闭导航" @click="closeDrawer"><i class="ico" data-i="x" /></button>
        </div>
        <div class="school-card"><i class="ico" data-i="school" /><div>南京工业职业技术大学<small>计算机与软件学院 · 人工智能学院</small></div></div>
        <nav aria-label="主导航">
          <section v-for="group in groups" :key="group" class="navgroup">
            <h2>{{ group }}</h2>
            <template v-for="([label, icon, parent], id) in routes" :key="id">
              <template v-if="group === parent">
                <RouterLink v-if="destinations[id]" class="navlink" :to="{ name: destinations[id], params: { scopeId: scope.id } }"
                  :aria-current="id === current ? 'page' : undefined" @click="closeDrawer">
                  <i class="ico" :data-i="icon" />{{ label }}
                </RouterLink>
                <span v-else class="navlink unavailable" aria-disabled="true"><i class="ico" :data-i="icon" />{{ label }}<small>暂未开放</small></span>
              </template>
            </template>
          </section>
        </nav>
        <div v-if="current==='courses'" id="course-shell-info" class="service"></div>
        <div v-else-if="current==='reports'" id="report-shell-info" class="service"></div>
        <div v-else-if="current==='admin'" class="service"><div class="spread"><span>系统管理</span><b>已登录</b></div><small>{{scope.label}}</small></div>
        <div v-else class="service"><div class="spread"><span>当前授权范围</span><b>已登录</b></div><small>{{ scope.label }}</small></div>
      </aside>
      <div class="workspace" :inert="compact && navExpanded">
        <header class="topbar">
          <div class="inline">
            <button v-if="compact" ref="navToggle" class="iconbtn" aria-label="打开导航" aria-controls="official-sidebar"
              :aria-expanded="navExpanded" @click="toggleNavigation"><i class="ico" data-i="menu" aria-hidden="true" /></button>
            <div><div class="crumb">长三角产业数据库　›　<b>{{ routes[current][0] }}</b></div><div class="topstatus"><i class="dot"></i>{{ scope.label }} <span v-if="current==='courses'" id="course-shell-version"></span><span v-if="current==='reports'" id="report-shell-version"></span></div></div>
          </div>
          <div class="actions">
            <RouterLink v-if="route.name==='import-batch' || route.name==='import-batches'" class="btn utility-search" :to="{name:'import-batches',params:{scopeId:scope.id},hash:'#recent-tasks'}"><i class="ico" data-i="history" />查看最近导入任务</RouterLink>
            <RouterLink v-if="current==='dashboard' && session.canAnalyze" class="btn utility-search" :to="{name:'industry-analysis',params:{scopeId:scope.id}}"><i class="ico" data-i="search" />查询岗位</RouterLink>
            <input v-if="current==='courses'" class="course-search" aria-label="搜索课程或技能点编码" placeholder="搜索课程 / 技能点编码" :value="route.query.q || ''" @input="router.replace({query:{...route.query,q:($event.target as HTMLInputElement).value || undefined}})">
            <input v-if="current==='admin' && session.session?.roles.includes('SYSTEM_ADMIN')" type="search" class="report-search" aria-label="搜索当前管理列表" placeholder="搜索账号 / 标签 / 数据源" :value="route.query.q || ''" @input="router.replace({query:{...route.query,q:($event.target as HTMLInputElement).value || undefined}})">
            <input v-if="current==='reports'" type="search" class="report-search" aria-label="搜索报告或成果名称" placeholder="搜索报告 / 成果名称" :value="route.query.q || ''" @input="router.replace({query:{...route.query,q:($event.target as HTMLInputElement).value || undefined}})">
            <details v-if="roles.length > 1" class="role-list" @keydown.esc.stop="($event.currentTarget as HTMLDetailsElement).open = false"
              @focusout="($event.currentTarget as HTMLDetailsElement).open = false">
              <summary class="btn role">{{ roles.length }} 个角色</summary>
              <ul aria-label="当前账号角色"><li v-for="role in roles" :key="role">{{ role }}</li></ul>
            </details>
            <span v-else class="btn role">{{ roles[0] }}</span>
            <RouterLink v-if="(session.session?.scopes.length ?? 0) > 1" class="btn" :to="{ name: 'login' }">切换授权范围</RouterLink>
            <span class="avatar" aria-hidden="true">{{ roleNames[session.session?.roles[0] ?? '']?.slice(0,1) }}</span>
            <button class="btn" type="button" @click="signOut"><i class="ico" data-i="log-out" aria-hidden="true" />退出登录</button>
          </div>
        </header>
        <main class="content"><slot /></main>
      </div>
    </div>
  </div>
</template>

<style scoped src="../workspace/workspace.css"></style>
<style scoped src="../workspace/assets/icons.css"></style>
<style src="../workspace/official-layout.css"></style>
