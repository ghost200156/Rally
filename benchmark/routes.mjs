// Exercise the shipped planner on reproducible synthetic Shanghai lessons.
import {readFileSync} from 'node:fs'
import {runInNewContext} from 'node:vm'
import assert from 'node:assert/strict'

const source=readFileSync(new URL('../src/main/resources/static/app.js',import.meta.url),'utf8')
const api=runInNewContext(source.replace(/route\(\)\s*$/, '')+`
  ({plan:bestPlan,km:kmBetween})`, {document:{querySelector(){return {}}},window:{},setInterval(){},Math})
let seed=1947
function random(n){
  seed=(Math.imul(1664525,seed)+1013904223)>>>0
  return Math.floor(seed/4294967296*n)
}
const venues=Array.from({length:8},()=>({lng:121.43+random(100)*.001,lat:31.18+random(100)*.001}))
const trip=(a,b)=>Math.ceil(api.km(venues[a],venues[b])*60/15)
const courses=n=>Array.from({length:n},(_,id)=>({id,starts:random(840)*60000,minutes:20+random(71),venueId:random(8)}))
function exhaustive(rows){
  const ordered=[...rows].sort((a,b)=>a.starts-b.starts)
  function visit(i,prev){
    if(i===ordered.length)return 0
    const l=ordered[i]
    const skip=visit(i+1,prev)
    if(prev&&prev.starts+(prev.minutes+15+trip(prev.venueId,l.venueId))*60000>l.starts)return skip
    return Math.max(skip,l.minutes+visit(i+1,l))
  }
  return visit(0,null)
}
for(let i=0;i<100;i++){
  const rows=courses(12)
  assert.equal(api.plan(rows,900000,trip).minutes,exhaustive(rows))
}
console.log('PASS: 100 randomized comparisons with exhaustive search')
for(const size of [100,1000]){
  const times=[]
  for(let i=0;i<105;i++){
    const rows=courses(size)
    const start=performance.now()
    api.plan(rows,900000,trip)
    if(i>=5)times.push(performance.now()-start)
  }
  times.sort((a,b)=>a-b)
  console.log(size,'courses, 8 venues, 100 trials, p50/p95/max ms',...[49,94,99].map(i=>times[i].toFixed(2)))
}
