export type Handover = {
  handoverId: number
  itemId: number
  sellerId: number
  applicantId: number
  name: string
  images: string[]
  donor: string
  recipient: string
  status: string
  conversationId?: number
  meetingPlace?: string
  meetingTime?: string
  planVersion: number
  proposerId?: number
  appointmentStatus: string
  appointmentEndReason?: string
  cancelReason?: string
  arrangementMode: string
  finishTime?: string
}
export type HandoverDetail = Handover & {
  actions: Record<'propose' | 'confirm' | 'cancel' | 'complete' | 'chat' | 'sendMessage' | 'report', boolean>
}

export const peer = (h: Handover, user?: number) => (h.sellerId === user ? h.recipient : h.donor)
export const canConfirm = (h: Handover, user: number) =>
  h.status === '待交接' &&
  h.appointmentStatus === '待确认' &&
  h.proposerId !== user &&
  [h.sellerId, h.applicantId].includes(user)
export function appointment(date: string, time: string, place: string, planVersion: number) {
  const meetingTime = date + 'T' + time + ':00+08:00'
  if (!place.trim() || !(Date.parse(meetingTime) > Date.now())) throw new Error('请填写未来时间和交接地点')
  return { meetingTime, meetingPlace: place.trim(), planVersion }
}

export function appointmentSummary(plan: Pick<Handover, 'appointmentStatus' | 'appointmentEndReason'>) {
  if (plan.appointmentStatus !== '已取消') return plan.appointmentStatus
  if (plan.appointmentEndReason === '已交付') return '已交付，未确认的预约已结束'
  return plan.appointmentEndReason || '已取消'
}
