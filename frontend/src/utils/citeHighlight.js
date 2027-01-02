/**
 * AI 引用定位与段落高亮工具：
 *  - extractHighlightAnchor：纯函数（可直接在 Node 单测），从引用摘要中提取干净的锚点片段用于 URL ?hl=。
 *  - highlightPassageInRoot / clearCiteHighlight：在阅读页正文 DOM 中定位并高亮对应片段，自动滚动到视野中央。
 */

/** 从引用 snippet 提取适合做文本定位的锚点（剥首尾省略号与多余空白，取前 24 个字符，太短返回空串） */
export function extractHighlightAnchor(snippet) {
  if (!snippet || typeof snippet !== 'string') return ''
  let s = snippet
    .replace(/^[….\s·•\-—]+/, '')
    .replace(/[….\s]+$/, '')
    .replace(/\s+/g, ' ')
    .trim()
  if (s.length < 4) return ''
  // 优先截取到第一个句末标点前（若长度足够），避免跨段落换行导致单文本节点不命中
  const punct = s.search(/[。！？!?\n]/)
  if (punct >= 8 && punct <= 32) {
    s = s.slice(0, punct).trim()
  } else if (s.length > 26) {
    s = s.slice(0, 26).trim()
  }
  return s.length >= 4 ? s : ''
}

/** 清除正文内已有的引用高亮标记并合并相邻文本节点 */
export function clearCiteHighlight(rootEl) {
  if (!rootEl || typeof rootEl.querySelectorAll !== 'function') return
  rootEl.querySelectorAll('mark.cite-hl').forEach((m) => {
    const parent = m.parentNode
    if (!parent) return
    parent.replaceChild(document.createTextNode(m.textContent || ''), m)
    parent.normalize()
  })
}

/**
 * 在 rootEl 内查找 anchor 对应的文本并包成 <mark class="cite-hl"> 后滚入视口中央。
 * 若整串被内联标签（如 <strong>/<code>）切开，则自动降级为前 16/10 字前缀匹配。
 */
export function highlightPassageInRoot(rootEl, rawAnchor) {
  clearCiteHighlight(rootEl)
  const anchor = String(rawAnchor || '').replace(/\s+/g, ' ').trim()
  if (!rootEl || anchor.length < 4 || typeof document === 'undefined') {
    return { found: false, text: '' }
  }
  const probes = [anchor]
  if (anchor.length > 16) probes.push(anchor.slice(0, 16).trim())
  if (anchor.length > 10) probes.push(anchor.slice(0, 10).trim())

  const nodes = []
  const walker = document.createTreeWalker(rootEl, NodeFilter.SHOW_TEXT, {
    acceptNode(node) {
      if (!node.textContent || !node.textContent.trim()) return NodeFilter.FILTER_REJECT
      const p = node.parentNode && node.parentNode.nodeName
      if (p === 'SCRIPT' || p === 'STYLE' || p === 'MARK') return NodeFilter.FILTER_REJECT
      return NodeFilter.FILTER_ACCEPT
    }
  })
  let cur
  while ((cur = walker.nextNode())) nodes.push(cur)

  for (const probe of probes) {
    if (probe.length < 4) continue
    const lowerProbe = probe.toLowerCase()
    for (const textNode of nodes) {
      const raw = textNode.textContent || ''
      const idx = raw.toLowerCase().indexOf(lowerProbe)
      if (idx < 0) continue
      const end = idx + probe.length
      const frag = document.createDocumentFragment()
      if (idx > 0) frag.appendChild(document.createTextNode(raw.slice(0, idx)))
      const mark = document.createElement('mark')
      mark.className = 'cite-hl'
      mark.textContent = raw.slice(idx, end)
      frag.appendChild(mark)
      if (end < raw.length) frag.appendChild(document.createTextNode(raw.slice(end)))
      textNode.parentNode.replaceChild(frag, textNode)
      try {
        mark.scrollIntoView({ behavior: 'smooth', block: 'center' })
      } catch { /* JSDOM / 旧环境忽略 */ }
      return { found: true, text: mark.textContent || probe }
    }
  }
  return { found: false, text: '' }
}
