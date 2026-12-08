<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { useSessionStore } from '../stores/session'
import { routes } from '../workspace/navigation'
import brandImage from '../workspace/assets/brand.webp'

defineProps<{ scope: { id: string; label: string } }>()
const route = useRoute()
const session = useSessionStore()
const router = useRouter()
const menuOpen = ref(false)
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
watch(() => route.fullPath, () => { menuOpen.value = false })
</script>

<template>
  <div class="talent-theme" @keydown.esc="menuOpen = false">
    <div class="shell" :class="{ 'menu-open': menuOpen }">
      <button class="backdrop" aria-label="收起菜单" @click="menuOpen = false" />
      <aside id="official-sidebar" class="sidebar">
        <div class="side-brand">
          <div class="brand"><img :src="brandImage" alt=""><div><strong>产业人才智库</strong><small>DATA · TALENT · FORECAST</small></div></div>
          <button class="sidebar-close" aria-label="关闭导航" @click="menuOpen = false"><i class="ico" data-i="x" /></button>
        </div>
        <div class="school-card"><i class="ico" data-i="school" /><div>南京工业职业技术大学<small>计算机与软件学院 · 人工智能学院</small></div></div>
        <nav aria-label="主导航">
          <section v-for="group in groups" :key="group" class="navgroup">
            <h2>{{ group }}</h2>
            <template v-for="([label, icon, parent], id) in routes" :key="id">
              <template v-if="group === parent">
                <RouterLink v-if="destinations[id]" class="navlink" :to="{ name: destinations[id], params: { scopeId: scope.id } }"
                  :aria-current="id === current ? 'page' : undefined" @click="menuOpen = false">
                  <i class="ico" :data-i="icon" />{{ label }}
                </RouterLink>
                <span v-else class="navlink unavailable" aria-disabled="true"><i class="ico" :data-i="icon" />{{ label }}<small>暂未开放</small></span>
              </template>
            </template>
          </section>
        </nav>
        <div v-if="current==='dashboard'" class="service"><div class="spread"><span>当前授权范围</span><b>已登录</b></div><small>{{ scope.label }}</small></div>
      </aside>
      <div class="workspace">
        <header class="topbar">
          <div class="inline">
            <button class="iconbtn mobile-menu" aria-label="打开导航" aria-controls="official-sidebar" :aria-expanded="menuOpen" @click="menuOpen = true"><i class="ico" data-i="menu" /></button>
            <div><div class="crumb">长三角产业数据库　›　<b>{{ routes[current][0] }}</b></div><div class="topstatus"><i class="dot"></i>{{ scope.label }}</div></div>
          </div>
          <div class="actions">
            <RouterLink v-if="current==='dashboard' && session.canAnalyze" class="btn utility-search" :to="{name:'industry-analysis',params:{scopeId:scope.id}}"><i class="ico" data-i="search" />查询岗位</RouterLink>
            <span class="btn role">{{ session.session?.roles.map(role => roleNames[role] ?? role).join('、') }}</span>
            <RouterLink v-if="(session.session?.scopes.length ?? 0) > 1" class="btn" :to="{ name: 'login' }">切换授权范围</RouterLink>
            <span v-if="current==='dashboard'" class="avatar" aria-hidden="true">{{ roleNames[session.session?.roles[0] ?? '']?.slice(0,1) }}</span>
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
<style scoped>
.unavailable { color: #adbfce; }
.unavailable:hover { background: transparent; }
.unavailable small { margin-left: auto; white-space: nowrap; font-size: 10px; }
</style>
