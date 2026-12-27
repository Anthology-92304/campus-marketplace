<script setup lang="ts">
import { onShow } from '@dcloudio/uni-app'
import { ref } from 'vue'
import { api, useList, useSession, type Gift, toast } from '../../api'
import Photo from '../../components/Photo.vue'
import ListEnd from '../../components/ListEnd.vue'
const session = useSession(),
  reasons = ref<Record<number, string>>({})
const { rows, loading, error, more, load } = useList<Gift>('/gift-reviews')
onShow(() => load())
function decide(g: Gift, decision: string) {
  const reason = reasons.value[g.listingId]
  if (decision === '驳回' && !reason?.trim()) return toast('请填写退回原因')
  session.run(async () => {
    await api('/gift-reviews/' + g.listingId, 'POST', {
      decision,
      contentVersion: g.contentVersion,
      reason,
    })
    await load()
    toast('审核结果已保存')
  })
}
</script>
<template>
  <view class="pad">
    <view v-for="g in rows" :key="g.listingId" class="card">
      <view class="name">{{ g.name }} · 第 {{ g.contentVersion }} 版</view>
      <view class="sub">{{ g.nickname }} · {{ g.category }} · {{ g.conditionLevel }}</view>
      <view class="row wrap"><Photo v-for="img in g.images" :key="img" :file="img" /></view>
      <view class="desc">{{ g.description }}</view>
      <input v-model="reasons[g.listingId]" class="input" placeholder="退回时请说明原因" :maxlength="500" />
      <view class="controls row">
        <button class="secondary" @tap="decide(g, '驳回')">退回</button>
        <button class="mini" @tap="decide(g, '通过')">通过</button>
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
