export type Claim = {
  applicationId: number
  listingId: number
  giftStatus?: string
  handoverId?: number
  nickname: string
  name: string
  submitTime: string
  status: string
  images: string[]
  reason?: string
  eligible: boolean
}
export function stamp(value?: string) {
  return value ? value.substring(0, 16).replace('T', ' ') : '尚未约定'
}

export type Decision = '通过' | '驳回' | '停止展示'

export function reviewCommand(
  gift: { visibilityStatus: string; contentVersion: number },
  decision: Decision,
  input = '',
) {
  const expected = decision === '停止展示' ? '已公开' : '待审核'
  if (gift.visibilityStatus !== expected) throw new Error('展示状态已变化，请刷新后再试')
  const version = { contentVersion: gift.contentVersion, decision }
  if (decision === '通过') return version
  const reason = input.trim()
  if (!reason) throw new Error('请填写处理原因')
  return { ...version, reason }
}

export function canEditGift(gift: { visibilityStatus: string; giftStatus: string; claimCount: number }) {
  return gift.claimCount === 0 && (gift.visibilityStatus === '已退回' ||
    (gift.visibilityStatus === '已公开' && gift.giftStatus === '开放申请'))
}
