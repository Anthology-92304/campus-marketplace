<script setup lang="ts">
import { ref, watch } from 'vue'
import { privatePhoto } from '../images'
const props = defineProps<{ file: string }>()
const path = ref('')
watch(
  () => props.file,
  async (f) => {
    path.value = ''
    try {
      const url = await privatePhoto(f)
      if (props.file === f) path.value = url
    } catch {
      /* A restricted image must not prevent viewing historical records. */
    }
  },
  { immediate: true },
)
function preview() {
  if (path.value) uni.previewImage({ urls: [path.value] })
}
</script>
<template>
  <image v-if="path" class="small" :src="path" mode="aspectFill" @tap.stop="preview" />
  <view v-else class="small rule">暂无图片</view>
</template>
