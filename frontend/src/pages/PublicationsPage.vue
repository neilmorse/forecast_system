<script setup lang="ts">
import { computed, nextTick, ref, shallowRef, useTemplateRef, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { HttpError } from '../api/http'
import type { Page } from '../api/types/page'
import type { PublicationView } from '../api/types/publications'
import { importFieldLabel } from '../components/import-labels'
import { getPublication, listPublications } from '../services/publications'
import { useSessionStore } from '../stores/session'

type RequestState<T> = { status: 'loading' } | { status: 'succeeded', data: T }
  | { status: 'failed', error: unknown }

const pageSize = 20
const route = useRoute()
const router = useRouter()
const session = useSessionStore()
const scopeId = computed(() => typeof route.params.scopeId === 'string' ? route.params.scopeId : undefined)
const page = computed(() => {
  const value = route.query.page
  const number = typeof value === 'string' && /^\d+$/.test(value) ? Number(value) : 1
  return Number.isSafeInteger(number) && number > 0 ? number : 1
})
const selectedId = computed(() => {
  const id = route.query.publicationId
  return typeof id === 'string' && /^\d+$/.test(id) ? id : undefined
})
const records = useTemplateRef<HTMLUListElement>('records')
const title = useTemplateRef<HTMLHeadingElement>('title')
const detailTitle = useTemplateRef<HTMLHeadingElement>('detailTitle')
watch(detailTitle, heading => heading?.focus(), { flush: 'post' })

async function select(id?: string) {
  const previous = selectedId.value
  await router.replace({ query: { ...route.query, publicationId: id }, hash: route.hash })
  if (!id && previous) {
    await nextTick()
    const trigger = records.value?.querySelector<HTMLButtonElement>(`button[data-publication-id="${previous}"]`)
    const target = trigger ?? title.value
    target?.focus()
  }
}
const listRetry = ref(0)
const detailRetry = ref(0)
const list = shallowRef<RequestState<Page<PublicationView>>>()
const detail = shallowRef<RequestState<PublicationView>>()
const pageCount = computed(() => list.value?.status === 'succeeded'
  ? Math.max(1, Math.ceil(list.value.data.total / list.value.data.size))
  : 1)
const failure = computed(() => {
  const failed = list.value?.status === 'failed' ? list.value : detail.value?.status === 'failed' ? detail.value : undefined
  if (failed === undefined) return
  const { error } = failed
  const status = error instanceof HttpError ? error.status : undefined
  return {
    message: status === 403 ? '权限不足，无法查看招聘发布。'
      : status === 404 ? '招聘发布不存在或不可查看。'
        : error instanceof Error ? error.message : '请稍后重试。',
    requestId: error instanceof HttpError ? error.requestId : undefined,
    retry: status !== 403 && status !== 404,
  }
})

// Implements: [AC-02] [AC-25]. A page, scope or session change clears the previous results.
watch([scopeId, page, () => session.accessToken, listRetry], async ([scope, currentPage, token], _, onCleanup) => {
  list.value = undefined
  if (scope === undefined || token === undefined) return
  let current = true
  onCleanup(() => { current = false })
  list.value = { status: 'loading' }
  try {
    const data = await listPublications(scope, { page: currentPage, size: pageSize }, token)
    if (current) list.value = { status: 'succeeded', data }
  } catch (error) {
    if (!current) return
    if (error instanceof HttpError && error.status === 401) session.invalidateSession(token)
    list.value = { status: 'failed', error }
  }
}, { immediate: true })

// Implements: [AC-02] [AC-24] [AC-25] [INV-01]. Only the current authorized detail can supply evidence.
const visibleDetailId = computed(() => list.value?.status === 'succeeded' ? selectedId.value : undefined)
watch([visibleDetailId, scopeId, () => session.accessToken, detailRetry], async ([id, scope, token], _, onCleanup) => {
  detail.value = undefined
  if (id === undefined || scope === undefined || token === undefined) return
  let current = true
  onCleanup(() => { current = false })
  detail.value = { status: 'loading' }
  try {
    const data = await getPublication(scope, id, token)
    if (current) detail.value = { status: 'succeeded', data }
  } catch (error) {
    if (!current) return
    if (error instanceof HttpError && error.status === 401) session.invalidateSession(token)
    if (error instanceof HttpError && error.status === 403) {
      list.value = { status: 'failed', error }
      await select()
      return
    }
    if (error instanceof HttpError && error.status === 404 && list.value?.status === 'succeeded') {
      const data = list.value.data
      list.value = { status: 'succeeded', data: { ...data, items: data.items.filter((item) => item.id !== id) } }
    }
    detail.value = { status: 'failed', error }
  }
}, { immediate: true })

async function changePage(next: number) {
  await router.push({
    name: 'recruitment-publications', params: { scopeId: scopeId.value },
    query: { ...route.query, publicationId: undefined, page: next === 1 ? undefined : String(next) },
  })
}
</script>

<template>
  <section class="publications" aria-labelledby="publications-heading">
    <RouterLink :to="{ name: 'import-batches', params: { scopeId } }">返回批次列表</RouterLink>
    <h1 id="publications-heading" ref="title" tabindex="-1">招聘发布</h1>

    <div v-if="failure" class="notice">
      <div role="alert">
        <strong>{{ list?.status === 'failed' ? '加载招聘发布失败' : '加载招聘发布详情失败' }}</strong>
        <p>{{ failure.message }}</p>
        <p v-if="failure.requestId">请求标识 {{ failure.requestId }}</p>
      </div>
      <button v-if="failure.retry && list?.status === 'failed'" type="button" @click="listRetry++">
        重试加载招聘发布
      </button>
      <button v-else-if="failure.retry" type="button" @click="detailRetry++">重试加载详情</button>
    </div>

    <p v-if="list?.status === 'loading'" role="status">正在加载招聘发布…</p>
    <div v-else-if="list?.status === 'succeeded'" class="panel">
      <ul v-if="list.data.items.length" class="publication-list" ref="records">
        <li v-for="publication in list.data.items" :key="publication.id">
          <h2>{{ publication.fields.jobTitle ?? publication.fields.companyName ?? `招聘发布 ${publication.id}` }}</h2>
          <p v-if="publication.fields.jobTitle && publication.fields.companyName">{{ publication.fields.companyName }}</p>
          <button type="button" :aria-expanded="selectedId === publication.id"
            :aria-label="`查看详情：${publication.fields.jobTitle ?? publication.fields.companyName ?? publication.id}`"
            :data-publication-id="publication.id" @click="select(selectedId === publication.id ? undefined : publication.id)">查看详情</button>
        </li>
      </ul>
      <p v-else-if="!failure" role="status">{{ list.data.total === 0 ? '暂无招聘发布。' : '当前页没有招聘发布。' }}</p>
      <nav v-if="pageCount > 1 || page > 1" class="pagination" aria-label="招聘发布分页">
        <button type="button" :disabled="page <= 1" @click="changePage(Math.min(page - 1, pageCount))">上一页</button>
        <span>第 {{ page }} / {{ pageCount }} 页</span>
        <button type="button" :disabled="page >= pageCount" @click="changePage(page + 1)">下一页</button>
      </nav>
    </div>

    <p v-if="detail?.status === 'loading'" role="status">正在加载招聘发布详情…</p>
    <section v-else-if="detail?.status === 'succeeded'" class="panel" aria-labelledby="publication-detail-heading">
      <h2 id="publication-detail-heading" ref="detailTitle" tabindex="-1">招聘发布详情</h2>
      <button type="button" @click="select()">收起详情</button>
      <dl>
        <template v-for="(value, field) in detail.data.fields" :key="field">
          <dt>{{ importFieldLabel(field) }}</dt><dd>{{ value ?? '未知' }}</dd>
        </template>
      </dl>
      <h3 v-if="detail.data.sources.length">来源证据</h3>
      <dl v-for="(source, index) in detail.data.sources" :key="index" class="source">
        <template v-for="(value, field) in source" :key="field">
          <dt>{{ importFieldLabel(field) }}</dt>
          <dd><time v-if="field === 'obtainedAt' && value" :datetime="value">{{ value }}</time><template v-else>{{ value }}</template></dd>
        </template>
      </dl>
    </section>
  </section>
</template>

<style scoped>
.publications { display: grid; gap: 1rem; max-width: 68rem; margin: 2rem auto; }
.publications > a { justify-self: start; color: #155562; }
h1, h2, p { margin: 0; }
h1 { font-size: 1.75rem; }
h2 { font-size: 1.15rem; }
.panel, .notice {
  padding: clamp(1rem, 4vw, 1.5rem);
  border: 1px solid #dbe3ea;
  border-radius: .75rem;
  background: #fff;
  overflow-wrap: anywhere;
}
.notice { border-color: #eac3be; background: #fff5f4; color: #78251e; }
.publication-list { list-style: none; margin: 0; padding: 0; }
.publication-list li { padding: .75rem 0; border-bottom: 1px solid #dbe3ea; }
.publication-list li:first-child { padding-top: 0; }
button {
  min-height: 2.5rem;
  padding: .45rem .85rem;
  border: 1px solid #899bab;
  border-radius: .375rem;
  background: #fff;
  color: inherit;
  font: inherit;
  cursor: pointer;
}
button:disabled { opacity: .6; cursor: default; }
:is(button, a):focus-visible { outline: 2px solid #155562; outline-offset: 2px; }
.notice button, li button { margin-top: .5rem; }
.pagination { display: flex; align-items: center; justify-content: end; flex-wrap: wrap; gap: .75rem; margin-top: 1rem; }
dl { display: grid; grid-template-columns: max-content minmax(0, 1fr); gap: .25rem .75rem; }
dd { margin: 0; white-space: pre-wrap; }
.source + .source { padding-top: 1rem; border-top: 1px solid #dbe3ea; }
</style>
