export type Claim = {
  applicationId: number
  listingId: number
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
