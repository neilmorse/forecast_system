<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import type { Issue } from '../api/types/error'
import type { MappingTarget, MappingView, SaveMappingRequest } from '../api/types/imports'
import { publicationFieldNames, sourceFieldNames } from '../api/types/publications'
import { useImportsStore } from '../stores/imports'
import { importFieldLabel } from './import-labels'

// Implements: [AC-24] [AC-27] [AC-28] [AC-30]
const props = defineProps<{ fileName?: string | null; mapping: MappingView; issues: Issue[]; busy: boolean; hasFile: boolean; canPreview: boolean }>()
const emit = defineEmits<{
  save: [columns: SaveMappingRequest['columns']]
  preview: [columns?: SaveMappingRequest['columns']]
}>()
const targets = [...publicationFieldNames, ...sourceFieldNames]
const methods = { SAME_NAME: '同名匹配', MANUAL: '人工匹配', UNMATCHED: '未匹配' }
const choices = ref<SaveMappingRequest['columns']>([])
const imports = useImportsStore()
const readingHeaders = computed(() => imports.requests.headers.status === 'loading')
const headerError = computed(() => imports.requests.headers.error)
async function readOriginal(file?: File) {
  try {
    await imports.loadHeaders(file)
  } catch {
    // The store exposes the current request failure; obsolete requests are discarded.
  }
}
onMounted(() => {
  if (props.hasFile && !imports.sourceHeaders) void readOriginal()
})
watch(() => props.mapping, (view) => {
  choices.value = view.columns.map(({ sourceIndex, targetField }) => ({ sourceIndex, targetField }))
}, { immediate: true })
const changed = computed(() => choices.value.some((choice, i) =>
  choice.targetField !== props.mapping.columns[i].targetField || !!choice.identityBasis))
const missingTargets = computed(() => {
  const selected = new Set(choices.value.map(choice => choice.targetField))
  const required = ['companyName', 'jobTitle'] as const
  const missing = required.filter(target => !selected.has(target)).map(importFieldLabel)
  return missing
})
const aliases: Record<string, MappingTarget> = {
  公司名称:'companyName', 招聘职位:'jobTitle', 岗位:'jobTitle', 工作地点:'workCity', 行业:'industryCategory',
  职位描述:'descriptionExcerpt', 岗位描述:'descriptionExcerpt', 岗位职责:'descriptionExcerpt', 任职要求:'skillRequirements', 待遇:'salary', 月薪范围:'salary',
  工作年限:'experience', 学历要求:'education', 发布日期:'publishedOn', 授权来源:'sourceChannel',
  实际取得时间:'obtainedAt', 逐行出处:'provenance',
}
function suggestRemaining() {
  const used = new Set(choices.value.map(choice => choice.targetField))
  for (const [index, col] of props.mapping.columns.entries()) {
    const name = imports.sourceHeaders?.[col.sourceIndex - 1] ?? col.sourceName
    const target = name && Object.hasOwn(aliases, name) ? aliases[name] : undefined
    if (!choices.value[index].targetField && target && !used.has(target)) {
      choices.value[index].targetField = target
      used.add(target)
    }
  }
}
const matched = computed(() => choices.value.filter(choice => choice.targetField).length)
const conflicts = computed(() => new Set(props.issues.map(issue => issue.sourceIndex)))

function selectFile(event: Event) {
  const input = event.target as HTMLInputElement
  const selected = input.files?.[0]
  input.value = ''
  if (selected) void readOriginal(selected)
}
</script>
<template>
  <section aria-labelledby="mapping-heading">
    <h2 id="mapping-heading" class="sr-text">列映射</h2>
    <template v-if="mapping.columns.length">
      <label v-if="!hasFile || headerError">重新选择原文件<input type="file" accept=".xlsx,.csv" :disabled="busy || readingHeaders" @change="selectFile"></label>
      <p v-if="readingHeaders" role="status">正在核对原文件并读取表头…</p>
      <p v-if="headerError" role="alert">{{ headerError instanceof Error && 'code' in headerError && headerError.code === 'FILE_MISMATCH' ? '文件与当前批次不符，请重新选择当时上传的原文件。' : headerError instanceof Error ? headerError.message : '读取原表头失败，请重新选择原文件。' }}</p>
      <div class="mapping-progress"><span class="file-icon"><i class="ico" data-i="file-text" /></span>
        <div class="file-name"><strong>{{fileName ?? '当前导入文件'}}</strong><small>{{choices.length}} 个源字段</small></div>
        <span>已映射 <b>{{ matched }} / {{ choices.length }}</b></span><progress :value="matched" :max="choices.length" aria-label="字段映射进度"></progress>
        <button type="button" :disabled="busy" @click="suggestRemaining">匹配剩余字段</button></div>
      <p v-if="choices.length > matched" class="warning">有 {{choices.length-matched}} 个源字段尚未映射，请核对目标字段或保留跳过。</p>
      <div class="scroll">
        <table>
          <thead><tr><th>源文件字段</th><th>获准示例</th><th>系统字段</th><th>匹配方式</th><th>确认状态</th></tr></thead>
          <tbody>
            <tr v-for="(col, i) in mapping.columns" :key="col.sourceIndex" :class="{ conflict: conflicts.has(col.sourceIndex) }">
              <th scope="row">第 {{ col.sourceIndex }} 列 · {{ imports.sourceHeaders?.[col.sourceIndex - 1] || col.sourceName || '请对照原表列号' }}</th>
              <td><span class="cell-label" aria-hidden="true">获准示例</span>{{ choices[i].targetField === col.targetField ? col.sampleValues.join('、') : '' }}</td>
              <td><span class="cell-label" aria-hidden="true">目标字段</span>
                <select v-model="choices[i].targetField" :aria-label="`第 ${col.sourceIndex} 列目标字段`"
                  :aria-invalid="conflicts.has(col.sourceIndex)" :disabled="busy" @change="delete choices[i].identityBasis">
                  <option :value="null">跳过</option>
                  <option v-for="target in targets" :key="target" :value="target">{{ importFieldLabel(target) }}</option>
                </select>
                <label v-if="col.sourceName === '岗位编码' && choices[i].targetField === 'sourcePublicationNumber'">
                  识别依据<input v-model="choices[i].identityBasis" :disabled="busy">
                </label>
              </td>
              <td><span class="cell-label" aria-hidden="true">匹配方式</span><span class="badge">{{ choices[i].targetField !== col.targetField ? '待保存' : !col.confirmed && col.matchMethod === 'MANUAL' ? '别名预填' : methods[col.matchMethod] }}</span></td>
              <td><span class="cell-label" aria-hidden="true">确认状态</span><span class="badge" :class="col.confirmed && col.targetField === choices[i].targetField ? 'good' : 'warn'">{{ col.confirmed && col.targetField === choices[i].targetField ? '已确认' : '未确认' }}</span></td>
            </tr>
          </tbody>
        </table>
      </div>
      <section class="mapping-tags" aria-labelledby="skill-tag-heading">
        <h3 id="skill-tag-heading">AI 技能标签匹配</h3>
        <p v-if="changed">保存映射后将按新的字段匹配标签。</p>
        <p v-else-if="!imports.tagMappingReady">请映射岗位描述，保存后自动匹配技能标签。</p>
        <p v-else-if="!hasFile">选择原文件后自动匹配。</p>
        <p v-else-if="imports.requests.tags.status === 'loading'" role="status">正在根据获准的技能原文匹配标签…</p>
        <div v-else-if="imports.requests.tags.status === 'failed'" role="alert">
          <span>标签匹配失败{{ imports.requests.tags.error instanceof Error ? '：' + imports.requests.tags.error.message : '' }}。</span>
          <button type="button" @click="imports.matchTags()">重试标签匹配</button>
        </div>
        <template v-else-if="imports.requests.tags.status === 'succeeded'">
          <ul v-if="imports.tagSuggestions.length" aria-label="技能原词与建议标签">
            <li v-for="tag in imports.tagSuggestions" :key="JSON.stringify([tag.term,tag.label])">{{tag.term}} → {{tag.label}}</li>
          </ul>
          <p v-else>{{imports.hasTagEvidence ? '模型未识别到技能标签。' : '当前映射中没有获准用于模型匹配的技能文本。'}}</p>
        </template>
      </section>
      <p v-if="missingTargets.length" role="status">预览前请映射：{{ missingTargets.join('、') }}。</p>
      <footer class="task-actions"><RouterLink :to="{name:'import-batches'}">上一步</RouterLink>
      <button type="button" :disabled="busy" @click="emit('save', choices)">保存映射</button>
      <button type="button" class="primary" :disabled="busy || missingTargets.length > 0 || !hasFile"
        @click="emit('preview', changed || !canPreview ? choices : undefined)">校验预览</button></footer>
    </template>
    <p v-else>此批次没有源列映射，请返回导入主页重新选择原文件并新建导入。</p>
  </section>
</template>
<style scoped src="../workspace/assets/icons.css"></style>

<style scoped>
.mapping-tags { margin: 12px 0; padding: 12px 14px; background: #f7fafd; border: 1px solid #dbe7f2; border-radius: 4px; }
.mapping-tags h3 { margin: 0 0 5px; font-size: 13px; }
.mapping-tags p { margin: 0; }
.mapping-tags ul { display: flex; flex-wrap: wrap; gap: 6px; margin: 8px 0 0; padding: 0; list-style: none; }
.mapping-tags li { padding: 3px 7px; color: #315d89; background: #eaf2fa; border-radius: 3px; overflow-wrap: anywhere; }
.mapping-tags button { margin-left: 8px; }
</style>
