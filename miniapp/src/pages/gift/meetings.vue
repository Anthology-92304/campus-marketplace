<script setup lang="ts">
import { onShow } from '@dcloudio/uni-app'
import Account from '../../components/Account.vue'
import ListEnd from '../../components/ListEnd.vue'
import Photo from '../../components/Photo.vue'
import { useList, useSession, go } from '../../api'
import { peer, appointmentSummary, type Handover } from '../../meeting'
import { stamp } from '../../records'
const session = useSession()
const { rows, loading, error, more, load } = useList<Handover>('/handovers')
onShow(() => {
  session.run(session.refresh)
  load()
})
</script>
<template>
  <view class="pad">
    <Account />
    <view v-for="h in rows" :key="h.handoverId" class="card" @tap="go('handover', h.handoverId)">
      <view class="row"
        ><Photo :file="h.images[0]" /><view class="grow">
          <view class="name">{{ h.name }}</view
          ><view class="sub">对方 · {{ peer(h, session.me?.id) }}</view> </view
        ><text class="status">{{ h.status }}</text></view
      >
      <view class="row between meetingline"
        ><text
          >{{ h.status === '已完成' ? stamp(h.finishTime) : stamp(h.meetingTime) }} ·
          {{ appointmentSummary(h) }}</text
        ><text>›</text></view
      >
    </view>
    <ListEnd
      :loading="loading"
      :error="error"
      :empty="!rows.length"
      :more="more"
      label="暂无记录"
      @reload="load()"
      @next="load(true)"
    />
  </view>
</template>
