<script setup lang="ts">
import { computed, ref } from 'vue'
import { onHide, onShow } from '@dcloudio/uni-app'
import { request } from '../../api'

const tabs = [
  {id:'campus-verifications',name:'校园认证'},
  {id:'recoveries',name:'账号申诉'},
  {id:'users',name:'用户管理'},
  {id:'roles',name:'功能权限'},
  {id:'points',name:'回收点授权'}
]
const labels:Record<string,string> = {
  BUY:'购买', SELL:'出售', GIFT:'赠送', RECYCLE:'回收', MESSAGE:'私信', REVIEW:'评价'
}
const codes = Object.keys(labels)
const roles:Record<string,string> = { ADMIN:'管理员', USER:'普通用户', RECYCLE_STAFF:'回收工作人员' }
const tab = ref(tabs[0].id)
const records = ref<any[]>([])
const selected = ref<any>(null)
const photo = ref('')
const actions = ref<string[]>([])
const point = ref('')
const staff = ref('')
const scope = ref('SELL')
const days = ref('0')
const note = ref('')
const notice = ref('')
const loading = ref(false)
const permitted = ref(false)
const isStaff = computed(()=>selected.value?.roles?.includes('RECYCLE_STAFF'))
let generation = 0

function clearDetail() {
  selected.value = null
  photo.value = ''
  note.value = ''
  days.value = '0'
}

function lock() {
  generation++
  permitted.value = false
  clearDetail()
  records.value = []
}

async function run(task:()=>Promise<unknown>) {
  if (loading.value) return
  loading.value = true
  notice.value = ''
  try { await task() }
  catch (error) {
    notice.value = (error as Error).message
    if (!uni.getStorageSync('accessToken')) lock()
  } finally { loading.value = false }
}

function confirm(content:string) {
  return new Promise<boolean>(resolve => uni.showModal({
    title:'确认操作',content,
    success:res=>resolve(res.confirm),
    fail:()=>resolve(false)
  }))
}

function reason() {
  if (!note.value.trim()) throw new Error('请先填写处理原因')
  return note.value.trim()
}

function grants() {
  if (!/^[1-9][0-9]{0,17}$/.test(point.value)) throw new Error('请输入有效服务点编号')
  return '/admin/recycle-service-points/'+point.value+'/staff-grants'
}

async function list(key:string, cursor = 0) {
  const revision = generation
  tab.value = key
  clearDetail()
  if (!cursor) records.value = []
  if (key === 'roles') {
    actions.value = (await request('/admin/roles')).USER
    return
  }
  if (key === 'points' && !point.value) return
  const path = key==='points' ? grants() : '/admin/'+key+(key==='users'?'?after='+cursor:'')
  const rows = await request(path)
  if (revision===generation) records.value = cursor ? records.value.concat(rows) : rows
}

onShow(() => {
  run(async () => {
    const me = await request('/me')
    if (!me.moderator) throw new Error('需要管理员权限')
    permitted.value = true
    await list(tab.value)
  })
})
onHide(lock)

async function view(id:number) {
  const revision = generation
  const data = await request('/admin/'+tab.value+'/'+id)
  if (generation!==revision) return
  clearDetail()
  if (data.evidence) {
    const mime = data.evidence.startsWith('iVBOR') ? 'png' : 'jpeg'
    photo.value = 'data:image/'+mime+';base64,'+data.evidence
    delete data.evidence
  }
  selected.value = data
  uni.pageScrollTo({scrollTop:0,duration:0})
}

function decide(decision:string) {
  run(async () => {
    const approved=decision==='APPROVED'
    const message=approved?'确认材料与申请人信息一致，通过此申请？':'确认退回并向申请人显示原因？'
    const reasonText=approved?'':reason()
    if (!await confirm(message)) return
    const path='/admin/'+tab.value+'/'+selected.value.id+'/decision'
    await request(path,'POST',{decision,reason:reasonText})
    await list(tab.value)
    notice.value='审核结果已保存'
  })
}

function changeRole(role:string) {
  run(async () => {
    const id=selected.value.id
    if (!await confirm('将用户 '+id+' 调整为'+roles[role]+'，该用户需要重新登录。')) return
    await request('/admin/users/'+id+'/roles','PUT',{roleIds:[role]})
    await view(id)
  })
}

function restrict(kind:string) {
  run(async () => {
    const id=selected.value.id
    const reasonText=reason()
    const action=kind==='FREEZE'?'冻结账号':'限制'+labels[scope.value]
    if (!await confirm('用户 '+id+' · '+action+'，期限为'+(Number(days.value)?days.value+'天':'长期')+'。')) return
    await request('/admin/users/'+id+'/restrictions','POST',{kind,scope:scope.value,days:days.value,reason:reasonText})
    await view(id)
  })
}

function release(id:number) {
  run(async () => {
    const reasonText=reason()
    if (!await confirm('确认解除限制 #'+id+'？')) return
    await request('/admin/restrictions/'+id+'/release','POST',{reason:reasonText})
    await view(selected.value.id)
  })
}

function toggle(code:string) {
  const current=actions.value
  actions.value=current.includes(code)?current.filter(item=>item!==code):current.concat(code)
}

function configure() {
  run(async () => {
    if (!await confirm('变更会影响全部普通用户，确认保存？')) return
    actions.value=await request('/admin/roles/USER/permissions','PUT',{permissionIds:actions.value})
    notice.value='角色权限已更新'
  })
}

function grant(id?:number) {
  run(async () => {
    const path=grants()
    if (id) {
      const reasonText=reason()
      if (!await confirm('确认撤销授权 #'+id+'？')) return
      await request(path+'/'+id+'/revoke','POST',{reason:reasonText})
    } else {
      if (!/^[1-9][0-9]{0,17}$/.test(staff.value)) throw new Error('请输入工作人员编号')
      if (!await confirm('授权用户 '+staff.value+' 管理服务点 '+point.value+' 的回收任务？')) return
      await request(path,'POST',{staffUserId:staff.value})
    }
    staff.value=''
    await list('points')
    notice.value=id?'已撤销授权':'授权已生效'
  })
}

function changeScope(event:any) { scope.value=codes[Number(event.detail.value)] }
function more() { run(()=>list('users',records.value[records.value.length-1].id)) }
function resetPoint() { records.value=[]; note.value='' }
</script>

<template>
  <view class="wrap">
    <view v-if="notice" class="notice">{{notice}}</view>
    <view v-if="loading" class="muted">正在处理…</view>
    <template v-if="permitted">
      <view v-if="!selected" class="tabs">
        <text v-for="item in tabs" :key="item.id" :class="{chosen:tab===item.id}" @click="run(()=>list(item.id))">{{item.name}}</text>
      </view>
      <view v-if="selected" class="card">
        <button size="mini" @click="clearDetail">返回列表</button>
        <template v-if="tab==='users'">
          <view class="title">{{selected.nickname}} · #{{selected.id}}</view>
          <text class="badge" v-for="r in selected.roles" :key="r">{{roles[r]}}</text>
          <view v-if="selected.closed">账号已注销</view>
          <template v-else>
            <button v-if="selected.moderator || isStaff" @click="changeRole('USER')">转为普通用户</button>
            <view v-else>
              <button @click="changeRole('RECYCLE_STAFF')">设为回收工作人员</button>
              <button @click="changeRole('ADMIN')">设为管理员</button>
            </view>
            <view class="title">账号与功能限制</view>
            <picker :range="Object.values(labels)" @change="changeScope">
              <view class="field">限制功能 · {{labels[scope]}} ▾</view>
            </picker>
            <view class="muted">限制天数，填 0 表示长期</view>
            <input v-model="days" type="number" maxlength="3" placeholder="0 到 999 天"/>
            <textarea v-model="note" maxlength="300" placeholder="填写限制、冻结或解除原因"/>
            <button class="primary" @click="restrict('LIMIT')">限制所选功能</button>
            <button class="danger" @click="restrict('FREEZE')">冻结账号</button>
            <view v-for="r in selected.restrictions" :key="r.id" class="row">
              <view>#{{r.id}} · {{labels[r.scope] || '全账号'}} · {{r.reason}}</view>
              <view class="muted">{{r.expires || '长期'}}</view>
              <button v-if="!r.released_at" size="mini" @click="release(r.id)">解除限制</button>
              <text v-else>已解除</text>
            </view>
          </template>
        </template>
        <template v-else>
          <view class="title">{{selected.real_name}} · {{selected.student_id}}</view>
          <view v-if="selected.new_contact">原认证姓名 {{selected.boundName}} · 新账号 {{selected.new_contact}}</view>
          <image class="proof" mode="widthFix" :src="photo" @error="notice='材料无法显示，请退回并要求重新上传'"/>
          <textarea v-model="note" maxlength="300" placeholder="退回时请填写原因，申请人可见"/>
          <button class="primary" @click="decide('APPROVED')">审核通过</button>
          <button @click="decide('REJECTED')">退回申请</button>
        </template>
      </view>
      <view v-else-if="tab==='roles'" class="card">
        <view class="title">普通用户权限</view>
        <view class="muted">校园认证通过后生效。个人限制优先。</view>
        <view v-for="code in codes" :key="code" class="row" @click="toggle(code)">
          <checkbox :checked="actions.includes(code)" color="#145949"/>{{labels[code]}}
        </view>
        <button class="primary" @click="configure">保存权限</button>
      </view>
      <view v-else-if="tab==='points'" class="card">
        <input v-model="point" type="number" placeholder="回收服务点编号" @input="resetPoint"/>
        <button @click="run(()=>list('points'))">查询授权记录</button>
        <input v-model="staff" type="number" placeholder="回收工作人员用户编号"/>
        <button class="primary" @click="grant()">添加授权</button>
        <textarea v-if="records.length" v-model="note" maxlength="300" placeholder="撤销授权时填写原因"/>
        <view v-for="g in records" :key="g.grantId" class="row">
          <view>授权 #{{g.grantId}} · {{g.staffLabel}}</view>
          <button v-if="g.status==='ACTIVE'" size="mini" @click="grant(g.grantId)">撤销</button>
          <text v-else>已撤销</text>
        </view>
      </view>
      <view v-else class="card">
        <view class="muted">{{tab==='users'?'用户列表':'待审核申请'}} · {{records.length}} 条</view>
        <view v-for="row in records" :key="row.id" class="row" @click="run(()=>view(row.id))">
          <view v-if="tab==='users'">#{{row.id}} · {{row.nickname}} {{row.closed?'（已注销）':''}}</view>
          <view v-else>申请 #{{row.id}} · 用户 {{row.user_id}}</view>
          <view class="muted">{{tab==='users'?'查看角色与账号限制':'查看材料并审核'}} ›</view>
        </view>
        <button v-if="tab==='users' && records.length && records.length%100===0" @click="more">加载更多</button>
        <button @click="run(()=>list(tab))">刷新列表</button>
      </view>
    </template>
  </view>
</template>

<style scoped>
.wrap { padding:32rpx; color:#18372f; }
.tabs { display:flex; flex-wrap:wrap; gap:16rpx; margin:20rpx 0 32rpx; }
.tabs text,.badge { display:inline-block; padding:14rpx 22rpx; border-radius:40rpx; font-size:27rpx; background:#e2ebe4; }
.tabs .chosen,.primary { background:#145949; color:white; }
.badge { margin-right:10rpx; }
.card { background:white; border-radius:28rpx; padding:32rpx; }
.title { font-weight:bold; font-size:36rpx; margin:28rpx 0; }
.muted { color:#4d6b62; font-size:26rpx; margin:12rpx 0; }
.notice,.danger { color:#a43819; margin:20rpx 0; }
.row { padding:26rpx 0; border-bottom:1px solid #e5ebe6; }
input,textarea,.field { width:auto; padding:22rpx; margin:22rpx 0; background:#f4f6f2; border-radius:14rpx; }
textarea { height:120rpx; }
button { margin:22rpx 0; font-size:28rpx; }
.proof { width:100%; margin:24rpx 0; }
</style>
