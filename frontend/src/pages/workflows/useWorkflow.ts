import { computed, ref, shallowRef, watch } from 'vue'
import { useRoute } from 'vue-router'
import { request, HttpError } from '../../api/http'
import { useSessionStore } from '../../stores/session'

export const statusName: Record<string,string> = {
  PROPOSED:'待裁决', ACCEPTED:'已采纳', RETURNED:'已退回', DRAFT:'草稿', PENDING:'待审核', APPROVED:'已批准', PUBLISHED:'已发布',
}
export function useWorkflow<T>(resource: string) {
  const route=useRoute()
  const session=useSessionStore()
  const path=computed(() => `/scopes/${route.params.scopeId}/${resource}` as const)
  const rows=shallowRef<T[]>([])
  const error=ref('')
  const loading=ref(false)
  const busy=ref(false)
  const refresh=ref(0)
  function fail(e:unknown,token:string,onError?: (error: unknown) => void) {
    if (e instanceof HttpError && e.status===401) session.invalidateSession(token)
    if (onError) onError(e)
    else error.value=e instanceof Error ? e.message : '请求失败'
  }
  watch([path,()=>session.accessToken,refresh],async ([url,token],_,cleanup)=>{
    let active=true
    cleanup(()=>{ active=false })
    rows.value=[]; error.value=''; loading.value=true
    if (!token) return
    try {
      const result=await request<T[]>(url,{accessToken:token})
      if (!Array.isArray(result)) throw new Error('响应缺少业务记录')
      if (active) rows.value=result
    } catch(e) { if(active) fail(e,token) }
    finally { if(active) loading.value=false }
  },{immediate:true})
  async function write(id:string|undefined,body:object,onError?: (error: unknown) => void) {
    const token=session.accessToken
    if (!token || busy.value) return false
    const url=path.value
    busy.value=true
    if (!onError) error.value=''
    try {
      await request(id ? `${url}/${id}` : url,{method:id?'PUT':'POST',body,accessToken:token})
      if(url!==path.value || token!==session.accessToken) return false
      refresh.value++
      return true
    } catch(e) { if(url===path.value && token===session.accessToken) fail(e,token,onError); return false }
    finally { busy.value=false }
  }
  return { rows,error,loading,busy,refresh,write,path,session,route }
}
