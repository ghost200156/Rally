const $=s=>document.querySelector(s)
const page=$('#page'), modal=$('dialog')
const paths={
 pin:'M20 10c0 6-8 12-8 12S4 16 4 10a8 8 0 1 1 16 0 M15 10a3 3 0 1 1-6 0 3 3 0 0 1 6 0',
 arrow:'M4 12h16m-6-6 6 6-6 6', time:'M22 12A10 10 0 1 1 2 12a10 10 0 1 1 20 0 M12 6v6l4 2',
 heart:'M12 21 3 12C-3 4 8 0 12 7 16 0 27 4 21 12Z',
 check:'M4 12l5 5L20 6', down:'M7 10l5 5 5-5', plus:'M5 12h14M12 5v14',
 cal:'M3 5h18v16H3zM7 3v4m10-4v4M3 10h18M8 15l3 3 5-5'
}
const icon=k=>`<svg viewBox="0 0 24 24" aria-hidden="true"><path d="${paths[k]}"/></svg>`
const esc=s=>String(s).replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;')
const img=i=>`<img src="/img/${i}.jpg" alt="">`
const btn=(label,action,id='',cls='')=>`<button class="btn ${cls}" data-do="${action}" data-id="${id}">${label}</button>`
const title=(name,right='')=>`<div class="line"><h2><em>//</em> ${name}</h2>${right}</div>`
const more=(href,label='查看全部')=>`<a class="more" href="#${href}">${label} ${icon('arrow')}</a>`
const blank=text=>`<div class="panel blank">${text}<a class="btn" href="#classes">去选课</a></div>`
let slide=0,place=0,data,offset=0,tab='home',sport='全部',only=false,notes=[],radius=25,point=[121.4737,31.2304],photo=0,toastTimer,busy=false,rev=0
const now=()=>Date.now()+offset
function toast(text){
  clearTimeout(toastTimer)
  $('#toast').textContent=text
  toastTimer=setTimeout(()=>$('#toast').textContent='',3200)
}
async function api(path,post=false,body){
  const result=await fetch('/api/'+path,{method:post?'POST':'GET',headers:{'X-Rally':'1','Content-Type':'application/json'},body:JSON.stringify(body)})
  if(!result.ok && path.startsWith('auth/'))throw Error(({401:'手机号或密码不正确',409:'手机号已注册，请登录',400:'请核对手机号、昵称和密码长度'})[result.status]||'暂时无法登录，请重试')
  if(result.status===409&&path.startsWith('reserve/'))throw Error('课程已开课或时间冲突，请查看最新课表')
  if(!result.ok) throw Error(({401:'体验身份已过期，请刷新',404:'未找到记录',409:'状态有变化，请刷新后重试',429:'点击太快，请稍后再试'})[result.status]||'操作失败，请稍后再试')
  if(!post || result.status===202) return result.json()
}
function openBox(html){
  $('article').innerHTML=html
  modal.showModal()
}
function distance(v){
  if(v.km!=null) return v.km
  return kmBetween({lng:point[0],lat:point[1]},v)
}
function kmBetween(origin,v){
  const rad=Math.PI/180
  const a=Math.sin((origin.lat-v.lat)*rad/2)**2+Math.cos(origin.lat*rad)*Math.cos(v.lat*rad)*Math.sin((origin.lng-v.lng)*rad/2)**2
  return 12742*Math.asin(Math.min(1,Math.sqrt(a)))
}
const venue=id=>data.venues.find(v=>v.id===id)
const booked=id=>data.bookings.find(b=>b.lesson_id===id)
const time=t=>new Intl.DateTimeFormat('zh-CN',{timeZone:'Asia/Shanghai',month:'numeric',day:'numeric',hour:'2-digit',minute:'2-digit',hour12:false}).format(t)
function hero(){
  const noon=Date.parse(data.today+'T12:00Z'),dow=(new Date(noon).getUTCDay()+6)%7
  const day=i=>new Date(noon+i*86400000).toISOString().slice(0,10)
  const signed=data.days.includes(data.today)
  let streak=0
  while(data.days.includes(day((signed?0:-1)-streak))) streak++
  const slides=[
    [13,'RUN THE CITY','今天，一起开练。','探索附近的运动场馆，给下一次训练留个位置。','探索团课','classes'],
    [4,'DIVE INTO BLUE','入水，换个节奏。','从水下呼吸开始，找到离你更近的泳道。','探索附近场馆','venues'],
    [8,'FIND YOUR CREW','出发，自有同路人。','晒出今天的训练，和同城伙伴约下一次出发。','进入运动圈','notes']]
  const [pic,tag,headline,desc,label,url]=slides[slide]
  return `<section class="hero">
   <div class="banner" style="--cover:url('/img/${pic}.jpg')"><div class="eyebrow">${tag}　/　SHANGHAI</div>
   <h1>${headline}</h1><p>${desc}</p>
   <a class="btn lime" href="#${url}">${label} ${icon('arrow')}</a>
   <div class="slides">${slides.map((s,i)=>`<button class="${slide===i?'on':''}" data-do="slide" data-id="${i}" aria-label="${s[2]}"></button>`).join('')}</div></div>
   <div class="check"><div class="row"><strong>运动签到</strong><small>${data.today.slice(5).replace('-',' / ')}</small></div>
   <div class="streak">连续签到<b>${streak}</b>天</div>
   <div class="week">${[...'一二三四五六日'].map((w,i)=>{
     const date=day(i-dow),done=data.days.includes(date)
     return `<span>${w}<i class="${i===dow?'today':''} ${done?'done':''}">${done?icon('check'):+date.slice(-2)}</i></span>`
   }).join('')}</div>
   <button class="btn" data-do="punch" ${signed?'disabled':''}>${icon(signed?'check':'cal')} ${signed?'今日已签到':'立即签到'}</button></div></section>`
}
const endTime=l=>l.starts+l.minutes*60000
const dayKey=l=>new Date(l.starts+8*3600000).toISOString().slice(0,10)
let selectedDay='',gap=15,speed=15
function conflict(l){
  return data.lessons.find(x=>{
    const b=booked(x.id)
    return x.id!==l.id && b && (b.state!=='HELD'||b.deadline>now()) &&
      (b.state!=='WAITING'||x.starts>now()) && x.starts<endTime(l) && l.starts<endTime(x)
  })
}
// Each origin venue has its own travel time and prefix optimum.
function bestPlan(courses,buffer,travel=()=>0){
  const history=new Map(),empty={minutes:0,count:0,ride:0}
  const better=(a,b)=>a.minutes!==b.minutes?a.minutes>b.minutes:
    a.ride!==b.ride?a.ride<b.ride:a.count<b.count
  let best=empty
  for(const l of [...courses].sort((a,b)=>endTime(a)-endTime(b)||a.id-b.id)){
    let current={minutes:l.minutes,count:1,ride:0,l,prev:empty}
    for(const [origin,rows] of history){
      const trip=travel(origin,l.venueId)
      const cutoff=l.starts-buffer-trip*60000
      let lo=0,hi=rows.length
      while(lo<hi){
        const m=(lo+hi)>>1
        if(rows[m].end<=cutoff)lo=m+1
        else hi=m
      }
      if(!lo)continue
      const prev=rows[lo-1].best
      const next={minutes:prev.minutes+l.minutes,count:prev.count+1,ride:prev.ride+trip,l,prev}
      if(better(next,current))current=next
    }
    const rows=history.get(l.venueId)||[]
    const prior=rows.at(-1)?.best||empty
    rows.push({end:endTime(l),best:better(current,prior)?current:prior})
    history.set(l.venueId,rows)
    if(better(current,best))best=current
  }
  const items=[]
  for(let p=best;p.count;p=p.prev)items.push(p.l)
  return {minutes:best.minutes,items:items.reverse()}
}
function travelMinutes(a,b){
  return a===b?0:Math.ceil(kmBetween(venue(a),venue(b))*60/speed)
}
function planner(){
  const days=[...new Set(data.lessons.filter(l=>l.starts>now()).map(dayKey))]
  if(!days.length)return ''
  if(!days.includes(selectedDay))selectedDay=days[0]
  const fixed=data.lessons.filter(l=>{
    const b=booked(l.id)
    return b && (b.state!=='HELD'||b.deadline>now()) && (b.state!=='WAITING'||l.starts>now())
  })
  const buffer=gap*60000
  const candidates=data.lessons.filter(l=>dayKey(l)===selectedDay && l.starts>now() && l.remaining>0 &&
    !booked(l.id) && fixed.every(x=>{
      const pause=buffer+travelMinutes(l.venueId,x.venueId)*60000
      return endTime(l)+pause<=x.starts || endTime(x)+pause<=l.starts
    }))
  const plan=bestPlan(candidates,buffer,travelMinutes)
  const route=[...plan.items,...fixed.filter(l=>dayKey(l)===selectedDay&&endTime(l)>now())].sort((a,b)=>a.starts-b.starts)
  return `<section class="planner"><div class="planHead"><div><span class="eyebrow">RALLY / DAY PLAN</span><h3>排一份运动日程</h3></div>
    <div class="choices"><select id="day" aria-label="训练日期">${days.map(d=>`<option value="${d}" ${d===selectedDay?'selected':''}>${d===data.today?'今天':d.slice(5).replace('-',' 月 ')+' 日'}</option>`).join('')}</select>
    <select id="gap" aria-label="课间预留时间">${[0,15,30,45,60].map(n=>`<option value="${n}" ${gap===n?'selected':''}>休息 ${n} 分钟</option>`).join('')}</select>
    <select id="speed" aria-label="转场方式">${[[5,'步行'],[15,'骑行'],[25,'乘车']].map(([v,label])=>`<option value="${v}" ${speed===v?'selected':''}>${label} · ${v} km/h</option>`).join('')}</select></div></div>
    <div class="stops">${route.map((l,i)=>`${i?`<small class="transfer">${icon('arrow')} ${l.venueId===route[i-1].venueId?'同馆':kmBetween(venue(route[i-1].venueId),venue(l.venueId)).toFixed(1)+' km · 约 '+travelMinutes(route[i-1].venueId,l.venueId)+' 分钟'}</small>`:''}<button data-do="detail" data-id="${l.id}">${img(l.photo)}<span><strong>${booked(l.id)?'已选 · ':''}${esc(l.title)}</strong><small>${time(l.starts).slice(-5)} · ${l.minutes} 分钟</small></span>${icon('arrow')}</button>`).join('')}</div>
    <p>${plan.minutes?'推荐 '+plan.items.length+' 节 · 共 '+plan.minutes+' 分钟。点击课程单独预约。':'当前没有合适的空位，试试其他日期或缩短间隔。'} 已避开预约和候补。转场按直线距离估算，另加休息时间，实际路况以导航为准。</p></section>`
}
function status(l,b){
  if(endTime(l)<=now()) return '已结束'
  if(l.starts<=now()) return '进行中'
  if(!b&&conflict(l))return '时间冲突'
  if(!b) return l.remaining?'剩 '+l.remaining+' 席':'已满员'
  if(b.state==='WAITING') return '候补第 '+b.position_no+' 位'
  if(b.state==='CONFIRMED') return '已确认'
  return `待确认 <span data-left="${b.deadline}"></span>`
}
function card(l){
  const v=venue(l.venueId),b=booked(l.id),blocked=l.starts<=now()||conflict(l)
  return `<div class="card" data-do="detail" data-id="${l.id}"><div class="photo">${img(l.photo)}<span class="badge">${esc(l.sport)} · ${l.minutes} 分钟</span></div>
   <div class="body"><h3>${esc(l.title)}</h3><div class="coach">${esc(l.coach)} 教练　·　${l.capacity} 人小班</div><p>${icon('time')} ${time(l.starts)}</p><p>${icon('pin')} ${esc(v.name)} · ${distance(v).toFixed(1)} km</p>
   <div class="row"><b class="${!b&&l.remaining<=2?'hot':''}">${status(l,b)}<span class="meter" style="--fill:${100*(1-l.remaining/l.capacity)}%"></span></b>${btn(b?'查看预约':blocked?'详情':l.remaining?'立即抢位':'加入候补','detail',l.id,l.remaining&&!b&&!blocked?'lime':'')}</div></div></div>`
}
function detail(id){
  const l=data.lessons.find(l=>l.id===id),v=venue(l.venueId),b=booked(id)
  let actions=''
  if(l.starts>now()){
    const overlap=conflict(l)
    if(!b&&overlap) actions=`<p class="clash">与「${esc(overlap.title)}」时段重叠，已有的预约或候补会占用这段时间。</p>`+btn('查看冲突课程','detail',overlap.id)
    else if(!b) actions=btn(l.remaining?'免费锁位 · 5 分钟内确认':'加入候补','reserve',id,'lime')
    else {
      if(b.state==='HELD') actions=btn('确认参加','confirm',b.id,'lime')
      actions+=btn(b.state==='WAITING'?'退出候补':'取消预约','cancel',b.id)
    }
  }
  openBox(`${img(l.photo)}<div class="body"><h2>${esc(l.title)}</h2><p>${icon('time')} ${time(l.starts)} · ${l.minutes} 分钟</p>
    <p>${icon('pin')} ${esc(v.name)} · ${esc(v.address)}</p><p>教练 ${esc(l.coach)}　小班 ${l.capacity} 人</p>
    <b>${status(l,b)}</b><p>${b?.state==='CONFIRMED'?'已为你保留名额，请提前 10 分钟到场。':'空位按候补顺序递补。锁位后请在 5 分钟内且开课前确认，逾期名额自动释放。'}</p>${actions}</div>`)
  tick()
}
function classes(home){
  const sports=['全部',...new Set(data.lessons.map(l=>l.sport))]
  const list=data.lessons.filter(l=>sport==='全部'||l.sport===sport)
  return (home?'':planner())+title(home?'限量团课':'团课抢位',home?more('classes'): '<small>上海 · 免费体验课</small>')+
   `<div class="tags">${sports.map(s=>`<button data-do="sport" class="${s===sport?'active':''}">${esc(s)}</button>`).join('')}</div>
   <div class="grid">${list.slice(0,home?4:undefined).map(card).join('')}</div>`
}
function venues(home){
  const list=[...data.venues].sort((a,b)=>distance(a)-distance(b)).filter(v=>home||distance(v)<=radius)
  return title('附近场馆',home?more('venues'):`<select id="radius" aria-label="搜索距离">${[1,3,5,10,25].map(n=>`<option value="${n}" ${radius===n?'selected':''}>${n} km 内</option>`).join('')}</select>`)+
    `<div class="grid">${list.slice(0,home?4:undefined).map(v=>`<div class="card" data-do="venue" data-id="${v.id}"><div class="photo">${img(v.photo)}<span class="badge">${distance(v).toFixed(1)} km</span></div>
    <div class="body"><h3>${esc(v.name)}</h3><p>${icon('pin')} ${esc(v.district)} · ${esc(v.address)}</p><div class="row"><small>${data.lessons.filter(l=>l.venueId===v.id).length} 节团课</small>${btn('查看排课','venue',v.id)}</div></div></div>`).join('')||blank('范围内没有场馆，请扩大距离或切换定位')}</div>`
}
function feed(){
  return '<section class="stream">'+title('运动圈',btn(icon('plus')+' 发布动态','new','','lime'))+
    `<div class="tags"><button data-do="all" class="${only?'':'active'}">广场</button><button data-do="only" class="${only?'active':''}">关注</button></div>`+
    (notes.map(n=>`<div class="post"><div class="row"><div class="author"><span class="avatar">${esc(n.nickname[0])}</span><div><b>${esc(n.nickname)}</b><br><small>${time(n.created)}</small></div></div>
    ${n.athlete_id===data.user?'我':btn(n.followed?'已关注':'+ 关注','follow',n.id,n.followed?'':'lime')}</div>
    <p>${esc(n.body)}</p>${img(n.photo)}<div class="row"><button class="${n.liked?'heart':''}" data-do="like" data-id="${n.id}">${icon('heart')} ${n.liked?'已赞':'点赞'} · ${n.cheers}</button></div></div>`).join('')||'<div class="blank">还没有动态，去广场关注运动伙伴吧。</div>')+
    (notes.length&&notes.length%10===0?btn('加载更多','next'):'')+'</section>'
}
function draw(){
  document.querySelectorAll('nav a').forEach(a=>a.classList.toggle('active',a.hash==='#'+tab))
  $('#profile').textContent=data.registered?data.name.slice(0,1):'登录'
  $('#city').innerHTML=icon('pin')+' '+['人民广场','徐汇滨江','陆家嘴','北外滩'][place]+icon('down')
  $('#mine').innerHTML=icon('cal')+' 我的预约'+(data.bookings.length?' · '+data.bookings.length:'')
  page.innerHTML=tab==='notes'?feed():tab==='classes'?classes(false):tab==='venues'?venues(false):
    tab==='mine'?title('我的预约',`<small>${esc(data.name)} · ${data.registered?"会员":"体验身份"}</small>`)+`<div class="grid">${data.lessons.filter(l=>booked(l.id)).sort((a,b)=>a.starts-b.starts).map(card).join('')||blank('还没有预约，选一节喜欢的团课吧。')}</div>`:
    hero()+classes(true)+venues(true)+title('运动圈',more('notes','去看动态'))+`<div class="grid">${notes.slice(0,4).map(n=>`<a href="#notes" class="card"><div class="photo">${img(n.photo)}</div><div class="body"><b>${esc(n.nickname)}</b><p>${esc(n.body.slice(0,42))}</p></div></a>`).join('')}</div>`
  tick()
}
async function load(){
  const seq=++rev
  const home=await api(`home?lng=${point[0]}&lat=${point[1]}`)
  const rows=['notes','home'].includes(tab)?await api('notes?only='+(tab==='notes'&&only)):[]
  if(seq!==rev)return
  data=home;offset=data.now-Date.now();notes=rows;draw();syncUpdates()
}
function tick(){
  document.querySelectorAll('[data-left]').forEach(el=>{
    let left=Math.max(0,Math.ceil((+el.dataset.left-now())/1000))
    el.textContent=Math.floor(left/60)+':'+String(left%60).padStart(2,'0')
  })
}
setInterval(tick,1000)
let stream,streamUser,refreshing=false
function syncUpdates(){
  if(!window.EventSource)return
  const uid=data.bookings.some(b=>b.state==='WAITING')?data.user:null
  if(uid===streamUser)return
  stream?.close()
  streamUser=uid
  if(!uid){stream=null;return}
  stream=new EventSource('/api/updates')
  stream.onopen=refreshBookings
  stream.addEventListener('promoted',refreshBookings)
}
async function refreshBookings(){
  if(!data||busy||refreshing||!data.bookings.length)return
  refreshing=true
  const before=data,seq=rev
  try{
    const rows=await api('bookings')
    if(before!==data||seq!==rev||busy||JSON.stringify(rows)===JSON.stringify(before.bookings))return
    const promoted=rows.find(b=>b.state==='HELD'&&booked(b.lesson_id)?.state==='WAITING')
    if(tab==='notes'){
      data.bookings=rows;draw();syncUpdates()
    }else{
      await load()
      if(modal.open&&modal.dataset.lesson)detail(+modal.dataset.lesson)
    }
    if(promoted)toast('候补成功！请在倒计时结束前到「我的预约」确认')
  }catch{toast('预约同步失败，稍后重试')}
  finally{refreshing=false}
}
document.onvisibilitychange=()=>{if(!document.hidden)refreshBookings()}
setInterval(()=>{
  if(!document.hidden&&data?.bookings.some(b=>b.state!=='CONFIRMED'))refreshBookings()
},15000)
setInterval(()=>{
  if(!document.hidden&&data?.bookings.some(b=>b.state==='HELD'&&b.deadline<=now()))refreshBookings()
},2000)
function route(){
  modal.close();sport='全部';only=false
  tab=location.hash.slice(1)||'home';window.scrollTo(0,0)
  load().catch(e=>{page.textContent=e.message})
}
window.onhashchange=route
document.onchange=e=>{
  if(e.target.id==='radius')radius=+e.target.value
  else if(e.target.id==='speed')speed=+e.target.value
  else if(e.target.id==='gap')gap=+e.target.value
  else if(e.target.id==='day')selectedDay=e.target.value
  else return
  draw()
  $('#'+e.target.id)?.focus()
}
modal.onclose=()=>{if(!modal.open)delete modal.dataset.lesson}
modal.onsubmit=async e=>{
  e.preventDefault()
  if(busy)return
  const form=e.target
  const values=Object.fromEntries(new FormData(form))
  busy=true
  try{
    await api('auth/'+('name' in values?'register':'login'),true,values)
    modal.close();await load();toast('欢迎，'+data.name)
  }catch(err){form.querySelector('[role=alert]').textContent=err.message}
  finally{busy=false}
}
document.onclick=async e=>{
  const el=e.target.closest('[data-do]')
  if(!el||busy)return
  const a=el.dataset.do,id=+el.dataset.id
  busy=true
  try{
    if(a==='slide'){slide=id;return draw()}
    if(a==='profile'||a==='register'||a==='login'){
      if(data.registered) return openBox(`<div class="body account"><div class="eyebrow">RALLY MEMBER</div><h2>${esc(data.name)}</h2><p>共 ${data.bookings.length} 个预约 · 近 31 天已签到 ${data.days.length} 天</p>${btn('退出登录','logout')}</div>`)
      const reg=a==='register'
      return openBox(`<form class="body account"><div class="eyebrow">RALLY SPORTS CLUB</div><h2>${reg?'创建运动账号':'欢迎回来'}</h2>
        <p>${reg?'注册后保留本次体验的预约和动态。':'使用手机号和密码登录，继续你的运动计划。'}</p>
        ${reg?'<input name="name" placeholder="昵称" aria-label="昵称" required maxlength="16">':''}
        <input name="phone" type="tel" placeholder="手机号" aria-label="手机号" required pattern="1[3-9][0-9]{9}" maxlength="11" autocomplete="username">
        <input type="password" name="password" required minlength="8" maxlength="64" placeholder="密码，至少 8 位" aria-label="密码" autocomplete="${reg?'new-password':'current-password'}">
        <small role="alert"></small><button type="submit" class="btn lime">${reg?'注册并登录':'登录'}</button>
        <button type="button" class="btn" data-do="${reg?'login':'register'}">${reg?'已有账号，去登录':'创建账号，保留体验数据'}</button>
        <p>仅作本地演示，手机号不发送短信，请使用测试号码。</p></form>`)
    }
    if(a==='logout'){await api('auth/logout',true,{});modal.close();await load();return toast('已退出登录')}
    if(a==='close')return modal.close()
    if(a==='sport'){sport=el.textContent;return draw()}
    if(a==='detail'){modal.dataset.lesson=id;return detail(id)}
    if(a==='venue'){
      const v=venue(id)
      return openBox(img(v.photo)+`<div class="body"><h2>${esc(v.name)}</h2><p>${esc(v.address)} · ${distance(v).toFixed(1)} km</p>${data.lessons.filter(l=>l.venueId===id).map(l=>btn(esc(l.title)+' · '+time(l.starts),'detail',l.id)).join('')}</div>`)
    }
    if(a==='locate')return openBox(`<div class="body"><h2>上海 · 选择出发点</h2><p>附近场馆按直线距离排序</p>${['人民广场','徐汇滨江','陆家嘴','北外滩'].map((s,i)=>btn(s,'point',i)).join('')}</div>`)
    if(a==='point'){place=id;point=[[121.4737,31.2304],[121.458,31.18],[121.51,31.24],[121.5,31.247]][id];modal.close();await load();return toast('出发点已切换至'+el.textContent)}
    if(a==='only'||a==='all'){only=a==='only';return await load()}
    if(a==='next'){
      const more=await api('notes?only='+only+'&before='+notes.at(-1).id)
      if(!more.length){el.remove();return toast('已经到底啦')}
      notes.push(...more);return draw()
    }
    if(a==='new'){
      photo=0
      return openBox(`<div class="body"><h2>发布动态</h2><textarea maxlength="360" rows="4" placeholder="记录训练，或约个运动搭子…" aria-label="动态内容"></textarea><p>选择运动配图</p><div class="pics">${Array.from({length:14},(_,i)=>`<button data-do="pic" data-id="${i}" aria-label="配图 ${i+1}" class="${i?'':'active'}">${img(i)}</button>`).join('')}</div>${btn('发布','publish','','lime')}</div>`)
    }
    if(a==='pic'){$('.pics .active').classList.remove('active');el.classList.add('active');photo=id;return}
    if(a==='publish'){
      const body=$('textarea').value.trim()
      if(!body){$('textarea').placeholder='请先写点内容';return $('textarea').focus()}
      await api('notes',true,{body,photo});only=false
    }
    if(a==='follow'||a==='like'){
      const n=notes.find(x=>x.id===id)
      const on=a==='follow'?!n.followed:!n.liked
      await api(a+'/'+(a==='follow'?n.athlete_id:id)+'?on='+on,true)
      if(a==='like'){n.liked=on;n.cheers+=on?1:-1}
      else {
        for(const row of notes) if(row.athlete_id===n.athlete_id) row.followed=on
        if(only&&!on) notes=notes.filter(row=>row.followed)
      }
      return draw()
    }
    if(a==='punch')await api('punch/0',true)
    if(a==='reserve'){
      try {
        const ticket=await api('reserve/'+id,true)
        if(ticket){
          toast(ticket.status==='RESERVED'?'已预扣名额，正在确认预约':'正在处理候补申请')
          let status='PENDING'
          for(let i=0;i<20 && status==='PENDING';i++){
            await new Promise(resolve=>setTimeout(resolve,Math.min(150+i*100,1000)))
            status=(await api('reserve/result/'+ticket.requestId)).status
          }
          if(status==='PENDING')throw Error('申请处理中，请稍后在我的预约查看')
          if(status!=='BOOKED')throw Error(status==='CLOSED'?'课程已开始':'与已有课程时间冲突')
        }
      }
      catch(err){await load();throw err}
    }
    if(a==='cancel'||a==='confirm')await api('bookings/'+id+'/'+a,true)
    modal.close()
    await load()
    if(a==='reserve'){modal.dataset.lesson=id;return detail(id)}
    const success=data.bookings.some(b=>b.id===id&&b.state==='CONFIRMED')
    toast(({confirm:success?'预约已确认':'名额已过期，请重新预约',cancel:'预约已取消',punch:'今天也动起来了！',publish:'动态已发布'})[a])
  }catch(err){modal.close();toast(err.message)}
  finally{busy=false}
}
route()
