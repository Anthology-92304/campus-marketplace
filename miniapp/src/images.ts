import { auth, base, requestKey } from './api'
export async function choose(targetId?: number) {
  const result = await uni.chooseImage({
    count: 1,
    sizeType: ['compressed'],
    sourceType: ['album', 'camera'],
  })
  const file = Array.isArray(result.tempFiles) ? result.tempFiles[0] : result.tempFiles
  if (file?.size > 2 * 1024 * 1024) throw new Error('请选择不超过 2 MB 的图片')
  const path = result.tempFilePaths[0]
  const ref = await new Promise<string>((resolve, reject) =>
    uni.uploadFile({
      url: base + '/files',
      filePath: path,
      name: 'file',
      formData: targetId === undefined ? { purpose: 'gift' } : { purpose: 'evidence', targetId },
      header: { ...auth(), 'Idempotency-Key': requestKey() },
      success: (r) => {
        try {
          const value = JSON.parse(r.data)
          if (value.code === 0) resolve(value.data.ref)
          else reject(new Error(value.msg || '图片上传失败'))
        } catch {
          reject(new Error('图片上传失败，请检查大小'))
        }
      },
      fail: () => reject(new Error('上传失败，请重新选择图片')),
    }),
  )
  return { path, ref }
}

export async function privatePhoto(ref: string) {
  const res = await uni.downloadFile({ url: base + '/files/' + ref, header: auth() })
  if (res.statusCode !== 200) throw new Error('图片暂不可用')
  return res.tempFilePath
}
