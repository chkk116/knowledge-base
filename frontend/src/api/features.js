import api from './request'

// 核心维护 · 功能开关
export const listFeatures = () => api.get('/admin/features')

// 批量开关状态（featureKey → { enabled, closeMode, ... }）：
// 路由守卫、App.vue、CommandPalette.vue 启动时都会读取同一份开关表，
// 用单飞 + 结果缓存去重，避免首屏并发连发 3 次 GET /api/admin/features/map（体验检查 #8）。
// 失败绝不写入结果缓存，避免弱网/未登录瞬间锁死整场会话。
let cachedMapRes = null
let mapInFlight = null

export function resetFeatureMapCache() {
  cachedMapRes = null
  mapInFlight = null
}

export const featureMap = (force = false) => {
  if (force) resetFeatureMapCache()
  if (cachedMapRes) return Promise.resolve(cachedMapRes)
  if (!mapInFlight) {
    mapInFlight = api.get('/admin/features/map')
      .then((res) => {
        cachedMapRes = res
        return res
      })
      .finally(() => {
        mapInFlight = null
      })
  }
  return mapInFlight
}

// 编辑单个功能的完整维护状态（enabled + 维护公告 + 预计恢复时间 + 跳转后台页）
export const updateFeature = (key, payload) =>
  api.put('/admin/features/' + key, payload).then((res) => {
    resetFeatureMapCache()
    return res
  })
