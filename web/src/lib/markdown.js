/**
 * 帮助文档用的最小 Markdown 渲染器。
 *
 * 与原生 `ui/Markdown.kt` 支持的语法**保持一致**，而不是"更完整"：同一份手册在两套界面里
 * 排版不同，用户换个版本就会觉得文档变了。这里有、那边没有的语法（或反过来），一律不加。
 *
 * 为什么不用 marked / markdown-it：手册只用到标题、列表、表格、引用、代码、行内强调这六样，
 * 引一个通用解析器要多 30KB 包体，还得自己配 sanitize —— 而"安全"这件事在这里有更简单的解法：
 * **先整体转义，再替换我们自己认识的标记**。文档里写 `<img onerror=...>` 只会显示成字面量。
 *
 * 输出是 HTML 字符串，由调用方 `v-html` 挂上去。所有文本都经过 escape，标签只由本文件生成，
 * 这是它敢用 v-html 的前提。
 */

const ESCAPES = { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }

function esc(text) {
  return String(text).replace(/[&<>"']/g, (c) => ESCAPES[c])
}

/** 行内：`代码`、**粗体**、*斜体*、[文字](链接)。顺序有讲究：代码先吃掉反引号里的星号。 */
function inline(text) {
  let s = esc(text)
  s = s.replace(/`([^`]+)`/g, '<code>$1</code>')
  s = s.replace(/\*\*([^*]+)\*\*/g, '<strong>$1</strong>')
  s = s.replace(/(^|[^*])\*([^*]+)\*/g, '$1<em>$2</em>')
  s = s.replace(/\[([^\]]+)\]\(([^)\s]+)\)/g, (full, label, href) => {
    if (!/^https?:\/\//i.test(href)) return full
    return `<a href="${href}" target="_blank" rel="noreferrer">${label}</a>`
  })
  return s
}

const HEADING = /^(#{1,6})\s+(.*)$/
const BULLET = /^(\s*)[-*+]\s+(.*)$/
const ORDERED = /^(\s*)(\d+)[.)]\s+(.*)$/
const TABLE_SEP = /^\|?[\s:|-]+\|[\s:|-]*$/

/** 缩进层级：两格算一级，最多两级（手册里只用到两级）。 */
function levelOf(indent) {
  return Math.min(1, Math.floor(indent.replace(/\t/g, '  ').length / 2))
}

function cells(line) {
  return line
    .trim()
    .replace(/^\|/, '')
    .replace(/\|$/, '')
    .split('|')
    .map((c) => c.trim())
}

export function renderMarkdown(source) {
  const lines = String(source || '').replace(/\r\n?/g, '\n').split('\n')
  const out = []
  let para = []
  let i = 0

  const flush = () => {
    const text = para.join(' ').trim()
    if (text) out.push(`<p>${inline(text)}</p>`)
    para = []
  }

  while (i < lines.length) {
    const raw = lines[i]
    const line = raw.trim()

    // 代码块：``` 开头，直到下一个 ```；未闭合也不吞掉后面的内容
    if (line.startsWith('```')) {
      flush()
      const body = []
      i++
      while (i < lines.length && !lines[i].trim().startsWith('```')) body.push(lines[i++])
      if (i < lines.length) i++
      out.push(`<pre class="md-code"><code>${esc(body.join('\n').replace(/\s+$/, ''))}</code></pre>`)
      continue
    }

    if (!line) {
      flush()
      i++
      continue
    }

    // 表格：本行以 | 开头，下一行是 |---|---|
    if (line.startsWith('|') && i + 1 < lines.length && TABLE_SEP.test(lines[i + 1].trim())) {
      flush()
      const header = cells(line)
      i += 2
      const rows = []
      while (i < lines.length && lines[i].trim().startsWith('|')) rows.push(cells(lines[i++]))
      const head = header.map((c) => `<th>${inline(c)}</th>`).join('')
      const body = rows
        .map((r) => `<tr>${r.map((c) => `<td>${inline(c)}</td>`).join('')}</tr>`)
        .join('')
      out.push(`<div class="md-table"><table><thead><tr>${head}</tr></thead><tbody>${body}</tbody></table></div>`)
      continue
    }

    if (line === '---' || line === '***' || line === '___') {
      flush()
      out.push('<hr class="md-rule">')
      i++
      continue
    }

    const h = HEADING.exec(line)
    if (h) {
      flush()
      const level = h[1].length
      out.push(`<h${level} class="md-h md-h${level}">${inline(h[2].trim())}</h${level}>`)
      i++
      continue
    }

    if (line.startsWith('>')) {
      flush()
      const quote = []
      while (i < lines.length && lines[i].trim().startsWith('>')) {
        quote.push(lines[i].trim().replace(/^>\s?/, ''))
        i++
      }
      out.push(`<blockquote>${inline(quote.join(' '))}</blockquote>`)
      continue
    }

    if (BULLET.test(raw)) {
      flush()
      const items = []
      while (i < lines.length && BULLET.test(lines[i])) {
        const m = BULLET.exec(lines[i])
        items.push({ level: levelOf(m[1]), text: m[2].trim() })
        i = absorb(lines, i + 1, items)
      }
      out.push(`<ul>${items.map((it) => `<li class="md-lv${it.level}">${inline(it.text)}</li>`).join('')}</ul>`)
      continue
    }

    if (ORDERED.test(raw)) {
      flush()
      const items = []
      const start = Number(ORDERED.exec(raw)[2]) || 1
      while (i < lines.length && ORDERED.test(lines[i])) {
        const m = ORDERED.exec(lines[i])
        items.push({ level: levelOf(m[1]), text: m[3].trim() })
        i = absorb(lines, i + 1, items)
      }
      out.push(
        `<ol${start !== 1 ? ` start="${start}"` : ''}>${items
          .map((it) => `<li class="md-lv${it.level}">${inline(it.text)}</li>`)
          .join('')}</ol>`,
      )
      continue
    }

    para.push(line)
    i++
  }

  flush()
  return out.join('')
}

/**
 * 把列表项的续行并进上一条。
 *
 * 手册里常有"一行写不完的条目"：手工折行后第二行只有缩进，没有新的 `-`。
 * 不合并的话，那半句会被当成独立段落，缩进也丢了 —— 和 Kotlin 侧同一个规则。
 */
function absorb(lines, from, items) {
  let i = from
  while (i < lines.length) {
    const line = lines[i]
    if (!line.trim()) break
    if (BULLET.test(line) || ORDERED.test(line)) break
    if (!/^\s/.test(line)) break
    if (line.trim().startsWith('|')) break
    const last = items[items.length - 1]
    last.text = `${last.text} ${line.trim()}`
    i++
  }
  return i
}
