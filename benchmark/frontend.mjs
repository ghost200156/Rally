// Exercise the shipped rendering functions in Node without controlling a browser.
import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
import {runInNewContext} from 'node:vm'

const root = new URL('../src/main/resources/static/', import.meta.url)
const source = readFileSync(new URL('app.js', root), 'utf8')
const elements = new Map()
const document = {
  querySelector(key) {
    if (!elements.has(key)) elements.set(key, {dataset:{},showModal(){this.open=true}})
    return elements.get(key)
  },
  querySelectorAll() { return [] }
}
const data = {
  user:1, name:'<test>', today:'2026-12-31', days:['2026-12-31'], bookings:[],
  venues:[{id:2,name:'球馆',district:'徐汇',address:'示例路',photo:1,km:2}],
  lessons:[{id:3,venueId:2,title:'网球',sport:'网球',photo:3,starts:Date.now()+86400000,
            coach:'张',capacity:6,remaining:1,minutes:60}]
}
const notes = [{id:1,nickname:'搭子',body:'<img onerror=alert(1)>',created:Date.now(),photo:2,cheers:0,liked:0,followed:0,athlete_id:2}]
const render = runInNewContext(source.replace(/route\(\)\s*$/, '') + `
  (view,model,rows)=>{
    tab=view; data=model; notes=rows; draw()
    if(view==='classes') detail(3)
    return page.innerHTML
  }`, {document,window:{},setInterval(){}})
for(const [view,label] of Object.entries({home:'今日已签到',classes:'立即抢位',venues:'查看排课',notes:'发布动态',mine:'还没有预约'})){
  const html=render(view,data,notes)
  assert.ok(html.includes(label),view)
  assert.doesNotMatch(html,/<img onerror|<test>|undefined|NaN/)
}
for(const [state,label] of Object.entries({HELD:'确认参加',WAITING:'退出候补',CONFIRMED:'取消预约'})){
  data.bookings=[{id:5,lesson_id:3,state,position_no:1,deadline:Date.now()+300000}]
  render('classes',data,notes)
  assert.ok(document.querySelector('article').innerHTML.includes(label),state)
}
console.log('PASS: 5 views, 3 booking states, escaped text')

const plan = runInNewContext(source.replace(/route\(\)\s*$/, '')+'\nbestPlan', {document,window:{},setInterval(){}})
const course=(id,start,minutes)=>({id,starts:start*60000,minutes})
const choices=[course(1,0,45),course(2,15,110),course(3,45,60)]
assert.equal(plan(choices,0).minutes,110)
choices[1].minutes=100
assert.equal(plan(choices,0).minutes,105)
assert.equal(plan(choices,15*60000).minutes,100)
choices[1].minutes=105
assert.equal(plan(choices,0).items.length,1)
const other={...data.lessons[0],id:4,title:'瑜伽'}
data.lessons.push(other)
data.bookings=[{id:6,lesson_id:4,state:'WAITING',position_no:1}]
assert.match(render('classes',data,notes),/时间冲突/)
assert.match(document.querySelector('article').innerHTML,/查看冲突课程/)
other.starts+=3600000
assert.doesNotMatch(render('classes',data,notes),/时间冲突/)
console.log('PASS: optimal schedule, rest gap, tie break, waiting conflict, adjacent lessons')

const legs=[{...course(5,0,60),venueId:1},{...course(6,0,50),venueId:2},{...course(7,70,60),venueId:2}]
const trip=(a,b)=>a===b?0:15
assert.equal(plan(legs,0,trip).minutes,110)
assert.equal(plan(legs,21*60000,trip).minutes,60)
assert.equal(plan(legs,0,()=>10).minutes,120)
const km=runInNewContext(source.replace(/route\(\)\s*$/, '')+'\nkmBetween', {document,window:{},setInterval(){}})
assert.ok(Math.abs(km({lat:0,lng:0},{lat:1,lng:0})-111.195)<0.01)
console.log('PASS: venue-specific predecessors, rest plus travel, exact arrival and distance')
