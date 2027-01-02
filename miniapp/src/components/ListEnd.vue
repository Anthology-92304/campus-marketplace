<script setup lang="ts">
defineProps<{ loading: boolean; error: string; empty: boolean; more: boolean; label: string }>()
defineEmits(['reload', 'next'])
</script>
<template>
  <view class="end">
    <text v-if="loading">正在加载…</text>
    <button v-else-if="error" @tap="$emit('reload')">{{ error }} · 点击重试</button>
    <text v-else-if="empty">{{ label }}</text>
    <button v-else-if="more" @tap="$emit('next')">加载更多</button>
    <text v-else>已显示全部</text>
  </view>
</template>
