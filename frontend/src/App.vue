<script setup lang="ts">
import { computed, watch } from 'vue'
import { RouterLink, RouterView, useRoute, useRouter } from 'vue-router'
import { authorizedScope, loginLocation } from './router'
import { useSessionStore } from './stores/session'

const route = useRoute()
const router = useRouter()
const session = useSessionStore()
const currentScope = computed(() => authorizedScope(session.session, route.params.scopeId))

// Implements: [REQ-01] [AC-25]. Protect the current view when a session or scope changes in place.
watch([() => session.isAuthenticated, currentScope], async ([authenticated, scope]) => {
  if (!route.meta.requiresSession) return
  if (!authenticated) await router.replace(loginLocation(route.fullPath, 'expired'))
  else if (!scope) await router.replace(loginLocation(route.fullPath, 'scope-denied'))
})
</script>

<template>
  <RouterView v-if="route.name === 'talent-workspace'" />
  <div v-else>
    <header class="site-header">
      <RouterLink :to="{ name: 'login' }" class="brand">人才智库系统</RouterLink>
      <RouterLink v-if="route.name === 'login'" :to="{ name: 'talent-workspace' }">产业人才智库演示</RouterLink>
      <div v-if="currentScope" class="scope">
        <span>{{ currentScope.label }}</span>
        <RouterLink :to="{ name: 'login' }">切换授权范围</RouterLink>
      </div>
    </header>
    <main>
      <RouterView v-if="!route.meta.requiresSession || currentScope" />
    </main>
  </div>
</template>

<style>
* { box-sizing: border-box; }
body {
  margin: 0;
  background: #f5f7fa;
  color: #182b3b;
  font: 1rem/1.5 system-ui, sans-serif;
}

.site-header {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: .75rem 1.5rem;
  padding: 1rem clamp(1rem, 5vw, 3rem);
  border-bottom: 1px solid #dbe3ea;
  background: #fff;
}

.site-header a { color: #155562; }
.brand { font-weight: 700; text-decoration: none; }
.scope { display: flex; flex-wrap: wrap; gap: .25rem 1rem; }
main { padding: 0 clamp(1rem, 5vw, 3rem); }
</style>
