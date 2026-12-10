<script setup lang="ts">
import { onMounted, ref } from 'vue'
defineProps<{ title: string; description?: string; busy?: boolean }>()
const emit = defineEmits<{ close: [] }>()
const dialog = ref<HTMLDialogElement>()
onMounted(() => dialog.value?.showModal())
</script>
<template>
  <dialog
    ref="dialog"
    class="manage-dialog"
    aria-labelledby="management-dialog-title"
    @cancel.prevent="!busy && emit('close')"
  >
    <header>
      <div class="spread">
        <h2 id="management-dialog-title">{{ title }}</h2>
        <button type="button" class="dismiss" aria-label="关闭" :disabled="busy" @click="emit('close')">×</button>
      </div>
      <p v-if="description">{{ description }}</p>
    </header>
    <div class="dialog-body"><slot /></div>
    <footer>
      <slot name="actions"><button class="btn" @click="emit('close')">关闭</button></slot>
    </footer>
  </dialog>
</template>
<style scoped src="../workspace/workspace.css"></style>
<style scoped>
.manage-dialog {
  margin: auto;
  width: min(500px, 94vw);
  max-height: 90dvh;
  overflow: auto;
  padding: 0;
  border: 1px solid #d7e3ef;
  border-radius: 5px;
  color: #183953;
  background: white;
  box-shadow: 0 14px 52px #102f4438;
  font-size: 12px;
}
.manage-dialog::backdrop {
  background: #0b233a65;
}
header,
footer {
  padding: 13px 16px;
}
header {
  border-bottom: 1px solid #e5edf5;
}
h2 {
  font-size: 15px;
}
header p {
  font-size: 10px;
  margin-top: 3px;
  color: #70859a;
}
.dismiss {
  background: white;
  border: 1px solid #9bb0c2;
  border-radius: 50%;
  line-height: 1;
  color: #456580;
  width: 18px;
  height: 18px;
  padding: 0;
}
.dialog-body {
  padding: 18px 16px;
}
.manage-dialog footer {
  border-top: 1px solid #e5edf5;
  display: flex;
  gap: 8px;
  justify-content: flex-end;
}
</style>
