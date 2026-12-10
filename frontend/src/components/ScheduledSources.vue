<script setup lang="ts">
import { computed,nextTick,ref,watch } from 'vue'
import { useSessionStore } from '../stores/session'
import { request } from '../api/http'
interface Schedule {id:string;name:string;version:string;workerId:string|null;periodSeconds:number|null;lastSuccess:string|null;gapSince:string|null;pauseReason:string|null}
interface Event {id:string;action:string;reason:string|null;occurredAt:string;gapStart:string|null;batchId:string|null}
const props=defineProps<{scope:string}>()
const emit=defineEmits<{updated:[]}>()
const session=useSessionStore(),open=ref(false),rows=ref<Schedule[]>([]),selected=ref(''),events=ref<Event[]>([])
const worker=ref(''),period=ref(3600),verified=ref(false),busy=ref(false),error=ref(''),historyError=ref(''),revision=ref(0),older=ref(false)
const reasons:Record<string,string>={DENIED:'来源拒绝访问',AUTH_EXPIRED:'取得授权已失效',RATE_LIMIT:'来源频率受限',IMPORT_FAILED:'接入失败'}
const actions:Record<string,string>={QUEUE:'加入同步队列',CONFIGURE:'配置周期',RESUME:'恢复接入',PAUSE:'暂停接入',SUCCESS:'接入成功',FAILED:'接入失败'}
const path=computed(()=>`/scopes/${props.scope}/scheduled-sources` as const)
const row=computed(()=>rows.value.find(r=>r.id===selected.value))
const loadingHistory=ref(false)
const scheduleSelect=ref<HTMLSelectElement>()
async function configure(id:string){open.value=true;selected.value=id;await nextTick();scheduleSelect.value?.focus()}
defineExpose({configure})
watch([open,path,()=>session.accessToken,revision],async(_,__,cleanup)=>{
  let active=true;cleanup(()=>{active=false})
  rows.value=[];error.value=''
  if(!open.value || !session.accessToken)return
  try {
    const response=await request<Schedule[]>(path.value,{accessToken:session.accessToken})
    if(!Array.isArray(response))throw new Error('定期来源响应无效')
    if(active)rows.value=response
  }catch(e){if(active)error.value=String(e)}
})
async function history(item:Schedule,more:boolean) {
  const token=session.accessToken
  loadingHistory.value=true;historyError.value=''
  try {
    const before=more?'?beforeId='+events.value[events.value.length-1].id:''
    const result=await request<Event[]>(`${path.value}/${item.id}/history${before}`,{accessToken:token})
    if(!Array.isArray(result))throw new Error('来源历史响应无效')
    if(item===row.value && token===session.accessToken){events.value=more?[...events.value,...result]:result;older.value=result.length===100}
  }catch(e){if(item===row.value)historyError.value=String(e)}
  finally{if(item===row.value)loadingHistory.value=false}
}
watch(row,item=>{
  events.value=[];older.value=false;historyError.value='';verified.value=false
  worker.value=item?.workerId??'';period.value=item?.periodSeconds??3600
  if(item)void history(item,false)
})
async function save(resume:boolean) {
  const item=row.value,token=session.accessToken
  if(!item || busy.value)return
  busy.value=true
  try {
    const body=resume?{action:'RESUME',authorizationVerified:verified.value}:{workerId:worker.value,periodSeconds:period.value}
    await request(`${path.value}/${item.id}`,{method:'PUT',accessToken:token,body:{...body,version:item.version}})
    if(item===row.value && token===session.accessToken){revision.value++;emit('updated')}
  }catch(e){if(item===row.value)error.value=String(e)}
  finally{busy.value=false}
}
</script>
<template><section class="panel pad"><button @click="open=!open" :aria-expanded="open">管理定期来源</button>
  <template v-if="open"><p v-if="error" role="alert">{{error}} <button @click="revision++">重新查询</button></p>
    <label>定期接入来源<select ref="scheduleSelect" v-model="selected"><option value="">选择来源</option><option v-for="r in rows" :value="r.id" :key="r.id">{{r.name}}</option></select></label>
    <template v-if="row"><p>最近成功时间 · {{row.lastSuccess??'暂无'}}　当前缺数起点 · {{row.gapSince??'无'}}</p>
      <form @submit.prevent="save(false)"><label>独立任务账号编号<input required pattern="[1-9][0-9]*" v-model="worker"></label>
        <label>接入周期（秒）<input required type="number" min="1" step="1" v-model.number="period"></label><button :disabled="busy">保存定期接入配置</button></form>
      <p v-if="row.pauseReason">已暂停 · {{reasons[row.pauseReason]}} <label><input type="checkbox" v-model="verified">已核实授权与来源恢复</label>
        <button :disabled="!verified || busy" @click="save(true)">恢复定期接入</button></p>
      <h3>接入历史</h3><p v-if="historyError" role="alert">{{historyError}} <button @click="history(row,false)">重新查询</button></p>
      <p v-for="event in events" :key="event.id">{{event.occurredAt}} · {{actions[event.action]}} <span v-if="event.reason">· {{reasons[event.reason]}}</span>
        <span v-if="event.batchId"> · 批次 {{event.batchId}}</span><span v-if="event.gapStart"> · 缺数起点 {{event.gapStart}}</span></p>
      <button v-if="older" :disabled="loadingHistory" @click="history(row,true)">加载更早记录</button>
    </template>
  </template></section></template>
