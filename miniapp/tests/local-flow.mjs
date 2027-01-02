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

const moderator = await request(5, '/gift-profile')
assert.equal(moderator.moderator, true)
assert.equal(moderator.eligible, false)
const file = new FormData()
file.append(
  'file',
  new Blob([await readFile(new URL('../src/static/field.jpg', import.meta.url))], { type: 'image/jpeg' }),
  'field.jpg',
)
const { ref, type, size, previewUrl } = await request(1, '/files', file)
assert.equal(type, 'image/png')
assert.ok(size > 0)
assert.equal(previewUrl, '/api/v1/files/' + ref)
const { listingId, itemId, contentVersion } = await request(1, '/gifts', {
  name: '风景明信片',
  description: '未使用',
  category: '其他',
  conditionLevel: '全新',
  images: [ref],
})
const gift = '/gifts/' + listingId
await request(0, gift, undefined, 404)
const reviewPath = '/gift-reviews/' + listingId
const approve = { contentVersion, decision: '通过' }
assert.ok((await request(5, '/gift-reviews')).items.some((g) => g.listingId === listingId))
const approved = await request(5, reviewPath, approve)
assert.deepEqual(await request(5, reviewPath, approve), approved)
assert.ok((await request(5, '/gift-reviews?visibilityStatus=已公开')).items.some((g) => g.listingId === listingId))
assert.equal((await request(2, gift)).canApply, true)
await request(5, '/claims', { listingId }, 403)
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
assert.equal((await request(2, h)).actions.confirm, false)
assert.equal((await request(1, h)).actions.confirm, true)
await request(1, h + '/confirm', { planVersion: plan.planVersion })
await request(5, reviewPath, { contentVersion, decision: '停止展示', reason: '描述需要核实' })
await request(0, gift, undefined, 404)
assert.equal((await request(1, h)).actions.complete, true)
await request(2, h + '/complete', {}, 403)
assert.equal((await request(1, h + '/complete', {})).status, '已完成')
assert.equal(
  (await request(3, '/claims/mine')).items.find((c) => c.listingId === listingId).status,
  '未获选',
)
assert.ok((await request(2, '/gift-notices')).total > 0)
assert.equal((await request(2, h)).actions.sendMessage, false)
assert.equal((await request(2, messages)).items[0].body, '明天见')
await request(2, messages, { body: '交接已结束' }, 409)
file.set('purpose', 'evidence')
file.set('targetId', String(handoverId))
await request(3, '/files', file, 403)
const proof = await request(2, '/files', file)
const preview = (actor) => fetch(new URL(proof.previewUrl, address), {
  headers: { Authorization: 'Bearer local-' + actor },
})
assert.equal((await preview(1)).status, 403)
assert.equal((await preview(2)).status, 200)
const report = await request(2, '/complaints', {
  targetType: '赠送交接', targetId: handoverId, reason: '描述不符',
  description: '实际有折痕', evidence: [proof.ref],
})
assert.ok(report.complaintId > 0)
console.log('PASS upload, review, queue, privacy, chat, plan, restriction, delivery, notifications and complaint', {
  listingId,
  handoverId,
})
