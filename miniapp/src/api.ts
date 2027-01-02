import { defineStore } from 'pinia'
import { ref } from 'vue'

const campus = import.meta.env.VITE_CAMPUS === 'true'
export const local = !campus && import.meta.env.VITE_GIFT_LOCAL === 'true'
let origin = import.meta.env.VITE_API_ORIGIN || ''
// #ifdef MP-WEIXIN
if (!origin && local) origin = 'http://127.0.0.1:8080'
// #endif
export const base = origin + '/api/v1'
export const categories = ['学习资料', '数码电器', '生活用品', '其他']
export const levels = ['全新', '九成新', '八成新', '有使用痕迹']
export type Gift = {
  itemId: number
  listingId: number
  sellerId: number
  nickname: string
  name: string
  images: string[]
  category: string
  description: string
  conditionLevel: string
  giftStatus: string
  contentVersion: number
  canApply?: boolean
  reviewReason?: string
  visibilityStatus: string
  claimCount: number
}
type Profile = { id: number; nickname: string; moderator: boolean; eligible: boolean }
type Result<T> = { code: number; msg: string; data: T }
type Method = 'POST' | 'PUT' | 'GET'
type Params = Record<string, unknown>

export function token() {
  return local ? uni.getStorageSync('gift.local') || '' : uni.getStorageSync('accessToken') || ''
}
export const auth = (): Record<string, string> => (token() ? { Authorization: 'Bearer ' + token() } : {})
export const requestKey = () => Date.now().toString(36) + '-' + Math.random().toString(36).slice(2)
export const toast = (title: string) => uni.showToast({ title, icon: 'none', duration: 2200 })
export const go = (page: string, id = 0) => uni.navigateTo({ url: '/pages/gift/' + page + '?id=' + id })
export const tab = (page: string) => uni.switchTab({ url: '/pages/gift/' + page })
export const ask = (title: string, content: string) =>
  new Promise<boolean>((resolve) =>
    uni.showModal({
      title,
      content,
      confirmColor: '#606e37',
      success: (r) => resolve(r.confirm),
      fail: () => resolve(false),
    }),
  )

export function api<T>(
  path: string,
  method: Method = 'GET',
  data?: Params,
  key = requestKey(),
): Promise<T> {
  const header: Record<string,string> = { ...auth(), ...(method === 'GET' ? {} : { 'Idempotency-Key': key }) }
  return new Promise((resolve, reject) => {
    function attempt(retry: boolean) {
      uni.request({
        url: base + path,
        method,
        data,
        timeout: 12000,
        header,
        success: (r) => {
          const body = r.data as Result<T>
          if (campus && r.statusCode === 401 && header.Authorization === 'Bearer ' + token()) {
            uni.removeStorageSync('accessToken')
            uni.switchTab({url:'/pages/user/index'})
          }
          if (r.statusCode === 200 && body.code === 0) resolve(body.data)
          else reject(new Error(body.msg || '请求失败，请刷新后再试'))
        },
        fail: () => {
          // The original write may have committed before its response was lost.
          if (retry && method !== 'GET') attempt(false)
          else reject(new Error('无法连接服务，请刷新后核对结果'))
        },
      })
    }
    attempt(true)
  })
}

export const useSession = defineStore('gift', () => {
  const me = ref<Profile>()
  const busy = ref(false)
  async function refresh() {
    const before = token()
    me.value = undefined
    if (before) {
      const p = await api<Profile>('/gift-profile')
      if (token() === before) me.value = p
    }
  }
  function choose() {
    if (campus) {
      uni.switchTab({url:'/pages/user/index'})
      return
    }
    if (!local) return toast('请先在个人中心登录并完成校园认证')
    uni.showActionSheet({
      itemList: ['访客', '林晓', '陈屿', '方晴', '周宁', '审核员'],
      success: async (r) => {
        uni.setStorageSync('gift.local', r.tapIndex ? 'local-' + r.tapIndex : '')
        uni.reLaunch({ url: '/pages/gift/index' })
      },
    })
  }
  async function run(action: () => Promise<void>) {
    if (busy.value) return
    busy.value = true
    try {
      await action()
    } catch (e) {
      if (!String((e as { errMsg?: string }).errMsg).includes('cancel'))
        toast((e as Error).message || '操作失败，请重试')
    } finally {
      busy.value = false
    }
  }
  return { me, busy, refresh, choose, run }
})

export function useList<T>(path: string, filters: () => Params = () => ({})) {
  const rows = ref<T[]>([]) as import('vue').Ref<T[]>
  const loading = ref(false),
    more = ref(false),
    error = ref('')
  let seq = 0
  async function load(append = false) {
    if (append && (loading.value || !more.value)) return
    const current = ++seq
    loading.value = true
    error.value = ''
    if (!append) rows.value = []
    try {
      const result = await api<{ items: T[]; total: number }>(path, 'GET', {
        ...filters(),
        page: 1 + rows.value.length / 12,
        size: 12,
      })
      if (current !== seq) return
      rows.value = rows.value.concat(result.items)
      more.value = rows.value.length < result.total
    } catch (e) {
      if (current === seq) error.value = (e as Error).message
    } finally {
      if (current === seq) loading.value = false
    }
  }
  return { rows, loading, error, more, load }
}
