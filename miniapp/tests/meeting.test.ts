import { test } from 'node:test'
import assert from 'node:assert/strict'
import { appointment, canConfirm, peer, type Handover } from '../src/meeting'
import { stamp } from '../src/records'

const h: Handover = {
  handoverId: 8,
  itemId: 1,
  sellerId: 1,
  applicantId: 2,
  donor: '林晓',
  recipient: '方晴',
  name: '台灯',
  images: [],
  planVersion: 3,
  proposerId: 1,
  appointmentStatus: '待确认',
  status: '待交接',
  arrangementMode: '平台预约',
}

test('仅允许待交接的预约相对方确认', () => {
  assert.equal(peer(h, 1), '方晴')
  assert.equal(peer(h, 2), '林晓')
  assert.equal(canConfirm(h, 1), false)
  assert.equal(canConfirm(h, 2), true)
  assert.equal(canConfirm(h, 3), false)
  assert.equal(canConfirm({ ...h, status: '已取消' }, 2), false)
  assert.equal(canConfirm({ ...h, appointmentStatus: '已确认' }, 2), false)
})
test('预约保留北京时间与当前版本，清除地址两侧空格', () => {
  const p = appointment('2099-01-01', '16:30', ' 图书馆 ', 3)
  assert.equal(p.meetingTime, '2099-01-01T16:30:00+08:00')
  assert.equal(p.meetingPlace, '图书馆')
  assert.equal(p.planVersion, 3)
  assert.equal(stamp(p.meetingTime), '2099-01-01 16:30')
})
test('拒绝过去时间和空白地点', () => {
  assert.throws(() => appointment('2000-01-01', '16:30', '图书馆', 0))
  assert.throws(() => appointment('2099-01-01', '16:30', '  ', 0))
})
