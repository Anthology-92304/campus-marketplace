const base = import.meta.env.VITE_RECYCLE_API || 'http://127.0.0.1:8083/api/v1/recycle'
const pending = new Map<string,string>()

export function request<T>(path:string, data?:Record<string,unknown>):Promise<T> {
  return new Promise((resolve,reject) => {
    const token = uni.getStorageSync('accessToken')
    if (!token) return reject(new Error('请返回用户中心重新登录'))
    const header:Record<string,string> = { Authorization:'Bearer '+token }
    const op = path + JSON.stringify(data)
    if (data) {
      // Retain the key on transport failure so retries cannot create a second application.
      const key = pending.get(op) || Date.now().toString(36)+'-'+Math.random().toString(36).slice(2)
      header['Idempotency-Key'] = key
      pending.set(op,key)
    }
    uni.request({
      url:base+path, method:data?'POST':'GET', data, header,
      success(res) {
        if (res.statusCode < 500) pending.delete(op)
        if (res.statusCode === 401 && uni.getStorageSync('accessToken') === token) uni.removeStorageSync('accessToken')
        const result = res.data as {msg:string,code:number,data:T}
        if (res.statusCode !== 200 || result?.code !== 0) reject(new Error(result?.msg || '操作失败，请刷新后重试'))
        else resolve(result.data)
      },
      fail() { reject(new Error('无法连接回收服务，请检查网络后重试')) }
    })
  })
}
