import api from './request'

// 用户端：上架软件列表 / 详情
export const listSoftware = (params = {}) => api.get('/software', { params })

// 管理端：软件库 CRUD（SOFTWARE_MANAGE）
export const adminListSoftware = (params = {}) => api.get('/admin/software', { params })
export const adminCreateSoftware = (d) => api.post('/admin/software', d)
export const adminUpdateSoftware = (id, d) => api.put('/admin/software/' + id, d)
export const adminToggleSoftware = (id, enabled) => api.post('/admin/software/' + id + '/toggle', { enabled })
export const adminDeleteSoftware = (id) => api.delete('/admin/software/' + id)

/** 上传安装包：走软件库专用上传接口（通用 /files/mine 只收图/音/视频/PDF，安装包会被 400） */
export const uploadSoftwareFile = (file, onProgress) => {
  const fd = new FormData()
  fd.append('file', file)
  return api.post('/admin/software/upload', fd, {
    timeout: 10 * 60 * 1000,
    onUploadProgress: (e) => { if (onProgress && e.total) onProgress(Math.round(e.loaded * 100 / e.total)) },
  })
}
