<script setup lang="ts">
import { onShow } from '@dcloudio/uni-app'
import { ref } from 'vue'
import { reviewCommand, type Decision } from '../../records'
import { ask, api, useList, useSession, type Gift, toast } from '../../api'
import Photo from '../../components/Photo.vue'
import ListEnd from '../../components/ListEnd.vue'
const session = useSession()
const reasons = ref<Record<string, string>>({})
const visibilityStatus = ref('待审核')
const { rows, loading, error, more, load } = useList<Gift>('/gift-reviews', () => ({
  visibilityStatus: visibilityStatus.value,
}))
onShow(() => load())

function switchList(status: string) {
  if (session.busy || visibilityStatus.value === status) return
  visibilityStatus.value = status
  load()
}

function decide(g: Gift, decision: Decision) {
  const key = g.listingId + '-' + g.contentVersion
  session.run(async () => {
    const payload = reviewCommand(g, decision, reasons.value[key])
    if (decision === '停止展示') {
      const effect = g.giftStatus === '待交接'
        ? '当前交接将保留。若取消交接，赠品将关闭。'
        : g.giftStatus === '开放申请' ? '赠送将关闭，待处理申请将转为未获选并通知申请人。' : '保留原交接记录。'
      if (!(await ask('停止展示《' + g.name + '》', effect))) return
    }
    try {
      await api('/gift-reviews/' + g.listingId, 'POST', payload)
      delete reasons.value[key]
      toast('处理结果已保存')
    } finally {
      await load()
    }
  })
}
</script>
<template>
  <view class="pad">
    <view class="controls row">
      <button v-for="status in ['待审核', '已公开']" :key="status"
        :class="visibilityStatus === status ? 'mini' : 'secondary'"
        @tap="switchList(status)">{{ status }}</button>
    </view>
    <view v-for="g in rows" :key="g.listingId" class="card">
      <view class="name">{{ g.name }} · 第 {{ g.contentVersion }} 版</view>
      <view class="sub">{{ g.nickname }} · {{ g.category }} · {{ g.conditionLevel }}</view>
      <view class="row wrap"><Photo v-for="img in g.images" :key="img" :file="img" /></view>
      <view class="desc">{{ g.description }}</view>
      <input v-model="reasons[g.listingId + '-' + g.contentVersion]" class="input" :placeholder="visibilityStatus === '已公开' ? '填写停止展示的原因' : '退回时请说明原因'" :maxlength="500" />
      <button v-if="visibilityStatus === '已公开'" class="secondary" :disabled="session.busy"
        @tap="decide(g, '停止展示')">停止展示</button>
      <view v-else class="controls row">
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
