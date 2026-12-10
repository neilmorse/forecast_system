<script setup lang="ts">
defineProps<{ current: number }>()
const labels = ['上传文件', '字段映射', '数据校验', '自动分析', '完成']
</script>
<template>
  <ol aria-label="导入流程" class="import-steps">
    <li v-for="(label, i) in labels" :key="label" :aria-current="i + 1 === current ? 'step' : undefined" :class="{ done: i+1 < current }">
      <b><i v-if="i+1 < current" class="ico" data-i="clipboard-check" /><template v-else>{{i+1}}</template></b>
      <span>{{label}}<small>{{ i+1 < current || current === 5 ? '已完成' : i+1 === current ? '进行中' : '待开始' }}</small></span>
    </li>
  </ol>
</template>
<style scoped src="../workspace/assets/icons.css"></style>
