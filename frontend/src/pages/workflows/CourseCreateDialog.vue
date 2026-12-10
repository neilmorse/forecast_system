<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
const props = defineProps<{ mode: 'system' | 'course'; context: string; busy: boolean; error: string }>()
const emit = defineEmits<{ close: []; save: [body: object] }>()
const dialog = ref<HTMLDialogElement>()
const system = reactive({ major: '', academicYear: '', version: '', notes: '' })
const course = reactive({ name: '', code: '', category: '专业核心课', semester: 1, credits: '', hours: '', owner: '', objective: '', outline: '' })
onMounted(() => dialog.value?.showModal())
function save() {
  if (props.busy) return
  emit('save', props.mode === 'system' ? { ...system } : {
    ...course, credits: course.credits === '' ? null : Number(course.credits), hours: course.hours === '' ? null : Number(course.hours),
  })
}
</script>
<template>
  <dialog ref="dialog" aria-labelledby="create-title" :class="['create-dialog',mode]" @cancel.prevent="!busy && emit('close')">
    <form @submit.prevent="save">
      <header><div class="spread"><div class="inline"><h2 id="create-title">{{ mode==='system'?'新建课程体系':'新增课程' }}</h2><span class="tag">{{mode==='system'?'课程治理':context}}</span></div>
        <button class="close" type="button" aria-label="关闭" :disabled="busy" @click="emit('close')"><i class="ico" data-i="x"/></button></div>
        <p>{{mode==='system'?'创建后可在页面顶部「课程体系筛选」中按学年与版本号切换查看':'新增课程默认进入「草稿」状态，课程负责人确认提交后进入审核发布流程'}}</p></header>
      <fieldset :disabled="busy" class="fields">
        <template v-if="mode==='system'">
          <label class="wide">专业名称 <em>*</em><input name="major" v-model.trim="system.major" required maxlength="191" placeholder="如：人工智能技术应用" autofocus></label>
          <label>学年 <em>*</em><input name="academicYear" v-model.trim="system.academicYear" required maxlength="32" placeholder="如：2027-2028"></label>
          <label>版本号 <em>*</em><input name="version" v-model.trim="system.version" required maxlength="32" placeholder="如：V4.0"></label>
          <label class="wide">备注<textarea v-model.trim="system.notes" maxlength="4000" placeholder="如：依据 2027 版人才培养方案修订，新增 AI 应用方向"/></label>
        </template>
        <template v-else>
          <label>课程名称 <em>*</em><input name="name" v-model.trim="course.name" required maxlength="191" placeholder="如：智能体系结构设计" autofocus></label>
          <label>课程编码 <em>*</em><input name="code" v-model.trim="course.code" required maxlength="64" placeholder="如：AI-313"></label>
          <label>课程目录<select v-model="course.category"><option>专业核心课</option><option>专业方向课</option><option>实践课程</option></select></label>
          <label>开课学期<select v-model="course.semester"><option v-for="n in 12" :key="n" :value="n">第 {{n}} 学期</option></select></label>
          <label>学分<input v-model="course.credits" type="number" min="0" max="9999.9" step="0.1" placeholder="如：3.0"></label>
          <label>学时<input v-model="course.hours" type="number" min="1" max="10000" placeholder="如：48"></label>
          <label class="wide">课程负责人<input v-model.trim="course.owner" maxlength="191" placeholder="如：陈明 · 软件工程课程组"></label>
          <label class="wide">课程定位与能力目标<textarea v-model.trim="course.objective" maxlength="12000" placeholder="描述课程面向的岗位群、核心能力目标与产业技能要求"/></label>
          <label class="wide">课程大纲<textarea name="outline" v-model.trim="course.outline" maxlength="12000" rows="4" placeholder="按教学单元列出主要内容、实验安排与考核方式"/></label>
        </template>
        <p class="hint wide"><i class="ico" data-i="info"/>{{mode==='system'?'新课程体系默认从空白目录开始，可在其中继续新增课程目录与知识技能点。':'保存后可在课程详情中补充知识技能点、关联产业技能标签，并提交课程审批。'}}</p>
        <p v-if="error" class="wide" role="alert">{{error}}</p>
      </fieldset>
      <footer><small>带 <em>*</em> 为必填项</small><button class="btn" type="button" :disabled="busy" @click="emit('close')">取消</button>
        <button class="btn primary" :disabled="busy"><i class="ico" data-i="circle-check"/>{{busy?'正在保存…':mode==='system'?'创建课程体系':'保存并创建课程'}}</button></footer>
    </form>
  </dialog>
</template>
<style scoped src="../../workspace/workspace.css"></style>
<style scoped src="../../workspace/assets/icons.css"></style>
<style scoped>
.create-dialog{width:min(460px,94vw);max-height:92dvh;overflow:auto;padding:0;border:1px solid #d8e4ef;border-radius:7px;color:#173852;box-shadow:0 12px 50px #102c4938;font-family:inherit;font-size:11px;line-height:1.45;background:white}
.create-dialog.course{width:min(592px,94vw)}.create-dialog::backdrop{background:#0b233a66}
header,footer{padding:11px 14px}header{border-bottom:1px solid #e4edf4}header h2{font-size:14px}header p,small{color:#6b8297;font-size:10px;margin-top:4px}.close{border:1px solid #7890a7;border-radius:50%;display:grid;place-items:center;padding:2px}.close i{width:12px;height:12px}
.fields{margin:0;min-width:0;padding:18px 14px 13px;border:0;display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:16px 12px}.wide{grid-column:1/-1}
label{display:block;font-size:10px;color:#526e85}input,select,textarea{display:block;width:100%;padding:5px 8px;font-size:11px;border:1px solid #d5e2ed;border-radius:4px}input::placeholder,textarea::placeholder{color:#97a9bb}em,[role=alert]{color:#b44034}em{font-style:normal}
.hint{display:flex;gap:8px;align-items:center;background:#f7fafc;border:1px solid #e0eaf2;padding:8px;color:#607d94;font-size:9px}footer{border-top:1px solid #e3edf4;display:flex;align-items:center;gap:8px}footer small{margin:0 auto 0 0}
.system .fields{row-gap:14px}.fields :is(input,textarea,select):focus-visible{outline:2px solid #589bc5;outline-offset:0}.fields textarea{min-height:64px}.course textarea[name=outline]{min-height:81px}footer .btn{min-height:27px;font-size:10px}.create-dialog .tag{font-size:9px}.close i{width:10px;height:10px}
@media(max-width:520px){.fields{grid-template-columns:1fr;gap:12px}footer,header,.fields{padding:12px}}
</style>
