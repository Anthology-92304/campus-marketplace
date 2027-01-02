<script setup lang="ts">
import { reactive, ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { request, upload } from '../../api'

const me = ref<any>()
const devices = ref<any[]>([])
const notice = ref('')
const page = ref('登录')
const loading = ref(false)
const agreed = ref(false)
const photo = ref('')
const share = ref(false)
const review = ref('')
const form = reactive<Record<string,string>>({})
const names: Record<string,string> = {
  UNVERIFIED:'未认证', PENDING:'审核中', APPROVED:'已认证', REJECTED:'审核未通过',
  BUY:'购买', SELL:'出售', GIFT:'赠送', MESSAGE:'私信', RECYCLE:'回收', REVIEW:'评价'
}

function open(tab:string) {
  page.value = tab
  notice.value = ''
  photo.value = ''
  agreed.value = false
  for (const k of Object.keys(form)) delete form[k]
  if (me.value) {
    Object.assign(form, { nickname:me.value.nickname, bio:me.value.bio, account:me.value.account })
    share.value = !!me.value.share_contact
  }
}

function clearSession() {
  uni.removeStorageSync('accessToken')
  me.value = null
  devices.value = []
  open('登录')
}

async function run(task:()=>Promise<unknown>) {
  if (loading.value) return
  loading.value = true
  try { await task() }
  catch (e) {
    if (me.value && !uni.getStorageSync('accessToken')) clearSession()
    notice.value = (e as Error).message
  } finally { loading.value = false }
}

async function refresh() {
  me.value = await request('/me')
  open('个人资料')
  if (me.value.campus === 'REJECTED') {
    review.value = (await request('/me/campus-verifications/latest')).reason
  }
}

onShow(() => {
  // Selecting an image also triggers onShow. Preserve the active form.
  if (!uni.getStorageSync('accessToken')) {
    if (me.value) clearSession()
  } else if (!me.value || me.value.moderator) run(refresh)
})

function send(purpose:string) {
  run(async () => {
    const account = ['NEW','RECOVER'].includes(purpose) ? form.newContact : form.account
    const reply = await request('/auth/codes','POST',{ account,purpose })
    const old = purpose === 'OLD'
    form[old?'oldChallengeId':'challengeId'] = reply.challengeId
    form[old?'oldCode':'code'] = reply.localCode || ''
    notice.value = reply.localCode ? '本机演示验证码 ' + reply.localCode : '验证码已发送，5 分钟内有效'
  })
}

function privacyChanged(event: any) {
  share.value = event.detail.value
}

function choose() {
  uni.chooseImage({ count:1, success:res => { photo.value = res.tempFilePaths[0] } })
}

async function submit() {
  switch (page.value) {
    case '登录': {
      const data = await request('/auth/login','POST',{account:form.account,password:form.password,device:uni.getSystemInfoSync().platform})
      uni.setStorageSync('accessToken', data.accessToken)
      return refresh()
    }
    case '注册':
      await request('/auth/register','POST',{...form,acceptedTerms:String(agreed.value)})
      open('登录')
      notice.value = '注册成功，请登录'
      return
    case '找回密码':
      await request('/auth/password-resets','POST',form)
      break
    case '人工申诉': {
      if (!photo.value) throw new Error('请选择证明材料')
      const result = await upload('/auth/recoveries',photo.value,form)
      uni.setStorageSync('userRecovery',{...result,newContact:form.newContact})
      open('申诉进度')
      notice.value = '已提交，审核通过后可更换登录账号'
      return
    }
    case '申诉进度': {
      const record = uni.getStorageSync('userRecovery')
      if (!record) throw new Error('本设备没有申诉凭证')
      const path = '/auth/recoveries/' + record.applicationId
      const headers = { 'X-Recovery-Ticket':record.ticket }
      const status = await request(path,'GET',undefined,headers)
      if (status.status !== 'APPROVED') {
        notice.value = status.reason || '等待平台审核'
        return
      }
      if (!form.code || !form.newPassword) {
        form.newContact = record.newContact
        notice.value = '审核通过，请重新验证新账号并设置新密码'
        return
      }
      await request(path+'/complete','POST',form,headers)
      uni.removeStorageSync('userRecovery')
      break
    }
    case '个人资料':
      await request('/me/profile','PUT',{nickname:form.nickname,bio:form.bio || '',avatarId:form.avatarId || me.value.avatar,shareContact:String(share.value)})
      await refresh()
      notice.value = '资料已保存'
      return
    case '校园认证':
      if (!photo.value) throw new Error('请选择证明材料')
      await upload('/me/campus-verifications',photo.value,{realName:form.realName,studentId:form.studentId})
      await refresh()
      notice.value = '材料已提交，请等待审核'
      return
    case '修改密码':
      await request('/me/password','PUT',form)
      break
    case '更换账号':
      await request('/me/contact','PUT',form)
      break
    case '注销账号':
      if (!agreed.value) throw new Error('请先确认注销')
      await request('/me/closure','POST',{...form,confirmed:'true'})
      break
  }
  clearSession()
  notice.value = '操作成功，请重新登录'
}

function trade() {
  uni.navigateTo({url:'/pages/trade/index'})
}

function gifts() {
  uni.switchTab({url:'/pages/gift/index'})
}

function recycle() {
  uni.navigateTo({url:'/pages/recycle/index'})
}

function manage() {
  uni.navigateTo({url:'/pages/admin/index'})
}

function sessions() {
  run(async () => {
    devices.value = await request('/auth/sessions')
    open('登录设备')
  })
}

function logout(id:string,current:boolean) {
  run(async () => {
    await request('/auth/sessions/'+id,'DELETE')
    if (current) clearSession()
    else devices.value = await request('/auth/sessions')
  })
}
</script>

<template>
  <view class="wrap">
    <view class="heading">{{me ? me.nickname : '校园互助'}}</view>
    <view v-if="me" class="summary">
      <view>账号 {{me.id}} · {{names[me.campus]}}</view>
      <view v-if="me.campus==='REJECTED'">退回原因：{{review}}</view>
      <view class="entry">
        <button size="mini" @click="trade">二手交易</button>
        <button size="mini" @click="gifts">免费赠送</button>
        <button size="mini" @click="recycle">校园回收</button>
      </view>
      <button v-if="me.moderator" class="submit" @click="manage">进入用户管理</button>
      <view v-for="action in me.permissions" :key="action" class="tag">{{names[action]}}</view>
      <view v-for="point in me.pointIds" :key="point">回收服务点 {{point}}</view>
      <view v-for="r in me.restrictions" :key="r.id">{{names[r.scope]}}受限 · {{r.reason}}</view>
      <button size="mini" @click="run(refresh)">刷新状态</button>
    </view>
    <view class="tabs" v-if="!me">
      <text v-for="item in ['登录','注册','找回密码','人工申诉','申诉进度']" :key="item"
        :class="{active:page===item}" @click="open(item)">{{item}}</text>
    </view>
    <view class="tabs" v-else>
      <text v-for="item in ['个人资料','校园认证','修改密码','更换账号','注销账号']" :key="item"
        :class="{active:page===item}" @click="open(item)">{{item}}</text>
      <text @click="sessions">登录设备</text>
      <text @click="logout('current',true)">退出登录</text>
    </view>
    <view class="card">
      <view class="title">{{page}}</view>
      <input v-if="!me && page!=='申诉进度'" v-model="form.account" placeholder="手机号或邮箱" />
      <input v-if="page==='登录'||page==='注册'||page==='注销账号'" v-model="form.password" password placeholder="密码，至少 8 个字符" />
      <template v-if="page==='个人资料'||page==='注册'">
        <input v-model="form.nickname" maxlength="32" placeholder="昵称" />
        <template v-if="me">
          <view class="tabs">
            <text v-for="face in ['🐱','🐶','🐼','🐰']" :key="face"
              :class="{active:(form.avatarId||me.avatar)===String(face.codePointAt(0))}"
              @click="form.avatarId=String(face.codePointAt(0))">{{face}}</text>
          </view>
          <textarea v-model="form.bio" maxlength="200" placeholder="个人简介" />
          <switch :checked="share" @change="privacyChanged" />向登录用户公开手机号或邮箱
        </template>
      </template>
      <template v-if="page==='校园认证'||page==='人工申诉'">
        <view class="hint">仅审核人员查看材料，请遮挡无关信息。</view>
        <input v-model="form.realName" placeholder="真实姓名" />
        <input v-model="form.studentId" placeholder="学号" />
        <button @click="choose">{{photo?'已选择，重新上传':'选择校园证件照片（PNG/JPG ≤ 2 MB）'}}</button>
      </template>
      <template v-if="page==='更换账号'">
        <button @click="send('OLD')">验证 {{me.account}}</button>
        <input v-model="form.oldCode" placeholder="原账号验证码" />
      </template>
      <input v-if="page==='更换账号'||page==='人工申诉'" v-model="form.newContact" placeholder="新手机号或邮箱" />
      <input v-if="page==='修改密码'" v-model="form.oldPassword" password placeholder="原密码" />
      <input v-if="['找回密码','修改密码','申诉进度'].includes(page)" v-model="form.newPassword" password placeholder="新密码，至少 8 个字符" />
      <template v-if="['注册','找回密码','更换账号','注销账号','人工申诉'].includes(page) || (page==='申诉进度' && form.newContact)">
        <button @click="send(({注册:'REGISTER',找回密码:'RESET',更换账号:'NEW',注销账号:'CLOSE'} as Record<string,string>)[page] || 'RECOVER')">获取验证码</button>
        <input v-model="form.code" type="number" maxlength="6" placeholder="六位验证码" />
      </template>
      <template v-if="page==='注册'||page==='注销账号'">
        <view class="hint">{{page==='注册'?'用户协议：仅使用本人信息注册，遵守校园交易规则，禁止冒用身份和发布违规内容。':'注销后账号将永久停用，清除个人资料，保留学号绑定与审计记录。'}}</view>
        <view @click="agreed=!agreed"><checkbox :checked="agreed" />{{page==='注册'?'已阅读并同意用户协议':'确认永久注销'}}</view>
      </template>
      <view v-for="d in devices" v-if="page==='登录设备'" :key="d.id">
        {{d.device}} · {{d.is_current?'本机':'其他设备'}}
        <button size="mini" @click="logout(d.id,!!d.is_current)">退出该设备</button>
      </view>
      <view class="notice" v-if="notice">{{notice}}</view>
      <button class="submit" :loading="loading" :disabled="loading" v-if="page!=='登录设备'" @click="run(submit)">
        {{page==='个人资料'?'保存资料':page==='申诉进度'?'查询进度 / 完成申诉':page}}
      </button>
    </view>
  </view>
</template>

<style scoped>
.entry { display:flex; gap:18rpx; margin:18rpx 0; }
.entry button { flex:1; padding:16rpx 8rpx; background:#145949; color:white; border-radius:40rpx; }
.wrap { max-width: 600px; margin: auto; padding: 52rpx 34rpx; }
.heading { font-size: 54rpx; font-weight: bold; }
.summary,.hint { line-height: 1.7; font-size: 26rpx; color: #50675e; margin: 24rpx 0; }
.tabs { display: flex; gap: 16rpx; flex-wrap: wrap; margin: 32rpx 0; }
.tabs text,.tag { display: inline-block; padding: 12rpx 20rpx; font-size: 26rpx; border-radius: 50rpx; background: #e6ebe5; }
.tag { margin: 12rpx 10rpx 12rpx 0; }
.tabs .active,.submit { background: #145949; color: white; }
.card { padding: 36rpx; background: white; border-radius: 30rpx; }
.title { font-size: 36rpx; font-weight: 600; }
input,textarea { width: auto; padding: 22rpx; background: #f5f7f4; border-radius: 14rpx; margin: 22rpx 0; }
textarea { height: 150rpx; }
button { margin: 22rpx 0; font-size: 28rpx; }
.notice { color: #a3481a; margin: 28rpx 0; }
</style>
