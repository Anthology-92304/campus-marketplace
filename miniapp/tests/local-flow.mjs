// Run against a disposable local server. Creates one completed gift.
import { strict as assert } from 'node:assert'
import { randomUUID } from 'node:crypto'
import { readFile } from 'node:fs/promises'

const address = 'http://127.0.0.1:' + (process.env.GIFT_PORT || 8080) + '/api/v1'
async function request(user, path, payload, status = 200) {
  const upload = payload instanceof FormData
  const headers = { 'Idempotency-Key': randomUUID() }
  if (user) headers.Authorization = 'Bearer local-' + user
  if (payload && !upload) headers['Content-Type'] = 'application/json'
  const res = await fetch(address + path, {
    headers,
    method: payload ? 'POST' : 'GET',
    body: upload ? payload : JSON.stringify(payload),
  })
  const json = await res.json()
  assert.equal(res.status, status, path + ' ' + json.msg)
  return json.data
}

const file = new FormData()
file.append(
  'file',
  new Blob([await readFile(new URL('../src/static/field.jpg', import.meta.url))], { type: 'image/jpeg' }),
  'field.jpg',
)
const { ref } = await request(1, '/files', file)
const { listingId, itemId, contentVersion } = await request(1, '/gifts', {
  name: '风景明信片',
  description: '未使用',
  category: '其他',
  conditionLevel: '全新',
  images: [ref],
})
const gift = '/gifts/' + listingId
await request(0, gift, undefined, 404)
await request(5, '/gift-reviews/' + listingId, { contentVersion, decision: '通过' })
assert.equal((await request(2, gift)).canApply, true)
assert.equal((await fetch(address + '/files/' + ref)).status, 200)
const { applicationId } = await request(2, '/claims', { listingId })
await request(3, '/claims', { listingId })
assert.equal((await request(1, gift + '/claims')).total, 2)
const result = await request(1, gift + '/allocation', {})
assert.equal(result.applicationId, applicationId)
const handoverId = result.handoverId
const h = '/handovers/' + handoverId
await request(3, h, undefined, 403)
const { conversationId } = await request(2, '/conversations', {
  conversationType: '赠送',
  itemId,
  handoverId,
})
const messages = '/conversations/' + conversationId + '/messages'
await request(2, messages, { body: '明天见' })
assert.equal((await request(1, messages)).items[0].body, '明天见')
const plan = await request(2, h + '/plans', {
  meetingTime: '2099-03-05T12:00:00+08:00',
  meetingPlace: '图书馆',
  planVersion: 0,
})
await request(1, h + '/confirm', { planVersion: plan.planVersion })
await request(2, h + '/complete', {}, 403)
assert.equal((await request(1, h + '/complete', {})).status, '已完成')
assert.equal(
  (await request(3, '/claims/mine')).items.find((c) => c.listingId === listingId).status,
  '未获选',
)
assert.ok((await request(2, '/gift-notices')).total > 0)
console.log('PASS upload, review, queue, privacy, chat, plan, delivery and notifications', {
  listingId,
  handoverId,
})
