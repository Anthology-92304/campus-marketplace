<script setup lang="ts">
import { ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { api, base, useSession, type Gift, toast } from '../../api'
const session = useSession(),
  gift = ref<Gift>(),
  reason = ref('')
onLoad((q) =>
  session.run(async () => {
    gift.value = await api<Gift>('/gifts/' + Number(q?.id))
  }),
)
function submit() {
  session.run(async () => {
    await api('/claims', 'POST', { listingId: gift.value!.listingId, reason: reason.value.trim() })
    uni.switchTab({ url: '/pages/gift/claims', success: () => toast('已提交申请') })
  })
}
</script>
<template>
  <view class="pad">
    <view v-if="gift" class="card">
      <view class="row"
        ><image class="small" mode="aspectFill" :src="base + '/files/' + gift.images[0]" /><text
          class="name"
          >{{ gift.name }}</text
        ></view
      >
      <view class="label">申请说明（选填）</view>
      <textarea
        class="input area tall"
        v-model="reason"
        :maxlength="150"
        placeholder="可以简单说说你会怎样使用这件物品"
      />
      <view class="counter">{{ reason.length }} / 150</view>
      <view class="rule">每件赠品只能申请一次，获选前可以撤回。撤回后不能再次申请。</view>
      <button class="primary" :disabled="!gift.canApply || session.busy" @tap="submit">
        {{ gift.canApply ? '提交申请' : '当前无法申请' }}
      </button>
    </view>
  </view>
</template>
