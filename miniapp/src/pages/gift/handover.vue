<script setup lang="ts">
import { ref } from 'vue'
import { onLoad, onShow } from '@dcloudio/uni-app'
import { api, useSession, ask, go, toast } from '../../api'
import { peer, canConfirm, appointmentSummary, type Handover } from '../../meeting'
import { stamp } from '../../records'
import Photo from '../../components/Photo.vue'
const session = useSession(),
  h = ref<Handover>()
let path = ''
onLoad((q) => {
  path = '/handovers/' + Number(q?.id)
})
async function refresh() {
  h.value = await api<Handover>(path)
}
onShow(() =>
  session.run(async () => {
    await session.refresh()
    await refresh()
  }),
)
const prompts = {
  confirm: ['确认预约', '请核对时间和地点。确认预约后仍须完成线下交接。'],
  cancel: ['取消交接', '本次获选资格和预约将取消，符合开放条件时其他申请保留原顺序。'],
  complete: ['确认已交付', '确认实物已交给获选同学后，未确认的预约和其余待处理申请将一并结束。'],
}
async function act(action: keyof typeof prompts) {
  const [title, body] = prompts[action]
  if (!(await ask(title, body))) return
  session.run(async () => {
    try {
      await api(
        path + '/' + action,
        'POST',
        action === 'confirm' ? { planVersion: h.value!.planVersion } : {},
      )
      toast('已更新')
    } finally {
      await refresh()
    }
  })
}
</script>
<template>
  <view v-if="h && session.me" class="pad">
    <view class="card row">
      <Photo :file="h.images[0]" />
      <view class="grow"
        ><view class="name">{{ h.name }}</view
        ><view class="sub">对方 · {{ peer(h, session.me.id) }}</view></view
      >
      <text class="status">{{ h.status }}</text>
    </view>
    <button
      v-if="h.status === '待交接' || h.conversationId"
      class="card row between"
      @tap="go('chat', h.handoverId)"
    >
      站内会话 <text>›</text>
    </button>
    <view class="card">
      <view class="row between"
        ><text class="name">交接安排</text><text class="status">{{ appointmentSummary(h) }}</text></view
      >
      <view class="line">{{ stamp(h.meetingTime) }}</view>
      <view class="line">{{ h.meetingPlace || '尚未约定地点' }}</view>
      <view v-if="h.status === '待交接'">
        <view class="rule">可自行约定，也可在平台预约。修改预约后须由对方重新确认。</view>
        <view class="row controls">
          <button class="secondary" @tap="go('plan', h.handoverId)">
            {{ h.planVersion ? '修改预约' : '发起预约' }}
          </button>
          <button v-if="canConfirm(h, session.me.id)" class="mini" @tap="act('confirm')">确认预约</button>
        </view>
      </view>
      <view v-if="h.cancelReason" class="line">交接取消原因 · {{ h.cancelReason }}</view>
      <view v-if="h.finishTime" class="line">交付完成 · {{ stamp(h.finishTime) }}</view>
    </view>
    <view v-if="h.status === '待交接'">
      <button v-if="h.sellerId === session.me.id" class="primary" @tap="act('complete')">确认已交付</button>
      <button class="secondary danger actions" @tap="act('cancel')">取消交接</button>
    </view>
    <button class="link actions" @tap="go('report', h.handoverId)">投诉本次交接</button>
  </view>
</template>
