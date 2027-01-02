<script setup lang="ts">
import { ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { api, useSession, toast } from '../../api'
import { choose } from '../../images'
const session = useSession()
const reason = ref(''),
  description = ref(''),
  proof = ref<{ path: string; ref: string }[]>([])
let targetId = 0
onLoad((q) => {
  targetId = Number(q?.id)
})
function upload() {
  session.run(async () => {
    proof.value.push(await choose(targetId))
  })
}
function submit() {
  if (!reason.value.trim() || !description.value.trim()) return toast('请填写原因和具体情况')
  session.run(async () => {
    const result = await api<{ complaintId: number }>('/complaints', 'POST', {
      targetType: '赠送交接',
      targetId,
      reason: reason.value,
      description: description.value,
      evidence: proof.value.map((p) => p.ref),
    })
    uni.showModal({
      title: '投诉已提交',
      content: '案件编号 ' + result.complaintId,
      showCancel: false,
      success: () => uni.navigateBack(),
    })
  })
}
</script>
<template>
  <view class="pad">
    <view class="card">
      <view class="label first">投诉原因</view>
      <input class="input" v-model="reason" :maxlength="80" placeholder="例如 物品与描述不符" />
      <view class="label">具体情况</view>
      <textarea
        class="input area tall"
        v-model="description"
        :maxlength="1000"
        placeholder="请如实描述交接经过"
      />
      <view class="label">相关凭证（选填，每张 JPG 或 PNG 不超过 2 MB，点击可移除）</view>
      <view class="row wrap">
        <image
          v-for="(f, i) in proof"
          :key="f.ref"
          :src="f.path"
          class="small"
          mode="aspectFill"
          @tap="proof.splice(i, 1)"
        />
        <button v-if="proof.length < 6" class="upload" @tap="upload">添加图片</button>
      </view>
      <view class="hint">提交投诉不会自动改变本次交接结果。</view>
      <button class="primary" :disabled="session.busy" @tap="submit">提交投诉</button>
    </view>
  </view>
</template>
