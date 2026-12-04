<script setup lang="ts">
import { computed, nextTick, onMounted, useTemplateRef, watch } from 'vue'
import { HttpError } from '../../api/http'
import type { PublicationView } from '../../api/types/publications'
import { importFieldLabel } from '../../components/import-labels'
import { getPublication, listPublications } from '../../services/publications'
import WorkspacePagination from './WorkspacePagination.vue'
import { canRetry, pages, pageSize, requestMessage, useWorkspace, useWorkspacePagination, useWorkspaceQuery } from './workspace'

const { route, router, scopeId } = useWorkspace()
const { page, changePage } = useWorkspacePagination()
const title = useTemplateRef<HTMLHeadingElement>('title')
const detailTitle = useTemplateRef<HTMLHeadingElement>('detailTitle')
const records = useTemplateRef<HTMLUListElement>('records')
onMounted(() => title.value?.focus())

const selectedId = computed(() => {
  const id = route.query.publicationId
  return typeof id === 'string' && /^\d+$/.test(id) ? id : undefined
})
const { data: list, error: listError, pending: loadingList, reload: reloadList } = useWorkspaceQuery((token) =>
  listPublications(scopeId.value, { page: page.value, size: pageSize }, token))
const { data: detail, error: detailError, pending: loadingDetail, reload: reloadDetail } = useWorkspaceQuery((token) => {
  const id = selectedId.value
  if (id) return getPublication(scopeId.value, id, token)
})
watch(detailError, (error) => {
  if (!(error instanceof HttpError)) return
  if (error.status === 403) {
    list.value = undefined
    listError.value = error
  } else if (error.status === 404 && list.value) {
    list.value = { ...list.value, items: list.value.items.filter(({ id }) => id !== selectedId.value) }
  }
})

const cameFromBatch = computed(() => {
  const back = router.options.history.state.back
  if (typeof back !== 'string') return false
  const previous = router.resolve(back)
  return previous.name === 'manual-import-batch' && previous.params.scopeId === scopeId.value
})

function publicationLabel({ id, fields }: PublicationView) {
  return fields.jobTitle ?? fields.companyName ?? `招聘发布 ${id}`
}

// Implements: [AC-02] [AC-24]. Move focus after the authorized detail has rendered.
watch(detailTitle, (heading) => heading?.focus(), { flush: 'post' })

async function select(id: string) {
  if (selectedId.value === id) {
    await closeDetail()
  } else {
    await router.replace({ query: { ...route.query, publicationId: id } })
  }
}

async function closeDetail() {
  const id = selectedId.value
  await router.replace({ query: { ...route.query, publicationId: undefined } })
  await nextTick()
  const trigger = id ? records.value?.querySelector<HTMLButtonElement>(`button[data-publication-id="${id}"]`) : undefined
  const target = trigger ?? title.value
  target?.focus()
}

function closeSources(event: KeyboardEvent) {
  const disclosure = event.currentTarget as HTMLDetailsElement
  if (!disclosure.open) return
  event.stopPropagation()
  disclosure.open = false
  disclosure.querySelector('summary')?.focus()
}
</script>

<template>
  <div class="workspace-page">
    <header>
      <h1 ref="title" tabindex="-1">招聘发布与出处</h1>
      <button v-if="cameFromBatch" type="button" @click="router.back()">返回来路批次</button>
    </header>
    <section class="workspace-panel" aria-labelledby="manual-publications-list">
      <h2 id="manual-publications-list">获准招聘发布</h2>
      <p v-if="loadingList" role="status">正在加载招聘发布…</p>
      <div v-else-if="listError" class="workspace-alert">
        <p role="alert">{{ requestMessage(listError) }}</p>
        <button v-if="canRetry(listError)" type="button" @click="reloadList">重试加载招聘发布</button>
      </div>
      <template v-else-if="list">
        <ul v-if="list.items.length" ref="records" class="workspace-records">
          <li v-for="publication in list.items" :key="publication.id" class="publication-record">
            <div>
              <h3>{{ publicationLabel(publication) }}</h3>
              <p v-if="publication.fields.companyName && publication.fields.jobTitle">{{ publication.fields.companyName }}</p>
            </div>
            <button type="button" :data-publication-id="publication.id" :aria-expanded="selectedId === publication.id"
              :aria-label="`${selectedId === publication.id ? '收起详情' : '查看详情'}：${publicationLabel(publication)}`"
              @click="select(publication.id)">
              {{ selectedId === publication.id ? '收起详情' : '查看详情' }}
            </button>
          </li>
        </ul>
        <p v-else role="status">{{ list.total ? '当前页没有可查看的招聘发布。' : '暂无招聘发布。' }}</p>
        <WorkspacePagination :page="page" :total-pages="pages(list)" label="招聘发布分页" @change="changePage" />
      </template>
    </section>

    <p v-if="loadingDetail" role="status">正在加载招聘发布详情…</p>
    <div v-else-if="detailError && detailError !== listError" class="workspace-alert">
      <p role="alert">{{ requestMessage(detailError) }}</p>
      <button v-if="canRetry(detailError)" type="button" @click="reloadDetail">重试加载详情</button>
    </div>
    <section v-else-if="detail && !listError" class="workspace-panel" aria-labelledby="manual-publication-detail"
      @keydown.esc="closeDetail">
      <div class="workspace-actions detail-header">
        <h2 id="manual-publication-detail" ref="detailTitle" tabindex="-1">招聘发布详情 · {{ detail.id }}</h2>
        <button type="button" @click="closeDetail">收起详情</button>
      </div>
      <dl class="workspace-fields">
        <template v-for="(value, field) in detail.fields" :key="field">
          <dt>{{ importFieldLabel(field) }}</dt><dd>{{ value ?? '未知' }}</dd>
        </template>
      </dl>
      <details v-if="detail.sources.length" @keydown.esc="closeSources">
        <summary>出处与来源</summary>
        <dl v-for="(source, index) in detail.sources" :key="index" class="workspace-fields">
          <template v-for="(value, field) in source" :key="field">
            <dt>{{ importFieldLabel(field) }}</dt>
            <dd><time v-if="field === 'obtainedAt' && value" :datetime="value">{{ value }}</time><span v-else>{{ value }}</span></dd>
          </template>
        </dl>
      </details>
    </section>
  </div>
</template>

<style scoped>
.publication-record { display: flex; align-items: start; justify-content: space-between; flex-wrap: wrap; gap: .35rem .75rem; }
.publication-record h3, .publication-record p, .detail-header h2 { margin: 0; overflow-wrap: anywhere; }
.detail-header { justify-content: space-between; margin-bottom: .75rem; }
summary { width: fit-content; cursor: pointer; }
</style>
