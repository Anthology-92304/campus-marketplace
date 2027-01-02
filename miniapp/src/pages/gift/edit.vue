<script setup lang="ts">
import { reactive, ref, computed } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { api, categories, levels, useSession, toast, type Gift } from '../../api'
import { choose } from '../../images'
import Photo from '../../components/Photo.vue'
const session = useSession()
const form = reactive({
  name: '',
  category: '',
  conditionLevel: '',
  description: '',
  images: [] as string[],
  contentVersion: undefined as number | undefined,
})
const id = ref(0)
const ready = computed(
  () =>
    form.name.trim() &&
    form.description.trim() &&
    form.category &&
    form.conditionLevel &&
    form.images.length,
)
onLoad((q) => {
  if (!Number(q?.id)) return
  const gift = uni.getStorageSync('gift.edit') as Gift
  if (!gift || gift.listingId !== Number(q?.id)) {
    uni.navigateBack()
    return
  }
  uni.removeStorageSync('gift.edit')
  id.value = gift.listingId
  const { name, category, conditionLevel, description, images, contentVersion } = gift
  Object.assign(form, { name, category, conditionLevel, description, images, contentVersion })
  uni.setNavigationBarTitle({ title: '修改赠品' })
})
function upload() {
  session.run(async () => {
    form.images.push((await choose()).ref)
  })
}
function submit() {
  if (!ready.value) return toast('请补全照片和物品信息')
  session.run(async () => {
    await api('/gifts' + (id.value ? '/' + id.value : ''), id.value ? 'PUT' : 'POST', { ...form })
    uni.navigateBack({ success: () => toast('已提交审核') })
  })
}
</script>
<template>
  <view class="pad">
    <view class="card panel">
      <view class="label first">物品照片 · 最多 6 张，每张 JPG 或 PNG 不超过 2 MB</view>
      <view class="row wrap">
        <view v-for="(file, i) in form.images" :key="file">
          <Photo :file="file" /><button class="danger hint" @tap="form.images.splice(i, 1)">移除</button>
        </view>
        <button v-if="form.images.length < 6" class="upload" :disabled="session.busy" @tap="upload">
          <image class="camera" src="/static/photo1.png" />添加照片
        </button>
      </view>
      <view class="label">物品名称</view>
      <input v-model="form.name" class="input" placeholder="例如 英文原版书一套" :maxlength="80" />
      <view class="label">物品类别</view>
      <view class="row options"
        ><button
          v-for="c in categories"
          :key="c"
          class="option"
          :class="{ on: form.category === c }"
          @tap="form.category = c"
        >
          {{ c }}
        </button></view
      >
      <view class="label">新旧程度</view>
      <view class="row options"
        ><button
          v-for="l in levels"
          :key="l"
          class="option"
          :class="{ on: form.conditionLevel === l }"
          @tap="form.conditionLevel = l"
        >
          {{ l }}
        </button></view
      >
      <view class="label">物品描述</view>
      <textarea
        v-model="form.description"
        class="input area"
        :maxlength="1000"
        placeholder="请说明用途、使用痕迹和已知缺陷"
      />
      <view class="hint">审核通过后开放申请。修改已公开的赠品需重新审核。</view>
      <button class="primary" :disabled="session.busy" @tap="submit">提交审核</button>
    </view>
  </view>
</template>
