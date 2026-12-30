<script setup lang="ts">
import { ref, watch, onUnmounted } from "vue";
declare const wx: { env: { USER_DATA_PATH: string } };
defineOptions({ options: { virtualHost: true, styleIsolation: "shared" } });
const props = defineProps<{
  shape: string;
  base: string;
  fileId: string;
  token?: string;
  mode?: string;
  preview?: boolean;
}>();
const local = ref(""),
  failed = ref(false);
let generation = 0;
function release(url: string) {
  if (!url) return;
  // #ifdef H5
  URL.revokeObjectURL(url);
  // #endif
  // #ifdef MP-WEIXIN
  uni.getFileSystemManager().unlink({ filePath: url, fail: () => {} });
  // #endif
}
function load() {
  const version = ++generation;
  release(local.value);
  local.value = "";
  failed.value = false;
  const fail = () => {
    if (version === generation) failed.value = true;
  };
  if (!props.fileId) {
    fail();
    return;
  }
  // Resolve only opaque file IDs under the configured demo API. Never forward credentials to a remote URL.
  if (!/^[a-zA-Z0-9_-]+$/.test(props.fileId)) {
    fail();
    return;
  }
  uni.request({
    url: props.base + "/demo/files/" + encodeURIComponent(props.fileId),
    header: props.token ? { Authorization: props.token } : {},
    responseType: "arraybuffer",
    dataType: "other",
    timeout: 20000,
    success(res) {
      if (version !== generation) return;
      if (res.statusCode !== 200 || !(res.data instanceof ArrayBuffer)) {
        fail();
        return;
      }
      const data = res.data,
        b = new Uint8Array(data);
      const jpg = b[0] === 255 && b[1] === 216 && b[2] === 255;
      if (
        !jpg &&
        !(b[0] === 137 && b[1] === 80 && b[2] === 78 && b[3] === 71)
      ) {
        fail();
        return;
      }
      // #ifdef H5
      local.value = URL.createObjectURL(
        new Blob([data], { type: jpg ? "image/jpeg" : "image/png" }),
      );
      // #endif
      // #ifdef MP-WEIXIN
      const filePath =
        wx.env.USER_DATA_PATH +
        "/trade-" +
        Date.now() +
        "-" +
        Math.random().toString(36).slice(2) +
        (jpg ? ".jpg" : ".png");
      uni.getFileSystemManager().writeFile({
        filePath,
        data,
        success() {
          if (version === generation) local.value = filePath;
          else release(filePath);
        },
        fail,
      });
      // #endif
    },
    fail,
  });
}
const emit = defineEmits<{ remove: [] }>();
function show() {
  if (!props.preview) emit("remove");
  if (local.value && props.preview) uni.previewImage({ urls: [local.value] });
}
function online(s: { isConnected: boolean }) {
  if (s.isConnected && failed.value) load();
}
uni.onNetworkStatusChange(online);
watch(() => [props.base, props.fileId, props.token], load, { immediate: true });
onUnmounted(() => {
  generation++;
  uni.offNetworkStatusChange(online);
  release(local.value);
});
</script>
<template>
  <view class="mediaBox" :class="shape">
    <view class="retryImage" v-if="failed" @click.stop="load">点击重试</view>
    <image
      v-else-if="local"
      class="mediaBody"
      :src="local"
      :mode="(mode || 'aspectFill') as any"
      @error="failed = true"
      @click="show"
    />
    <view v-else class="retryImage">加载中</view>
  </view>
</template>
<style>
.mediaBox {
  display: inline-block;
  overflow: hidden;
  vertical-align: middle;
  background: #f0f1e9;
}
.mediaBox .mediaBody {
  width: 100%;
  height: 100%;
  display: block;
}
.retryImage {
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 11px;
  color: #626b49;
}
.mediaBox.thumb { width:76px;height:76px;border-radius:9px }
.mediaBox.tile { width:66px;height:66px;border-radius:12px;flex:none }
.mediaBox.hero { width:100%;display:block;height:247px }
.mediaBox.proof { width:60px;height:60px;border-radius:10px;margin:7px 8px 0 0 }
@media(max-width:360px){.mediaBox.tile{width:54px;height:54px}}
</style>
