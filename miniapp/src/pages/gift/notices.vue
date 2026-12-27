<script setup lang="ts">
import { onShow } from '@dcloudio/uni-app'
import { useList } from '../../api'
import ListEnd from '../../components/ListEnd.vue'
import { stamp } from '../../records'
const { rows, loading, error, more, load } = useList<{
  id: number
  name: string
  body: string
  createdAt: string
}>('/gift-notices')
onShow(() => load())
</script>
<template>
  <view class="pad">
    <view v-for="n in rows" :key="n.id" class="card">
      <view class="name">{{ n.name }}</view
      ><view class="desc">{{ n.body }}</view>
      <view class="hint">{{ stamp(n.createdAt) }}</view>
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
