import { test } from 'node:test'
import assert from 'node:assert/strict'
import { reviewCommand, canEditGift } from '../src/records'
import { appointmentSummary } from '../src/meeting'

test('审核和限制展示绑定版本，各自校验状态与理由', () => {
  const pending = { contentVersion: 3, visibilityStatus: '待审核' }
  const published = { ...pending, visibilityStatus: '已公开' }
  assert.deepEqual(reviewCommand(pending, '通过', '旧文本'), { contentVersion: 3, decision: '通过' })
  assert.throws(() => reviewCommand(pending, '停止展示', '异常'), /状态/)
  assert.throws(() => reviewCommand(published, '驳回', '异常'), /状态/)
  assert.throws(() => reviewCommand(pending, '驳回', '  '), /原因/)
  assert.throws(() => reviewCommand(published, '停止展示', ' '), /原因/)
  assert.deepEqual(reviewCommand(published, '停止展示', ' 非法内容 '),
    { contentVersion: 3, decision: '停止展示', reason: '非法内容' })
})

test('存在历史申请或停止展示后不提供编辑入口', () => {
  const card = { giftStatus: '开放申请', visibilityStatus: '已公开', claimCount: 0 }
  assert.equal(canEditGift(card), true)
  assert.equal(canEditGift({ ...card, claimCount: 1 }), false)
  assert.equal(canEditGift({ ...card, visibilityStatus: '停止展示' }), false)
  assert.equal(canEditGift({ ...card, giftStatus: '未开放', visibilityStatus: '已退回' }), true)
})

test('已交付终止预约和取消交接使用不同的说明', () => {
  assert.equal(appointmentSummary({ appointmentStatus: '已取消', appointmentEndReason: '已交付' }),
    '已交付，未确认的预约已结束')
  assert.equal(appointmentSummary({ appointmentStatus: '已确认' }), '已确认')
  assert.equal(appointmentSummary({ appointmentStatus: '已取消', appointmentEndReason: '交接已取消' }),
    '交接已取消')
})
