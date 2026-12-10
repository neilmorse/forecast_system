<script setup lang="ts">
import type { Ref } from 'vue'
defineProps<{history:{loading:Ref<boolean>; error:Ref<string>; hasMore:Ref<boolean>; refresh:()=>void; more:()=>void}}>()
</script>
<template>
  <p v-if="history.loading.value" role="status">正在读取审计记录…</p>
  <p v-if="history.error.value" role="alert">{{ history.error.value }} <button @click="history.refresh()">重新查询</button></p>
  <button v-if="history.hasMore.value" :disabled="history.loading.value" @click="history.more()">加载更早记录</button>
</template>
