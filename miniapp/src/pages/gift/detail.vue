<script setup lang="ts">
import {ref} from 'vue'
import {onLoad,onShow} from '@dcloudio/uni-app'
import {api,base,useSession,type Gift} from '../../api'
const session=useSession(), gift=ref<Gift>()
let id=0
onLoad(q=>{id=Number(q?.id)})
onShow(()=>session.run(async()=>{
  gift.value=undefined
  await session.refresh()
  gift.value=await api<Gift>('/gifts/'+id)
}))
</script>
<template>
  <view class="pad">
    <view v-if="gift" class="card detail">
      <swiper class="hero" :indicator-dots="gift.images.length>1">
        <swiper-item v-for="refId in gift.images" :key="refId">
          <image class="hero" mode="aspectFill" :src="base+'/files/'+refId"/>
        </swiper-item>
      </swiper>
      <view class="info">
        <view class="row between"><text class="name large grow">{{gift.name}}</text><text class="status">{{gift.giftStatus}}</text></view>
        <view class="sub">{{gift.conditionLevel}} · {{gift.category}} · 同学 {{gift.nickname}}</view>
        <view class="desc">{{gift.description}}</view>
        <view class="rule">免费领取，按有效申请先后分配。获选后可与赠送者约定线下交接。</view>
      </view>
    </view>
    <view v-else class="empty">{{session.busy?'加载中…':'赠品暂不可见，请返回广场'}}</view>
  </view>
</template>
