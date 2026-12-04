<script setup lang="ts">
defineProps<{ page: number; totalPages: number; label: string; busy?: boolean }>()
defineEmits<{ change: [page: number] }>()
</script>

<template>
  <nav v-if="totalPages > 1 || page > 1" class="workspace-actions" :aria-label="label">
    <button type="button" :disabled="busy || page <= 1" @click="$emit('change', Math.min(page - 1, totalPages))">上一页</button>
    <span>第 {{ page }} / {{ totalPages }} 页</span>
    <button type="button" :disabled="busy || page >= totalPages" @click="$emit('change', page + 1)">下一页</button>
  </nav>
</template>
