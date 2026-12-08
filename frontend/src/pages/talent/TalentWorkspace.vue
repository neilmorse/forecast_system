<script setup lang="ts">
import { nextTick, onBeforeUnmount, onMounted, shallowRef, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useSessionStore } from '../../stores/session'
import { closeDialog, mountWorkspace, render } from './workspace.js'
import './insights.js'
import './workflows.js'
import './office.js'
import styles from './talent.css?inline'
import icons from './assets/icons.css?inline'

const host = shallowRef<HTMLElement>()
const surface = shallowRef<ShadowRoot>()
const router = useRouter()
const route = useRoute()
const session = useSessionStore()
let dispose: (() => void) | undefined

function openOfficial() {
  const scopeId = session.selectedScopeId
  return router.push(session.isAuthenticated && scopeId
    ? { name: 'import-batches', params: { scopeId } }
    : { name: 'login' })
}

onMounted(async () => {
  const root = host.value!.attachShadow({ mode: 'open' })
  const sheet = new CSSStyleSheet()
  sheet.replaceSync(styles + icons)
  root.adoptedStyleSheets = [sheet]
  surface.value = root
  await nextTick()
  if (host.value) {
    dispose = mountWorkspace(root, hash => router.push(route.path + '#' + hash), openOfficial)
  }
})

watch(() => route.hash, () => {
  if (dispose && route.name === 'talent-workspace') {
    closeDialog()
    render(true)
  }
}, { flush: 'post' })
onBeforeUnmount(() => dispose?.())
</script>

<template>
  <div ref="host"></div>
  <Teleport v-if="surface" :to="surface">
    <a class="skip" href="#main" @click.prevent="surface.querySelector('main')?.focus()">跳至主要内容</a>
    <div id="talent-page"></div>
    <dialog id="dialog"><div id="dialog-content"></div></dialog>
    <div id="announcer" class="toast" role="status" aria-live="polite"></div>
  </Teleport>
</template>
