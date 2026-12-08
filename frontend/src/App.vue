<script setup lang="ts">
import OfficialWorkspace from './pages/OfficialWorkspace.vue'
import { computed, watch } from 'vue'
import { RouterView, useRoute, useRouter } from 'vue-router'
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
  <main v-if="route.name === 'login'" class="login-entry"><RouterView /></main>
  <OfficialWorkspace v-else-if="route.meta.requiresSession && currentScope" :scope="currentScope">
    <RouterView />
  </OfficialWorkspace>

</template>

<style>
* { box-sizing: border-box; }
body {
  margin: 0;
  background: #f5f7fa;
  color: #182b3b;
  font: 1rem/1.5 system-ui, sans-serif;
}

main { padding: 0 clamp(1rem, 5vw, 3rem); }
</style>
