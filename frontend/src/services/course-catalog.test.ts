import { expect, it } from 'vitest'
import { changedPointCodes, outlineText, relatedTags, type Course, type Draft, type Syllabus } from './course-catalog'
const syllabus: Syllabus = { outline: '单元一：需求建模', units: [{ name:'建模实训',hours:8 }],
  points:[{code:'KP-1',name:'需求分析',module:'需求工程',goal:'建立需求模型',tagIds:['a']}] }
const course: Course = {id:'11',name:'软件工程',version:'1',body:'能独立验证需求',skills:'需求分析',systemId:'1',code:'SE-201',
  category:'专业核心课',semester:5,credits:4,hours:64,owner:'课程组',syllabus:JSON.stringify(syllabus)}
it('[AC-41] 导出当前可见课程的完整大纲并标明状态',()=>{
  const text=outlineText(course,'软件工程 · 2026-2027 · V3.2','已发布',[{id:'a',name:'UML'}])
  for(const value of ['V3.2','已发布','SE-201','4 / 64','课程组','能独立验证需求','单元一：需求建模','需求分析','建立需求模型','UML','建模实训　8 学时']) expect(text).toContain(value)
  expect(relatedTags(syllabus.points[0],[])).toEqual([])
})
it('[AC-41] 待更新技能点只统计已新增、已修改或已移除的知识技能点',()=>{
  const draft:Draft={...course,id:'21',courseId:course.id,baseVersion:'1',suggestionId:null,publicationId:null,status:'DRAFT',teacherId:'12',reason:null}
  expect(changedPointCodes(draft,course).size).toBe(0)
  draft.syllabus=JSON.stringify({...syllabus,points:[{...syllabus.points[0],code:'KP-2'}]})
  expect([...changedPointCodes(draft,course)].sort()).toEqual(['KP-1','KP-2'])
})
