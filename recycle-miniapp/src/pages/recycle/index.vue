<script setup lang="ts">
import { ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { request } from './api'

interface Category { categoryId:number; name:string; unit:string; requirements:string }
interface Point { servicePointId:number; name:string; location:string }
interface Slot { slotId:number; start:string; end:string; remaining:number }
interface Job {
  applicationId:number; status:string; itemName:string; quantity:number; unit:string; categoryName:string
  location:string; preferredDate:string; preferredTime:string; date:string; scheduledLabel:string
  rejectionReason:string; recordId:number; actualCategoryName:string; actualQuantity:number; actualUnit:string
}
const photos:Record<number,string> = {3:'books',5:'lamp',6:'bag'}
const tab = ref('申请回收')
const busy = ref(false)
const error = ref('')
const categories = ref<Category[]>([])
const category = ref<Category>()
const points = ref<Point[]>([])
const point = ref<Point>()
const slots = ref<Slot[]>([])
const slot = ref<Slot>()
const today = new Date(Date.now()+8*3600000).toISOString().slice(0,10)
const date = ref(new Date(Date.now()+32*3600000).toISOString().slice(0,10))
const name = ref('')
const quantity = ref('1')
const description = ref('')
const jobs = ref<Job[]>([])
const page = ref(1)
const more = ref(false)

async function run(task:()=>Promise<void>) {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try { await task() }
  catch (e) { error.value = (e as Error).message }
  finally { busy.value = false }
}

async function schedule(p?:Point) {
  point.value = p
  slot.value = undefined
  slots.value = []
  if (!p || !category.value) return
  const path = '/points/'+p.servicePointId+'/slots?categoryId='+category.value.categoryId+'&date='+date.value
  slots.value = (await request<{slots:Slot[]}>(path)).slots
}

async function choose(c:Category) {
  category.value = c
  points.value = []
  await schedule()
  points.value = await request<Point[]>('/points?categoryId='+c.categoryId)
  await schedule(points.value[0])
}

function changeDate(event:{detail:{value:string}}) {
  run(async()=>{
    date.value = event.detail.value
    await schedule(point.value)
  })
}

async function mine(n=1) {
  const list = await request<Job[]>('/applications/mine?page='+n+'&size=10')
  jobs.value = n===1 ? list : jobs.value.concat(list)
  page.value = n
  more.value = list.length===10
}

function open(view:string) {
  run(async()=>{
    tab.value = view
    if (view==='我的回收') return mine()
    categories.value = await request<Category[]>('/categories')
    const c = categories.value.find(c=>c.categoryId===category.value?.categoryId) || categories.value[0]
    if (c) await choose(c)
  })
}
onLoad(()=>open('申请回收'))

function submit() {
  run(async()=>{
    const c = category.value, p = point.value, s = slot.value
    if (!c || !p || !s) throw new Error('请选择分类、回收点和期望时段')
    if (!name.value.trim() || !/^[1-9]\d{0,3}$/.test(quantity.value)) throw new Error('请填写物品名称及 1 至 9999 的整数数量')
    const time = (value:string)=>date.value+'T'+value.slice(0,5)+':00+08:00'
    const job = await request<Job>('/applications',{
      servicePointId:p.servicePointId, serviceMode:1, categoryId:c.categoryId, unit:c.unit,
      itemName:name.value.trim(), quantity:Number(quantity.value), description:description.value.trim(),
      preferredTime:{start:time(s.start),end:time(s.end)}
    })
    name.value=''
    quantity.value='1'
    description.value=''
    slot.value=undefined
    tab.value='我的回收'
    jobs.value=[job]
    more.value=false
    uni.showToast({title:'已提交申请'})
    await mine()
  })
}

function act(j:Job) {
  const confirm = j.status==='待用户确认'
  uni.showModal({
    title:confirm?'确认实际交接结果':'撤回申请',
    content:confirm ? '实收 '+j.actualCategoryName+' '+j.actualQuantity+j.actualUnit+'，确认后本次回收将完成。' : '确定撤回“'+j.itemName+'”的回收申请？',
    success(result) {
      if (!result.confirm) return
      run(async()=>{
        const path='/applications/'+j.applicationId+(confirm?'/confirm':'/withdraw')
        const updated=await request<Job>(path,confirm?{recordId:j.recordId}:{})
        jobs.value=jobs.value.map(item=>item.applicationId===updated.applicationId?updated:item)
      })
    }
  })
}
</script>

<template>
  <view class="recycle">
    <view class="line tabs-r">
      <button v-for="label in ['申请回收','我的回收']" :key="label" :class="{chosen:tab===label}" @click="open(label)">{{label}}</button>
    </view>
    <view v-if="error" class="warn">{{error}}</view>
    <view v-if="tab==='申请回收'">
      <view class="heading-r">想回收什么？</view>
      <view class="line">
        <button v-for="c in categories" :key="c.categoryId" class="category-r" :class="{chosen:category && category.categoryId===c.categoryId}" @click="run(()=>choose(c))">
          <image mode="aspectFill" :src="'/static/recycle/'+(photos[c.categoryId] || 'bag')+'.jpg'"/>{{c.name}}
        </button>
      </view>
      <view v-if="category" class="box-r">
        <view class="hint-r">{{category.requirements}}</view>
        <view class="line">
          <input class="item-r" v-model="name" maxlength="80" placeholder="物品名称"/>
          <input class="qty-r" v-model="quantity" type="number" maxlength="4"/>{{category.unit}}
        </view>
        <textarea v-model="description" maxlength="500" placeholder="物品情况或交接说明（选填）"/>
      </view>
      <view class="heading-r">送到回收点</view>
      <view class="box-r">
        <button v-for="p in points" :key="p.servicePointId" class="point-r" :class="{chosen:point && p.servicePointId===point.servicePointId}" @click="run(()=>schedule(p))">{{p.name}} · {{p.location}}</button>
        <view v-if="!points.length && !busy">暂无可用回收点</view>
        <picker mode="date" :disabled="busy" :value="date" :start="today" @change="changeDate">
          <view class="line date-r"><text>期望日期</text><text>{{date}}　›</text></view>
        </picker>
        <view class="slots-r">
          <button v-for="s in slots" :key="s.slotId" :disabled="!s.remaining || busy"
            :class="{chosen:slot && s.slotId===slot.slotId}" @click="slot=s">
            {{s.start.slice(0,5)}}–{{s.end.slice(0,5)}} · {{s.remaining?'余 '+s.remaining:'不可约'}}
          </button>
        </view>
        <view class="hint-r">提交后请等待受理，交接时间以“我的回收”中的预约为准。</view>
      </view>
      <button class="primary-r" :disabled="busy || !slot" @click="submit">提交回收申请</button>
    </view>
    <view v-else>
      <view class="line heading-r">回收记录<button class="refresh-r" @click="open('我的回收')">刷新进度</button></view>
      <view v-if="!busy && !error && !jobs.length" class="box-r">暂无申请，可在“申请回收”中选择物品分类。</view>
      <view v-for="j in jobs" :key="j.applicationId" class="box-r">
        <view class="line"><text class="title-r">{{j.itemName}}</text><text class="status-r">{{j.status}}</text></view>
        <view class="hint-r">R{{j.applicationId}} · 申报 {{j.categoryName}} {{j.quantity}}{{j.unit}}</view>
        <view v-if="j.rejectionReason" class="warn">拒绝原因 · {{j.rejectionReason}}</view>
        <view v-else-if="j.status!=='已取消'">
          <view>{{j.location}}</view>
          <view v-if="j.date">预约 {{j.date}}　{{j.scheduledLabel}}</view>
          <view v-else>期望 {{j.preferredDate}}　{{j.preferredTime}}</view>
        </view>
        <view v-if="j.recordId" class="actual-r">实收 {{j.actualCategoryName}} · {{j.actualQuantity}}{{j.actualUnit}}</view>
        <button v-if="j.status==='待受理'" class="withdraw-r" :disabled="busy" @click="act(j)">撤回申请</button>
        <button v-if="j.status==='待用户确认'" class="primary-r" :disabled="busy" @click="act(j)">核对无误，确认完成</button>
      </view>
      <button v-if="more" :disabled="busy" @click="run(()=>mine(page+1))">加载更多</button>
    </view>
    <view v-if="busy" class="hint-r">正在更新…</view>
  </view>
</template>

<style scoped>
.recycle { min-height:100vh; padding:24rpx 30rpx 80rpx; background:#f8f7f1; color:#293127; font-size:27rpx; line-height:1.7; overflow-wrap:anywhere }
.line { display:flex; align-items:center; justify-content:space-between; gap:14rpx }
.tabs-r { background:#edede3; border-radius:48rpx; padding:8rpx }
.recycle button { font-size:27rpx; border-radius:20rpx; padding:18rpx 10rpx; color:#52603a }
.tabs-r button { flex:1; border-radius:42rpx; font-weight:600 }
.heading-r { font-size:35rpx; font-weight:650; margin:32rpx 0 18rpx }
.box-r,.category-r { background:white; border-radius:28rpx; margin-bottom:20rpx; border:2rpx solid #ebe9df }
.box-r { padding:26rpx }
.recycle .category-r { flex:1; overflow:hidden; padding:0 0 14rpx }
.category-r image { width:100%; height:134rpx; display:block; margin-bottom:12rpx }
.hint-r { color:#747568; font-size:25rpx; margin:10rpx 0 18rpx }
.recycle input,.recycle textarea { background:#f7f7f1; border-radius:16rpx; padding:18rpx; height:82rpx; font-size:27rpx }
.item-r { flex:1; min-width:0 }
.qty-r { width:116rpx; text-align:center }
.recycle textarea { margin-top:16rpx; width:100%; height:126rpx }
.point-r,.slots-r button,.withdraw-r { background:#f4f4eb }
.date-r { padding:30rpx 0 }
.slots-r { display:grid; gap:14rpx; grid-template-columns:1fr 1fr; margin-bottom:24rpx }
.slots-r button { font-size:24rpx }
.recycle .chosen,.actual-r { background:#eaf0d9; box-shadow:inset 0 0 0 3rpx #82935d; color:#46522a }
.recycle .primary-r,.tabs-r .chosen { background:#596535; color:white; box-shadow:none }
.recycle .primary-r { margin-top:22rpx; padding:24rpx; font-weight:600; border-radius:50rpx }
.actual-r,.warn { padding:18rpx; margin-top:16rpx; border-radius:16rpx }
.warn { color:#973d25; background:#faede6 }
.title-r { font-weight:650; font-size:33rpx }
.status-r { white-space:nowrap; background:#eef2df; color:#596535; padding:6rpx 16rpx; border-radius:28rpx }
.recycle .withdraw-r { margin:22rpx 0 0 auto; width:180rpx }
.recycle .refresh-r { padding:0; font-weight:400; text-decoration:underline }
</style>
