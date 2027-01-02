/**
 * 共享空间 & 文档安全属性（禁止复制 / 防截屏录屏 / 强制个人水印 / 禁止导出）的纯逻辑模块。
 *
 * 从 DocShareWorkspace.vue 拆出，减轻大文件体积，同时让空间继承与文档级叠加规则可独立单测。
 */

export const EMPTY_SECURITY = () => ({
  noCopy: false,
  noCapture: false,
  watermark: false,
  noExport: false,
})

export function hasAnySecurity(obj) {
  return !!(obj && (obj.noCopy || obj.noCapture || obj.watermark || obj.noExport))
}

export function formatSecuritySummary(obj) {
  if (!obj) return ''
  const tags = []
  if (obj.noCopy) tags.push('禁止复制')
  if (obj.noCapture) tags.push('防截屏/录屏')
  if (obj.watermark) tags.push('个人水印')
  if (obj.noExport) tags.push('禁止导出')
  return tags.join(' · ')
}

export function buildActiveDocSecurity(doc, space) {
  const spaceActive = hasAnySecurity(space)
  return {
    noCopy: !!doc?.noCopy,
    noCapture: !!doc?.noCapture,
    watermark: !!doc?.watermark,
    noExport: !!doc?.noExport,
    fromSpace: !!(
      doc?.spaceNoCopy ||
      doc?.spaceNoCapture ||
      doc?.spaceWatermark ||
      doc?.spaceNoExport ||
      spaceActive
    ),
  }
}

export function applyDocSecuritySnapshot(obj, data) {
  if (!obj || !data) return
  obj.noCopy = !!data.noCopy
  obj.noCapture = !!data.noCapture
  obj.watermark = !!data.watermark
  obj.noExport = !!data.noExport
  if ('docNoCopy' in data) obj.docNoCopy = !!data.docNoCopy
  if ('docNoCapture' in data) obj.docNoCapture = !!data.docNoCapture
  if ('docWatermark' in data) obj.docWatermark = !!data.docWatermark
  if ('docNoExport' in data) obj.docNoExport = !!data.docNoExport
  if ('spaceNoCopy' in data) obj.spaceNoCopy = !!data.spaceNoCopy
  if ('spaceNoCapture' in data) obj.spaceNoCapture = !!data.spaceNoCapture
  if ('spaceWatermark' in data) obj.spaceWatermark = !!data.spaceWatermark
  if ('spaceNoExport' in data) obj.spaceNoExport = !!data.spaceNoExport
}

/** 空间安全策略变更后，按「文档自有 ∪ 空间继承」即时同步到文档对象 */
export function syncSpaceSecurityOnDoc(doc, spaceData) {
  if (!doc || !spaceData) return
  const ownCopy = 'docNoCopy' in doc ? !!doc.docNoCopy : !!doc.noCopy
  const ownCap = 'docNoCapture' in doc ? !!doc.docNoCapture : !!doc.noCapture
  const ownWm = 'docWatermark' in doc ? !!doc.docWatermark : !!doc.watermark
  const ownExp = 'docNoExport' in doc ? !!doc.docNoExport : !!doc.noExport
  doc.spaceNoCopy = !!spaceData.noCopy
  doc.spaceNoCapture = !!spaceData.noCapture
  doc.spaceWatermark = !!spaceData.watermark
  doc.spaceNoExport = !!spaceData.noExport
  doc.noCopy = ownCopy || doc.spaceNoCopy
  doc.noCapture = ownCap || doc.spaceNoCapture
  doc.watermark = ownWm || doc.spaceWatermark
  doc.noExport = ownExp || doc.spaceNoExport
}

/** 打开文档安全属性弹窗时拆分「空间继承状态」与「文档自身开关表单」 */
export function buildDocSecurityForm(src, space) {
  const sCopy = src && 'spaceNoCopy' in src ? !!src.spaceNoCopy : !!space?.noCopy
  const sCap = src && 'spaceNoCapture' in src ? !!src.spaceNoCapture : !!space?.noCapture
  const sWm = src && 'spaceWatermark' in src ? !!src.spaceWatermark : !!space?.watermark
  const sExp = src && 'spaceNoExport' in src ? !!src.spaceNoExport : !!space?.noExport
  return {
    inherited: { noCopy: sCopy, noCapture: sCap, watermark: sWm, noExport: sExp },
    form: {
      noCopy: src && 'docNoCopy' in src ? !!src.docNoCopy : (!!src?.noCopy && !sCopy),
      noCapture: src && 'docNoCapture' in src ? !!src.docNoCapture : (!!src?.noCapture && !sCap),
      watermark: src && 'docWatermark' in src ? !!src.docWatermark : (!!src?.watermark && !sWm),
      noExport: src && 'docNoExport' in src ? !!src.docNoExport : (!!src?.noExport && !sExp),
    },
  }
}
