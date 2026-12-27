<script setup lang="ts">
import { local, useSession } from '../api'
const session=useSession()
</script>
<template>
  <view class="row between account">
    <button class="row setting" @tap="session.choose">
      <text class="avatar">{{(session.me?.nickname||'访').slice(0,1)}}</text>
      {{session.me?.nickname||'访客'}}<text v-if="local" class="hint">切换身份 ▾</text>
    </button>
    <slot/>
  </view>
</template>
