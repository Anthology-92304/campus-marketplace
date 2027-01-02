<script setup lang="ts">
import { onShow } from '@dcloudio/uni-app'
import { canEditGift } from '../../records'
import Account from '../../components/Account.vue'
import ListEnd from '../../components/ListEnd.vue'
import Photo from '../../components/Photo.vue'
import { useList, useSession, go, type Gift } from '../../api'
const session = useSession()
const { rows, loading, error, more, load } = useList<Gift>('/gifts/mine')
onShow(() => {
  session.run(session.refresh)
  load()
})
function queue(g: Gift) {
  uni.setStorageSync('gift.queue', { listingId: g.listingId, name: g.name, giftStatus: g.giftStatus })
  go('queue', g.listingId)
}
function edit(g: Gift) {
  uni.setStorageSync('gift.edit', g)
  go('edit', g.listingId)
}
</script>
<template>
  <view class="pad">
    <Account
      ><button v-if="session.me?.moderator" class="secondary" @tap="go('review')">审核赠品</button></Account
    >
    <view v-for="g in rows" :key="g.listingId" class="card">
      <view class="row"
        ><Photo :file="g.images[0]" />
        <view class="grow"
          ><view class="name">{{ g.name }}</view
          ><view class="sub">{{ g.category }} · {{ g.conditionLevel }}</view></view
        >
        <text class="status">{{
          g.visibilityStatus === '已公开' ? g.giftStatus : g.visibilityStatus
        }}</text>
      </view>
      <view v-if="g.visibilityStatus === '已退回' && g.reviewReason" class="warn hint">退回原因 · {{ g.reviewReason }}</view>
      <view class="controls row">
        <button v-if="g.claimCount" class="mini" @tap="queue(g)">管理申请（{{ g.claimCount }}）</button>
        <button
          v-if="session.me?.eligible && canEditGift(g)"
          class="secondary"
          @tap="edit(g)"
        >
          修改赠品
        </button>
      </view>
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
    <button v-if="session.me?.eligible" class="primary" @tap="go('edit')">发布赠品</button>
  </view>
</template>
