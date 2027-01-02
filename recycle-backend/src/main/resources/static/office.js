'use strict'
const $ = id => document.getElementById(id)
const states = ['待受理','已预约','回收中','待用户确认','已完成']
let token = '', state = states[0], page = 1, selected, categories = [], revision = 0
const pending = new Map()

function element(tag, text, cls) {
  const node = document.createElement(tag)
  if (text !== undefined) node.textContent = text
  if (cls) node.className = cls
  return node
}
function button(text, fn, cls) {
  const node = element('button', text, cls)
  node.type = 'button'
  node.onclick = fn
  return node
}
function message(text = '', error = false) {
  $('message').textContent = text
  $('message').className = error ? 'error' : ''
}
function reset() {
  token = ''
  revision++
  pending.clear()
  selected = null
  for (const id of ['operator','jobs','detail','point','loginError']) $(id).replaceChildren()
  $('welcome').hidden = false
  $('desk').hidden = true
  message()
}
async function request(path, body, method = body ? 'POST' : 'GET') {
  const headers = {}
  if (token) headers.Authorization = 'Bearer ' + token
  const data = body && JSON.stringify(body)
  const operation = path + data
  if (data) headers['Content-Type'] = 'application/json'
  if (path.startsWith('/recycle/') && data) {
    if (!pending.has(operation)) pending.set(operation, crypto.randomUUID())
    headers['Idempotency-Key'] = pending.get(operation)
  }
  const res = await fetch('/api/v1'+path, {method, headers, body:data, cache:'no-store'})
  const value = await res.json()
  pending.delete(operation)
  if (res.status === 401) {
    reset()
    $('loginError').textContent = value.msg
  }
  if (!res.ok) throw new Error(value.msg || '请求未成功，请刷新后重试')
  return value.data
}

$('login').onsubmit = async event => {
  event.preventDefault()
  const form = event.currentTarget
  const submit = form.querySelector('button')
  submit.disabled = true
  $('loginError').textContent = ''
  try {
    const login = await request('/workbench/login', Object.fromEntries(new FormData(form)))
    form.reset()
    token = login.accessToken
    const me = await request('/workbench/me')
    const points = (await request('/recycle/points')).filter(p=>me.points.includes(p.servicePointId))
    if (!points.length) throw new Error('该账号没有可办理的回收点，请联系点位负责人。')
    categories = await request('/recycle/categories')
    for (const p of points) $('point').add(new Option(p.name, p.servicePointId))
    $('operator').textContent = me.nickname
    $('welcome').hidden = true
    $('desk').hidden = false
    await load(states[0])
  } catch (e) {
    if (token) await request('/workbench/session',undefined,'DELETE').catch(()=>{})
    reset()
    $('loginError').textContent = e.message
  } finally {
    submit.disabled = false
  }
}
$('logout').onclick = async () => {
  try { await request('/workbench/session',undefined,'DELETE'); reset() }
  catch(e) { reset(); $('loginError').textContent = '本页已退出，请在用户中心核对设备会话。' }
}
$('refresh').onclick = () => load(state, page)
$('point').onchange = () => load(state)
$('prev').onclick = () => load(state, page-1)
$('next').onclick = () => load(state, page+1)

async function load(next, number=1) {
  const current = ++revision
  state = next
  page = number
  selected = null
  message()
  $('title').textContent = state
  $('filters').replaceChildren(...states.map(s=>button(s,()=>load(s),state===s?'active':'')))
  $('jobs').replaceChildren(element('p','正在读取申请…','empty'))
  $('detail').replaceChildren()
  $('pagination').hidden = true
  try {
    const params = new URLSearchParams({servicePointId:$('point').value, status:state, page, size:8})
    const jobs = await request('/recycle/tasks?'+params)
    if (revision !== current) return
    if (!jobs.length && page>1) return load(state, page-1)
    $('jobs').replaceChildren()
    if (!jobs.length) {
      $('jobs').append(element('p','暂无'+state+'的申请','empty'))
      $('detail').append(element('p','选择一份申请，查看交接安排和办理记录。','empty'))
      return
    }
    for (const j of jobs) {
      const node = button('',()=>show(j,node),'job')
      node.append(element('b',j.itemName),element('span','R'+j.applicationId+' · '+j.quantity+j.unit),
        element('small',(j.date||j.preferredDate)+'  '+(j.scheduledLabel||j.preferredTime)))
      $('jobs').append(node)
    }
    $('pagination').hidden = page===1 && jobs.length<8
    $('page').textContent = '第 '+page+' 页'
    $('prev').disabled = page===1
    $('next').disabled = jobs.length<8
    show(jobs[0],$('jobs').firstChild)
  } catch(e) {
    if (current===revision) {
      $('jobs').replaceChildren(element('p','未能加载申请','empty'))
      message(e.message,true)
    }
  }
}

function field(parent,title,tag='input',attrs={}) {
  const label=element('label',title)
  const input=Object.assign(element(tag),attrs)
  label.append(input)
  parent.append(label)
  return input
}
function show(job, row) {
  selected=job
  document.querySelectorAll('.job').forEach(node=>node.classList.toggle('active',node===row))
  const header=element('div',undefined,'row')
  header.append(element('h2',job.itemName),element('span',job.status,'badge'))
  const info=element('dl')
  const add=(name,value)=>info.append(element('dt',name),element('dd',value))
  add('申请编号','R'+job.applicationId)
  add('申报物品',job.categoryName+' · '+job.quantity+job.unit)
  add('交接地点',job.location)
  add('期望时段',job.preferredDate+'  '+job.preferredTime)
  if(job.description) add('申请说明',job.description)
  if(job.date) add('确认预约',job.date+'  '+job.scheduledLabel)
  if(job.recordId) add('实收记录',job.actualCategoryName+' · '+job.actualQuantity+job.actualUnit)
  const action=element('section',undefined,'action')
  const buttons=element('div',undefined,'buttons')
  $('detail').replaceChildren(header,info,action)
  let busy=false
  async function save(path,body,notice) {
    if (busy || selected!==job) return
    busy=true
    action.inert=true
    message()
    try {
      await request('/recycle/applications/'+job.applicationId+'/'+path,body)
      if (selected===job) {
        await load(state,page)
        if (!$('message').textContent && token) message(notice)
      }
    } catch(e) {
      if (selected===job) message(e.message,true)
    } finally { busy=false; action.inert=false }
  }
  if(job.status==='待受理') {
    action.append(element('h2','确认预约'))
    const date=field(action,'交接日期','input',{type:'date',value:job.preferredDate})
    const slot=field(action,'可约时段','select')
    const reason=field(action,'拒绝原因（仅拒绝时填写）','textarea',{rows:2,maxLength:500,placeholder:'请向申请人说明原因'})
    const accept=button('受理并确认预约',()=>save('decision',{decision:'受理',date:date.value,
      slotId:Number(slot.value),location:job.location},'已受理，可在“已预约”中查看。'),'primary')
    const slots=async()=>{
      const day=date.value
      accept.disabled=true
      slot.replaceChildren()
      if(!day) return
      try {
        const data=await request('/recycle/points/'+job.servicePointId+'/slots?categoryId='+job.categoryId+'&date='+day)
        if (day!==date.value || selected!==job) return
        const full=day===job.preferredDate && !data.slots.some(s=>s.slotId===job.preferredSlot && s.remaining)
        slot.add(new Option(full?'期望时段已满或已过期，请另选时段':'请选择时段',''))
        for(const s of data.slots) {
          const opt=new Option(s.start.slice(0,5)+'–'+s.end.slice(0,5)+' · 余 '+s.remaining,s.slotId)
          opt.disabled=!s.remaining
          slot.add(opt)
          if(s.slotId===job.preferredSlot && s.remaining && day===job.preferredDate) slot.value=String(s.slotId)
        }
        accept.disabled=!slot.value
      } catch(e){ if(selected===job) message(e.message,true) }
    }
    slot.onchange=()=>{ accept.disabled=!slot.value }
    date.onchange=slots
    slots()
    buttons.append(button('拒绝申请',()=>{
      if(!reason.value.trim()){ reason.focus(); message('拒绝前请填写原因。',true); return }
      if(confirm('确认拒绝这份申请？')) save('decision',{decision:'拒绝',note:reason.value.trim()},'已拒绝，原因已保存。')
    },'reject'),accept)
  } else if(job.status==='已预约' || job.status==='回收中') {
    const record=data=>save('records',{appointmentId:job.appointmentId,...data},
      data.recordType==='实际交接'?'实收已保存，等待申请人确认。':'办理记录已保存。')
    if(job.status==='已预约') {
      action.append(element('p','请核对预约和现场物品后开始交接。','muted'))
      buttons.append(button('开始交接',()=>record({recordType:'进度',note:'开始交接'}),'primary'))
    } else {
      action.append(element('h2','登记实收'))
      const type=field(action,'实际分类','select')
      for(const c of categories) type.add(new Option(c.name+'（'+c.unit+'）',c.categoryId))
      type.value=String(job.categoryId)
      const qty=field(action,'实收数量','input',{type:'number',min:1,max:9999,value:job.quantity})
      let handoverTime
      type.onchange=qty.oninput=()=>{ handoverTime=undefined }
      buttons.append(button('保存实收',()=>{
        if(!qty.value || !qty.checkValidity()){message('请填写 1 至 9999 的整数。',true);return}
        const cat=categories.find(c=>String(c.categoryId)===type.value)
        if(confirm('确认实际接收 '+cat.name+' '+qty.value+cat.unit+'？')) record({recordType:'实际交接',
          actualCategoryId:cat.categoryId,actualQuantity:Number(qty.value),actualUnit:cat.unit,actualHandoverTime:handoverTime??=new Date().toISOString()})
      },'primary'))
    }
  } else {
    action.append(element('p',job.status==='已完成'?'申请人已确认完成。':'等待申请人核对实收，工作人员不能代为确认。','muted'))
  }
  action.append(buttons)
}
