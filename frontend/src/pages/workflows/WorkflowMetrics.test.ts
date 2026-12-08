import { mount } from '@vue/test-utils'
import { expect,it } from 'vitest'
import WorkflowMetrics from './WorkflowMetrics.vue'
it('[AC-36] 业务指标分别展示授权范围的零条记录与尚未取得的数量',()=>{
  const page=mount(WorkflowMetrics,{props:{items:[{label:'待裁决',value:0},{label:'生效课程',value:null}]}})
  expect(page.findAll('dd').map(x=>x.text())).toEqual(['0','—'])
})
