<script setup lang="ts">
import { ref } from 'vue'
import { onShow, onReachBottom } from '@dcloudio/uni-app'
import Account from '../../components/Account.vue'
import ListEnd from '../../components/ListEnd.vue'
import { base, categories, go, useList, useSession, type Gift } from '../../api'

const session = useSession()
const keyword = ref(''),
  category = ref('全部'),
  query = ref('')
const { rows, more, loading, error, load } = useList<Gift>('/gifts', () => ({
  keyword: query.value,
  category: category.value === '全部' ? '' : category.value,
}))
function clearSearch(c: string) {
  keyword.value = ''
  select(c)
}
function select(c: string) {
  category.value = c
  query.value = keyword.value.trim()
  load()
}
onShow(() => {
  session.run(session.refresh)
  load()
})
onReachBottom(() => load(true))
</script>
<template>
  <view class="pad market">
    <image class="scenery" src="/static/field.jpg" mode="aspectFill" />
    <view class="content">
      <Account />
      <view class="row search">
        <uni-icons type="search" color="#68704c" size="19" />
        <input
          v-model="keyword"
          class="grow"
          placeholder="搜索想领取的物品"
          confirm-type="search"
          @confirm="select(category)"
        />
        <button
          v-if="keyword"
          class="clear"
          @tap="clearSearch(category)"
        >
          ×
        </button>
        <button class="open" @tap="select(category)">搜索</button>
      </view>
      <view class="row filters">
        <button
          v-for="c in ['全部', ...categories]"
          :key="c"
          class="filter"
          :class="{ selected: c === category }"
          @tap="select(c)"
        >
          {{ c }}
        </button>
      </view>
      <view v-for="g in rows" :key="g.listingId" class="row card listing" @tap="go('detail', g.listingId)">
        <image class="thumb" mode="aspectFill" :src="base + '/files/' + g.images[0]" />
        <view class="grow">
          <view class="name ellipsis">{{ g.name }}</view>
          <view class="sub">{{ g.conditionLevel }} · {{ g.category }}</view>
          <view class="row between by"
            ><text>同学 {{ g.nickname }}</text
            ><text class="open">{{ g.giftStatus }}</text></view
          >
        </view>
      </view>
      <ListEnd
        :loading="loading"
        :error="error"
        :empty="!rows.length"
        :more="more"
        label="没有匹配的赠品"
        @reload="load()"
        @next="load(true)"
      />
      <button
        v-if="!loading && !rows.length && !error"
        class="secondary"
        @tap="clearSearch('全部')"
      >
        清除筛选
      </button>
    </view>
    <button v-if="!session.me || session.me.eligible" class="fab row" @tap="session.me ? go('edit') : session.choose()">
      <image src="/static/add1.png" />发布赠品
    </button>
  </view>
</template>
