<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { FieldConfirmation, ImportRowView } from '../api/types/imports'
import { importFieldLabel } from './import-labels'

// Implements: [AC-21] [AC-22] [AC-30]. Drafts belong to the currently displayed server preview.
const props = defineProps<{ rows: ImportRowView[]; editable: boolean; busy: boolean }>()
const emit = defineEmits<{ save: [entries: FieldConfirmation[]]; dirty: [dirty: boolean] }>()
const fields = computed(() => props.rows.flatMap(row => row.changes.map(change => ({
  row, change, key: row.rowNumber + '-' + change.field,
}))))
const drafts = ref<Record<string, string>>({})
watch(fields, entries => {
  drafts.value = Object.fromEntries(entries.map(({ key, change }) => [key, change.confirmation?.basis ?? '']))
}, { immediate: true })
const dirty = computed(() => fields.value.some(({ key, change }) =>
  drafts.value[key]?.trim() !== (change.confirmation?.basis ?? '')))
watch(dirty, value => emit('dirty', value), { immediate: true })
function save() {
  emit('save', fields.value.flatMap(({ key, row, change }) => {
    const basis = drafts.value[key].trim()
    return basis ? [{ rowNumber: row.rowNumber, field: change.field, basis }] : []
  }))
}
</script>

<template>
  <section v-if="fields.length" aria-labelledby="confirm-fields-heading">
    <h2 id="confirm-fields-heading">字段核验</h2>
    <p v-if="editable">核对本行出处后填写依据。清空依据并保存可撤回该项核验。</p>
    <fieldset v-for="{ key, row, change } in fields" :key="key" :disabled="busy">
      <legend>第 {{ row.rowNumber }} 行 · {{ importFieldLabel(change.field) }}</legend>
      <p>旧值 {{ change.previousValue ?? '未知' }}　拟更新值 {{ change.proposedValue ?? '未知' }}</p>
      <dl v-for="(source, index) in row.sources" :key="index">
        <template v-for="(value, field) in source" :key="field">
          <dt>{{ importFieldLabel(field) }}</dt><dd>{{ value ?? '未知' }}</dd>
        </template>
      </dl>
      <p v-if="change.confirmation">已核验 · {{ change.confirmation.confirmedBy }} ·
        <time :datetime="change.confirmation.confirmedAt">{{ change.confirmation.confirmedAt }}</time>
      </p>
      <p v-else>待核验</p>
      <label v-if="editable">核验依据
        <textarea v-model="drafts[key]" :aria-label="`第 ${row.rowNumber} 行${importFieldLabel(change.field)}核验依据`" />
      </label>
      <p v-else-if="change.confirmation">核验依据 {{ change.confirmation.basis }}</p>
    </fieldset>
    <button v-if="editable" type="button" :disabled="busy || !dirty" @click="save">保存本页核验</button>
  </section>
</template>

<style scoped>
fieldset { margin: 1rem 0; padding: .8rem; border: 1px solid #dbe3ea; }
legend { font-weight: 600; }
dl { display: grid; grid-template-columns: max-content 1fr; gap: .25rem .75rem; }
dd { margin: 0; overflow-wrap: anywhere; }
textarea { display: block; width: min(100%, 36rem); min-height: 3rem; font: inherit; }
button { padding: .5rem .8rem; font: inherit; }
</style>
