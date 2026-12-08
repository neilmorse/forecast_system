<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { Issue } from '../api/types/error'
import type { MappingView, SaveMappingRequest } from '../api/types/imports'
import { publicationFieldNames, sourceFieldNames } from '../api/types/publications'
import { importFieldLabel } from './import-labels'

// Implements: [AC-24] [AC-27] [AC-28] [AC-30]
const props = defineProps<{ mapping: MappingView; issues: Issue[]; busy: boolean; hasFile: boolean; canPreview: boolean }>()
const emit = defineEmits<{
  save: [columns: SaveMappingRequest['columns']]
  preview: [file?: File]
}>()
const targets = [...publicationFieldNames, ...sourceFieldNames]
const methods = { SAME_NAME: '同名匹配', MANUAL: '人工匹配', UNMATCHED: '未匹配' }
const choices = ref<SaveMappingRequest['columns']>([])
const file = ref<File>()
watch(() => props.mapping, (view) => {
  choices.value = view.columns.map(({ sourceIndex, targetField }) => ({ sourceIndex, targetField }))
}, { immediate: true })
const changed = computed(() => choices.value.some((choice, i) =>
  choice.targetField !== props.mapping.columns[i].targetField || !!choice.identityBasis))
const conflicts = computed(() => new Set(props.issues.map(issue => issue.sourceIndex)))

function selectFile(event: Event) {
  const input = event.target as HTMLInputElement
  file.value = input.files?.[0]
}
function preview() {
  emit('preview', file.value)
  file.value = undefined
}
</script>
<template>
  <section aria-labelledby="mapping-heading">
    <h2 id="mapping-heading">列映射</h2>
    <template v-if="mapping.columns.length">
      <div class="scroll">
        <table>
          <thead><tr><th>源列</th><th>获准示例</th><th>目标字段</th><th>匹配方式</th><th>确认状态</th></tr></thead>
          <tbody>
            <tr v-for="(col, i) in mapping.columns" :key="col.sourceIndex" :class="{ conflict: conflicts.has(col.sourceIndex) }">
              <th scope="row">第 {{ col.sourceIndex }} 列 · {{ col.sourceName ?? '未记录' }}</th>
              <td>{{ choices[i].targetField === col.targetField ? col.sampleValues.join('、') : '' }}</td>
              <td>
                <select v-model="choices[i].targetField" :aria-label="`第 ${col.sourceIndex} 列目标字段`"
                  :aria-invalid="conflicts.has(col.sourceIndex)" :disabled="busy" @change="delete choices[i].identityBasis">
                  <option :value="null">跳过</option>
                  <option v-for="target in targets" :key="target" :value="target">{{ importFieldLabel(target) }}</option>
                </select>
                <label v-if="col.sourceName === '岗位编码' && choices[i].targetField === 'sourcePublicationNumber'">
                  识别依据<input v-model="choices[i].identityBasis" :disabled="busy">
                </label>
              </td>
              <td>{{ methods[col.matchMethod] }}</td>
              <td>{{ col.confirmed && col.targetField === choices[i].targetField ? '已确认' : '未确认' }}</td>
            </tr>
          </tbody>
        </table>
      </div>
      <button type="button" :disabled="busy" @click="emit('save', choices)">保存映射</button>
      <template v-if="canPreview">
        <label v-if="!hasFile">重新选择原文件<input type="file" accept=".xlsx,.csv" :disabled="busy" @change="selectFile"></label>
        <button type="button" :disabled="busy || changed || (!file && !hasFile)" @click="preview">校验预览</button>
      </template>
    </template>
    <p v-else>此批次没有源列映射，请返回导入主页重新选择原文件并新建导入。</p>
  </section>
</template>
<style scoped>
.scroll { overflow-x: auto; margin-bottom: 1rem; }
table { width: 100%; border-collapse: collapse; }
th, td { padding: .5rem; text-align: left; border-bottom: 1px solid #dbe3ea; }
.conflict { background: #fff1eb; }
[aria-invalid="true"] { border: 2px solid #a43b31; }
button, select, input { font: inherit; }
button, label { margin: .25rem; }
</style>
