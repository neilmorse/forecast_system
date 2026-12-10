import { effectScope, ref } from 'vue'
import { flushPromises } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { expect, it, vi } from 'vitest'
import { useSessionStore } from '../stores/session'
import fixture from '../../../tests/fixtures/contracts/session.json'
import { usePagedHistory } from './usePagedHistory'

it('AC-10 按上一页末条的精确编号取更早事件，切换范围重置游标', async () => {
  setActivePinia(createPinia())
  const session = useSessionStore()
  session.loginResponse = { ...fixture.loginResponse, tokenType: 'Bearer' }
  const first = Array.from({length:100}, (_,i) => ({ id: String(9007199254741191n - BigInt(i)) }))
  const fetch = vi.fn().mockResolvedValueOnce(Response.json(first))
    .mockResolvedValueOnce(Response.json([{id:'8'}])).mockResolvedValueOnce(Response.json([]))
  vi.stubGlobal('fetch', fetch)
  const effects = effectScope()
  try {
    const path = ref<`/${string}`>('/scopes/101/access/audit')
    const history = effects.run(() => usePagedHistory<{id:string}>(() => path.value))!
    await flushPromises()
    await history.more()
    expect(fetch.mock.calls[1][0]).toBe('/api/scopes/101/access/audit?beforeId=' + first[99].id)
    expect(history.rows.value).toHaveLength(101)
    expect(history.hasMore.value).toBe(false)
    path.value = '/scopes/102/access/audit'
    await flushPromises()
    expect(history.rows.value).toEqual([])
    expect(fetch.mock.calls[2][0]).toBe('/api/scopes/102/access/audit')
  } finally { effects.stop(); vi.unstubAllGlobals() }
})
