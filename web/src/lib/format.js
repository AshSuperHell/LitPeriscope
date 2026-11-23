export const WEEKDAYS = ['周一', '周二', '周三', '周四', '周五', '周六', '周日']

/** "08:00" → 480（分钟） */
export function minutes(hm) {
  const [h, m] = String(hm || '').split(':')
  return (Number(h) || 0) * 60 + (Number(m) || 0)
}

/** 现在几点（分钟）。以设备本地时间为准，和原生一致。 */
export function nowMinutes() {
  const d = new Date()
  return d.getHours() * 60 + d.getMinutes()
}

/** 480 → "08:00" */
export function hhmm(min) {
  const h = Math.floor(min / 60)
  const m = min % 60
  return `${String(h).padStart(2, '0')}:${String(m).padStart(2, '0')}`
}

/** 还剩多少分钟 → "42 分钟" / "1 小时 5 分" */
export function spanLabel(min) {
  const m = Math.max(0, Math.round(min))
  if (m < 60) return `${m} 分钟`
  const h = Math.floor(m / 60)
  const r = m % 60
  return r === 0 ? `${h} 小时` : `${h} 小时 ${r} 分`
}

/** "2026-11-22" → { md: "11月22日", day: 22 } */
export function splitDate(iso) {
  const [, m, d] = String(iso || '').split('-')
  return { md: `${Number(m)}月${Number(d)}日`, day: Number(d), month: Number(m) }
}

/** 课程名 → 色相环下标。同一门课永远同一个颜色。 */
export function courseTone(name) {
  let hash = 0
  for (const ch of String(name || '')) hash = (hash * 31 + ch.codePointAt(0)) % 1000
  return (hash % 6) + 1
}

/** 分数分档：>=90 优秀、<60 不及格，其余中性。 */
export function scoreTone(score) {
  if (score == null || Number.isNaN(score)) return ''
  if (score >= 90) return 'high'
  if (score < 60) return 'low'
  return ''
}
