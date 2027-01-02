/**
 * 解析 AI 输出的复习卡片 / 自测题 JSON 数组（纯函数，无外部依赖，便于单测）。
 * 兼容模型在 JSON 外包裹 ```json ... ``` 代码块或前后附带说明文字的常见情况。
 */

export function extractJsonArrayText(raw) {
  if (!raw || typeof raw !== 'string') return ''
  const fenced = /```(?:json)?\s*([\s\S]*?)```/i.exec(raw)
  const src = fenced ? fenced[1].trim() : raw.trim()
  const start = src.indexOf('[')
  const end = src.lastIndexOf(']')
  if (start < 0 || end <= start) return ''
  return src.slice(start, end + 1)
}

/** 解析复习卡片：返回 [{ front, back, selected: true }] */
export function parseFlashcardsFromAi(raw) {
  const jsonText = extractJsonArrayText(raw)
  if (!jsonText) return []
  try {
    const arr = JSON.parse(jsonText)
    if (!Array.isArray(arr)) return []
    const out = []
    for (const item of arr) {
      if (!item || typeof item !== 'object') continue
      const front = String(item.front ?? item.question ?? item.q ?? '').trim()
      const back = String(item.back ?? item.answer ?? item.a ?? '').trim()
      if (!front || !back) continue
      out.push({ front: front.slice(0, 200), back: back.slice(0, 600), selected: true })
      if (out.length >= 8) break
    }
    return out
  } catch {
    return []
  }
}

/**
 * 解析自测题：返回规范化的单选题数组，可直接交互作答或一键入个人题库。
 * [{ stem, options: [{ label, content, isCorrect }], answer, analysis, quote, picked: '' }]
 */
export function parseQuizFromAi(raw) {
  const jsonText = extractJsonArrayText(raw)
  if (!jsonText) return []
  try {
    const arr = JSON.parse(jsonText)
    if (!Array.isArray(arr)) return []
    const out = []
    const LABELS = ['A', 'B', 'C', 'D', 'E', 'F']
    for (const item of arr) {
      if (!item || typeof item !== 'object') continue
      const stem = String(item.stem ?? item.content ?? item.question ?? '').trim()
      const rawOpts = Array.isArray(item.options) ? item.options : []
      if (!stem || rawOpts.length < 2) continue
      const ansLetter = String(item.answer ?? '').trim().toUpperCase().replace(/[^A-F]/g, '').slice(0, 1)
      const options = rawOpts.slice(0, 6).map((opt, idx) => {
        const label = LABELS[idx]
        if (typeof opt === 'object' && opt) {
          const optLabel = String(opt.label || label).trim().toUpperCase() || label
          return {
            label: optLabel,
            content: String(opt.content ?? opt.text ?? '').trim(),
            isCorrect: opt.isCorrect === true || optLabel === ansLetter,
          }
        }
        const cleaned = String(opt || '').replace(/^[A-Fa-f][.、:：\s]+/, '').trim()
        return { label, content: cleaned, isCorrect: label === ansLetter }
      }).filter((o) => o.content)
      if (options.length < 2) continue
      const correct = options.find((o) => o.isCorrect) || options[0]
      correct.isCorrect = true
      out.push({
        stem: stem.slice(0, 400),
        options,
        answer: correct.label,
        analysis: String(item.analysis ?? item.explanation ?? '').trim().slice(0, 500),
        quote: String(item.quote ?? item.sourceQuote ?? '').trim().slice(0, 200),
        picked: '',
      })
      if (out.length >= 6) break
    }
    return out
  } catch {
    return []
  }
}
