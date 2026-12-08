<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { useSessionStore } from '../stores/session'
import { routes } from './talent/navigation'
import brandImage from './talent/assets/brand.webp'

defineProps<{ scope: { id: string; label: string } }>()
const route = useRoute()
const session = useSessionStore()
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
      </aside>
      <div class="workspace">
        <header class="topbar">
          <div class="inline">
            <button class="iconbtn mobile-menu" aria-label="打开导航" aria-controls="official-sidebar" :aria-expanded="menuOpen" @click="menuOpen = true"><i class="ico" data-i="menu" /></button>
            <div><div class="crumb">长三角产业数据库　›　<b>{{ routes[current][0] }}</b></div><div class="topstatus">{{ scope.label }}</div></div>
          </div>
          <div class="actions">
            <span>{{ session.session?.roles.map(role => roleNames[role] ?? role).join('、') }}</span>
            <RouterLink class="btn" :to="{ name: 'login' }">切换授权范围</RouterLink>
          </div>
        </header>
        <main class="content"><slot /></main>
      </div>
    </div>
  </div>
</template>

<style scoped src="./talent/talent.css"></style>
<style scoped src="./talent/assets/icons.css"></style>
<style scoped>
.unavailable { color: #adbfce; }
.unavailable:hover { background: transparent; }
.unavailable small { margin-left: auto; white-space: nowrap; font-size: 10px; }
</style>
