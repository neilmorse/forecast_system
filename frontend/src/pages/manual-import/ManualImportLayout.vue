<script setup lang="ts">
import { provide, shallowRef, watch } from 'vue'
import { RouterLink, RouterView, useRoute } from 'vue-router'
import type { HttpError } from '../../api/http'
import { uploadRejectionKey } from './workspace'

const route = useRoute()
const uploadRejection = shallowRef<HttpError>()
provide(uploadRejectionKey, uploadRejection)
watch(() => route.params.scopeId, () => { uploadRejection.value = undefined })
</script>

<template>
  <div class="manual-import">
    <nav class="workspace-nav" aria-label="人工导入">
      <RouterLink :to="{ name: 'manual-import-batches', params: { scopeId: route.params.scopeId } }">
        导入与批次
      </RouterLink>
      <RouterLink :to="{ name: 'manual-import-publications', params: { scopeId: route.params.scopeId } }">
        招聘发布
      </RouterLink>
    </nav>
    <RouterView :key="route.path" />
  </div>
</template>

<style scoped>
.manual-import { max-width: 76rem; margin: 1.5rem auto 3rem; }
.workspace-nav {
  display: flex;
  flex-wrap: wrap;
  gap: .5rem 1.25rem;
  padding-bottom: .75rem;
  border-bottom: 1px solid #dbe3ea;
}
.workspace-nav .router-link-exact-active { font-weight: 700; }
.manual-import :deep(a) { color: #155562; }
.manual-import :deep(h1) { font-size: clamp(1.5rem, 3vw, 2.25rem); line-height: 1.2; margin: .75rem 0; }
.manual-import :deep(h2) { font-size: 1.15rem; margin: 0 0 .75rem; }
.manual-import :deep(h3) { font-size: 1rem; margin: .75rem 0 .35rem; }
.manual-import :deep(.workspace-page) { display: grid; gap: 1rem; min-width: 0; }
.manual-import :deep(.workspace-panel) {
  min-width: 0;
  padding: clamp(.85rem, 3vw, 1.5rem);
  background: #fff;
  border: 1px solid #dbe3ea;
  border-radius: .75rem;
}
.manual-import :deep(.workspace-actions) { display: flex; flex-wrap: wrap; align-items: center; gap: .65rem 1rem; }
.manual-import :deep(button) {
  min-height: 2.5rem;
  max-width: 100%;
  padding: .35rem .75rem;
  border: 1px solid #738a96;
  border-radius: .35rem;
  background: #fff;
  color: inherit;
  font: inherit;
  cursor: pointer;
}
.manual-import :deep(button.primary) { background: #155562; border-color: #155562; color: #fff; }
.manual-import :deep(button:disabled) { opacity: .6; cursor: default; }
.manual-import :deep(:is(a, button, input, summary, [tabindex]):focus-visible) {
  outline: 2px solid #155562;
  outline-offset: 2px;
}
.manual-import :deep(.workspace-alert) { padding: .5rem .75rem; background: #fff3f2; color: #802722; }
.manual-import :deep(.workspace-alert p) { margin: .25rem 0; overflow-wrap: anywhere; }
.manual-import :deep(.workspace-fields) {
  display: grid;
  grid-template-columns: max-content minmax(0, 1fr);
  gap: .25rem .75rem;
  margin: .5rem 0;
}
.manual-import :deep(.workspace-fields dd) { margin: 0; overflow-wrap: anywhere; }
.manual-import :deep(.workspace-records) { list-style: none; margin: 0; padding: 0; }
.manual-import :deep(.workspace-records > li) { padding: .75rem 0; border-bottom: 1px solid #dbe3ea; }
.manual-import :deep(.workspace-records > li:last-child) { border-bottom: 0; }
</style>
