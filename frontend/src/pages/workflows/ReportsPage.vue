<script setup lang="ts">
import { computed,ref,watch } from 'vue'
import {request} from '../../api/http'
import {useWorkflow,statusName} from './useWorkflow'
interface Report {id:string;publicationId:string;title:string;body:string;status:string;reason:string|null;version:string;authorId:string;reviewerId:string|null;publishedAt:string|null}
const {rows,error,loading,busy,refresh,write,path,session,route}=useWorkflow<Report>('reports')
const report=computed(()=>rows.value.find(r=>r.id===route.query.id))
const analyst=computed(()=>session.session?.roles.includes('DATA_ANALYST'))
const lead=computed(()=>session.session?.roles.includes('PROGRAM_LEAD'))
const edit=computed(()=>report.value && analyst.value && report.value.authorId===session.session?.userId && ['DRAFT','RETURNED'].includes(report.value.status))
const title=ref(''),body=ref(''),evidence=ref(''),reason=ref('')
watch([report,()=>route.params.scopeId],()=>{ title.value=report.value?.title??'';body.value=report.value?.body??'';evidence.value=report.value?.publicationId??String(route.query.publication??'');reason.value='' },{immediate:true})
async function save(action:string) {
  if(await write(report.value?.id,{title:title.value,body:body.value,publicationId:evidence.value,version:report.value?.version,reason:reason.value,action})) {
    if(!report.value){title.value='';body.value='';evidence.value=''}
  }
}
async function download(id?:string) {
  try {
    const blob=await request(id?`${path.value}/${id}/pdf`:`${path.value}/export`,{accessToken:session.accessToken,binaryMediaType:id?'application/pdf':'text/csv'})
    const url=URL.createObjectURL(blob), a=document.createElement('a')
    a.href=url;a.download=id?`报告-${id}.pdf`:'成果台账.csv';a.click();setTimeout(()=>URL.revokeObjectURL(url),1000)
  } catch(e) {error.value=String(e)}
}
</script>
<template><div class="flow"><h1>报告与成果</h1>
<p v-if="error" role="alert">{{ error }} <button @click="refresh++">重新查询</button></p>
<section><header class="actions"><h2>报告库</h2><button @click="download()">导出成果台账</button><RouterLink v-if="analyst && report" :to="{query:{}}">编制新报告</RouterLink></header>
<p v-if="loading">正在读取报告…</p><p v-else-if="!rows.length && !error">当前范围暂无可见报告。</p>
<article v-for="r in rows" :key="r.id"><header><RouterLink :to="{query:{id:r.id}}">{{ r.title }}</RouterLink><small>{{ statusName[r.status] }} · 版本 {{ r.version }}</small></header>
<template v-if="r.id===report?.id"><p>{{ r.body }}</p><p>依据发布编号 {{ r.publicationId }} · 编制人 {{ r.authorId }}</p><p v-if="r.reason">审核人 {{ r.reviewerId }} · {{ r.reason }}</p>
<button v-if="r.status==='PUBLISHED'" @click="download(r.id)">下载 PDF</button>
<form v-if="r.status==='PENDING' && lead" @submit.prevent="save('PUBLISH')"><label>审核理由<textarea v-model.trim="reason" required /></label><div class="actions"><button :disabled="busy">审核发布</button>
<button type="button" :disabled="busy || !reason" @click="save('RETURN')">退回报告</button></div></form>
</template></article></section>
<section v-if="analyst && (!route.query.id || edit)"><h2>{{ edit?'编辑报告':'编制报告' }}</h2><form @submit.prevent="save(edit?'SAVE':'CREATE')">
<label>报告标题<input v-model.trim="title" required maxlength="191"></label><label>依据发布编号<input v-model.trim="evidence" required pattern="[1-9][0-9]*" :readonly="!!edit"></label>
<label>报告正文<textarea v-model.trim="body" required rows="6" maxlength="12000" /></label><div class="actions"><button :disabled="busy">保存草稿</button><button v-if="edit" type="button" :disabled="busy || !title || !body" @click="save('SUBMIT')">提交审核</button></div></form></section>
</div></template>
<style scoped src="./workflow.css"></style>
