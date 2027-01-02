<script setup lang="ts">
import { onShow } from '@dcloudio/uni-app'
import { useList, useSession, api, ask, go } from '../../api'
import { type Claim, stamp } from '../../records'
import ListEnd from '../../components/ListEnd.vue'
const session = useSession()
const gift = uni.getStorageSync('gift.queue')
const path = '/gifts/' + gift.listingId
const { rows, loading, error, more, load } = useList<Claim>(path + '/claims')
onShow(() => load())
async function allocate() {
  if (!(await ask('确认分配', '将按申请时间和编号顺序分配给首位有效申请人，其他申请保留原序。'))) return
  let nextId: number | undefined
  await session.run(async () => {
    try {
      const result = await api<{ handoverId: number }>(path + '/allocation', 'POST', {})
      nextId = result.handoverId
    } catch (error) {
      await load()
      throw error
    }
  })
  // The next page also uses the shared session guard in onShow.
  if (nextId) go('handover', nextId)
}
</script>
<template>
  <view class="pad">
    <view class="card">
      <view class="name">{{ gift.name }}</view>
      <view class="rule"
        >按提交时间从早到晚排列，同一时刻申请时编号较小者优先。撤回和资格失效的申请将跳过。</view
      >
    </view>
    <view class="card">
      <view class="name">领取申请</view>
      <view v-for="c in rows" :key="c.applicationId" class="applicant">
        <view class="row between"
          ><text class="bold">{{ c.nickname }}</text
          ><text class="status">{{
            c.status === '待处理' && !c.eligible ? '资格失效' : c.status
          }}</text></view
        >
        <view class="sub">{{ stamp(c.submitTime) }} · 编号 {{ c.applicationId }}</view>
        <view class="desc">{{ c.reason || '未填写说明' }}</view>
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
      <button v-if="session.me?.eligible && rows[0]?.giftStatus === '开放申请'" class="primary" :disabled="session.busy" @tap="allocate">
        发起分配
      </button>
    </view>
  </view>
</template>
