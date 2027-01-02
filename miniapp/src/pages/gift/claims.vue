<script setup lang="ts">
import { onShow } from '@dcloudio/uni-app'
import Account from '../../components/Account.vue'
import ListEnd from '../../components/ListEnd.vue'
import Photo from '../../components/Photo.vue'
import { useList, useSession, api, ask, go, toast } from '../../api'
import { type Claim, stamp } from '../../records'
const session = useSession()
const { rows, loading, error, more, load } = useList<Claim>('/claims/mine')
onShow(() => {
  session.run(session.refresh)
  load()
})
async function withdraw(c: Claim) {
  if (!(await ask('撤回申请', '撤回后不能再次申请同一件赠品，确定撤回吗？'))) return
  session.run(async () => {
    try {
      await api('/claims/' + c.applicationId + '/withdraw', 'POST')
      toast('已撤回')
    } finally {
      await load()
    }
  })
}
</script>
<template>
  <view class="pad">
    <Account />
    <view v-for="c in rows" :key="c.applicationId" class="card">
      <view class="row"
        ><Photo :file="c.images[0]" /><view class="grow">
          <view class="name">{{ c.name }}</view
          ><view class="sub">{{ stamp(c.submitTime) }} 申请</view> </view
        ><text class="status">{{ c.status }}</text></view
      >
      <view v-if="c.reason" class="desc">{{ c.reason }}</view>
      <view class="controls row">
        <button v-if="c.handoverId" class="mini" @tap="go('handover', c.handoverId)">查看交接</button>
        <button v-if="c.status === '待处理'" class="secondary" @tap="withdraw(c)">撤回申请</button>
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
  </view>
</template>
