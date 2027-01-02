<script setup lang="ts">
import { ref } from 'vue'
import { onLoad, onShow, onHide, onUnload } from '@dcloudio/uni-app'
import { api, useSession } from '../../api'
import { peer, type HandoverDetail } from '../../meeting'
import { stamp } from '../../records'
type Message = { id: number; body: string; senderId: number; createdAt: string }
const session = useSession(),
  h = ref<HandoverDetail>(),
  messages = ref<Message[]>([]),
  text = ref(''),
  limit = ref(1),
  more = ref(false)
let path = '',
  timer: ReturnType<typeof setInterval> | undefined,
  seq = 0
function earlier() {
  limit.value++
  session.run(read)
}
async function read() {
  const n = ++seq
  const pages: Message[] = []
  let total = 0
  for (let page = 1; page <= limit.value; page++) {
    const res = await api<{ items: Message[]; total: number }>(path, 'GET', { page, size: 30 })
    pages.push(...res.items)
    total = res.total
  }
  if (seq !== n) return
  more.value = pages.length < total
  messages.value = pages.reverse()
}
function stop() {
  clearInterval(timer)
}
function start() {
  stop()

  timer = setInterval(() => {
    if (path && !session.busy) read().catch(stop)
  }, 6000)
}
onShow(start)
onHide(stop)
onUnload(stop)
onLoad((q) =>
  session.run(async () => {
    const handoverId = Number(q?.id)
    const info = (h.value = await api<HandoverDetail>('/handovers/' + handoverId))
    const conversationId =
      info.conversationId ||
      (
        await api<{ conversationId: number }>('/conversations', 'POST', {
          handoverId,
          itemId: info.itemId,
          conversationType: '赠送',
        })
      ).conversationId
    path = '/conversations/' + conversationId + '/messages'
    await read()
  }),
)
function send() {
  if (!h.value?.actions.sendMessage || !text.value.trim()) return
  session.run(async () => {
    await api(path, 'POST', { body: text.value.trim() })
    text.value = ''
    await read()
  })
}
</script>
<template>
  <view v-if="h" class="pad">
    <view class="card">
      <view class="name">{{ peer(h, session.me?.id) }} · {{ h.name }}</view>
      <view class="rule">会话仅双方可见，预约确认和交付请在交接页操作。</view>
      <button
        v-if="more"
        class="secondary actions"
        @tap="earlier"
      >
        更早消息
      </button>
      <view
        v-for="m in messages"
        :key="m.id"
        class="message"
        :class="{ self: m.senderId === session.me?.id }"
      >
        <view class="hint">{{ stamp(m.createdAt) }}</view
        ><text class="bubble">{{ m.body }}</text>
      </view>
      <view v-if="!messages.length && h.actions.sendMessage" class="end">发条消息商量交接吧</view>
      <view v-if="h.actions.sendMessage" class="row compose">
        <input
          v-model="text"
          class="grow input"
          :maxlength="500"
          placeholder="输入消息"
          confirm-type="send"
          @confirm="send"
        />
        <button class="mini" :disabled="!path || session.busy" @tap="send">发送</button>
      </view>
      <view v-else class="hint">当前仅可查看历史消息</view>
    </view>
  </view>
</template>
