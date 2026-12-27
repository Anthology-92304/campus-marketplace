<script setup lang="ts">
import { ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { api, useSession, toast } from '../../api'
import { appointment, type Handover } from '../../meeting'
const session = useSession(),
  h = ref<Handover>()
const today = new Date(Date.now() + 8 * 3600000).toISOString().slice(0, 10)
const date = ref(today),
  time = ref('16:30'),
  place = ref('')
let path = ''
onLoad((q) =>
  session.run(async () => {
    path = '/handovers/' + Number(q?.id)
    const value = (h.value = await api<Handover>(path))
    if (value.meetingTime) {
      date.value = value.meetingTime.slice(0, 10)
      time.value = value.meetingTime.slice(11, 16)
      place.value = value.meetingPlace || ''
    }
  }),
)
function submit() {
  session.run(async () => {
    const plan = appointment(date.value, time.value, place.value, h.value!.planVersion)
    try {
      await api(path + '/plans', 'POST', plan)
      uni.navigateBack({ success: () => toast('已发出预约') })
    } catch (e) {
      const latest = await api<Handover>(path)
      if (latest.status !== '待交接' || latest.planVersion !== plan.planVersion) {
        uni.navigateBack({ success: () => toast('安排已更新，请重新核对') })
      } else throw e
    }
  })
}
</script>
<template>
  <view class="pad">
    <view v-if="h" class="card">
      <view class="name">{{ h.name }}</view>
      <view class="label">交接日期</view>
      <picker mode="date" :value="date" :start="today" @change="date = $event.detail.value"
        ><view class="input row">{{ date }}</view></picker
      >
      <view class="label">交接时间（北京时间）</view>
      <picker mode="time" :value="time" @change="time = $event.detail.value"
        ><view class="input row">{{ time }}</view></picker
      >
      <view class="label">交接地点</view>
      <input class="input" v-model="place" :maxlength="120" placeholder="例如 图书馆正门东侧" />
      <view class="hint">仅交接双方可见，建议选择校园公共区域。</view>
      <button class="primary" :disabled="session.busy" @tap="submit">发送预约</button>
    </view>
  </view>
</template>
