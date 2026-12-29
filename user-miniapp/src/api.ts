const base = import.meta.env.VITE_USER_API || 'http://127.0.0.1:8081/api/v1'

function header() {
  const key = Date.now().toString(36) + '-' + Math.random().toString(36).slice(2)
  const token = uni.getStorageSync('accessToken')
  return { 'Idempotency-Key':key, ...(token ? { Authorization: 'Bearer ' + token } : {}) }
}

export function request(path: string, method: 'GET'|'POST'|'DELETE'|'PUT' = 'GET', data?: Record<string,string|string[]>, headers: Record<string,string> = {}) {
  return new Promise<any>((resolve, reject) => {
    uni.request({
      url: base + path, method, data, header: {...header(), ...headers},
      success(res) {
        const value = res.data as any
        if (res.statusCode === 401) uni.removeStorageSync('accessToken')
        if (res.statusCode >= 400) reject(new Error(value?.msg || '操作失败，请检查输入'))
        else resolve(value.data)
      },
      fail() { reject(new Error('无法连接用户服务')) }
    })
  })
}

export async function upload(path: string, filePath: string, formData: Record<string,string>) {
  const endpoint = path === '/auth/recoveries' ? '/auth/recovery-materials' : '/me/verification-materials'
  const materialId = await uploadMaterial(endpoint,filePath,endpoint.startsWith('/auth/') ? {challengeId:formData.challengeId} : {})
  return request(path,'POST',{...formData,materialIds:[materialId]})
}

function uploadMaterial(path: string, filePath: string, formData: Record<string,string>): Promise<string> {
  return new Promise<string>((resolve, reject) => {
    uni.uploadFile({
      url: base + path, header: header(), filePath, name: 'material', formData,
      success(res) {
        try {
          const value = JSON.parse(res.data)
          if (res.statusCode >= 400) reject(new Error(value.msg || '提交失败'))
          else resolve(value.data.materialId)
        } catch { reject(new Error('请检查材料大小和格式')) }
      },
      fail() { reject(new Error('图片上传失败')) }
    })
  })
}
