<script setup lang="ts">
import OfficialWorkspace from './pages/OfficialWorkspace.vue'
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
  <main v-else-if="route.name === 'login'" class="login-entry"><RouterView /></main>
  <OfficialWorkspace v-else-if="route.meta.requiresSession && currentScope" :scope="currentScope">
    <RouterView />
  </OfficialWorkspace>
  <div v-else-if="!route.meta.requiresSession">
    <header class="site-header">
      <RouterLink :to="{ name: 'login' }" class="brand">人才智库系统</RouterLink>
    </header>
    <main>
      <RouterView />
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

.login-entry {padding:0}
.site-header a { color: #155562; }
.brand { font-weight: 700; text-decoration: none; }
main { padding: 0 clamp(1rem, 5vw, 3rem); }
</style>
