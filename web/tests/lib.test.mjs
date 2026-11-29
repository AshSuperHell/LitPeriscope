import test from 'node:test'
import assert from 'node:assert/strict'
import { renderMarkdown } from '../src/lib/markdown.js'
import { dayBoundsOf, timeSlotsOf, TimelineLayout } from '../src/lib/timeline.js'
import { minutes, hhmm, spanLabel, courseTone, scoreTone } from '../src/lib/format.js'
import { currentTermCourseOptions, examFormTermOptions } from '../src/lib/exam.js'

test('renderMarkdown 允许 http/https 外链并拦截危险协议', () => {
  const html = renderMarkdown(
    '[官网](https://lljw.lit.edu.cn) [内网](http://ecard.lit.edu.cn) [XSS](javascript:alert(1)) [Data](data:text/html,<script>)',
  )
  assert.match(html, /<a href="https:\/\/lljw\.lit\.edu\.cn"/)
  assert.match(html, /<a href="http:\/\/ecard\.lit\.edu\.cn"/)
  assert.doesNotMatch(html, /href="javascript:/i)
  assert.doesNotMatch(html, /href="data:/i)
  assert.match(html, /\[XSS\]\(javascript:alert\(1\)\)/)
})

test('renderMarkdown 先转义原生 HTML 标签，防注入', () => {
  const html = renderMarkdown('测试 <img src=x onerror=alert(1)> 与 **加粗**')
  assert.doesNotMatch(html, /<img/i)
  assert.match(html, /&lt;img src=x onerror=alert\(1\)&gt;/)
  assert.match(html, /<strong>加粗<\/strong>/)
})

test('timeline 按分钟定位并压扁超 40 分钟午休空档', () => {
  const lessons = [
    { startMinute: 8 * 60, endMinute: 9 * 60 + 40 },
    { startMinute: 14 * 60, endMinute: 15 * 60 + 40 },
  ]
  const bounds = dayBoundsOf(lessons)
  const slots = timeSlotsOf(bounds, lessons)
  const collapsed = slots.filter((s) => s.collapsed)
  assert.equal(collapsed.length >= 1, true)
  const layout = new TimelineLayout(slots)
  assert.ok(layout.fractionOf(8 * 60) < layout.fractionOf(14 * 60))
  assert.ok(layout.fractionOf(15 * 60 + 40) <= 1)
})

test('format 工具函数换算准确且稳定', () => {
  assert.equal(minutes('08:30'), 510)
  assert.equal(hhmm(510), '08:30')
  assert.equal(spanLabel(45), '45 分钟')
  assert.equal(spanLabel(65), '1 小时 5 分')
  assert.equal(courseTone('高等数学'), courseTone('高等数学'))
  assert.equal(scoreTone(92), 'high')
  assert.equal(scoreTone(55), 'low')
  assert.equal(scoreTone(78), '')
})

test('currentTermCourseOptions 仅保留本学期课程并把未排考的排在前面', () => {
  const data = {
    week: { termCode: '2026-2027-S1' },
    // 本周只有操作系统，单双周/全学期还有数据结构与编译原理
    weekDays: [{ lessons: [{ course: '操作系统' }] }],
    allWeeks: [
      { no: 1, days: [{ lessons: [{ course: '操作系统' }, { course: '数据结构' }] }] },
      { no: 2, days: [{ lessons: [{ course: '编译原理' }] }] },
    ],
    exams: [
      { course: '操作系统', term: '2026-2027-S1', manual: false },
      { course: '高等数学', term: '2025-2026-S2', manual: false },
      { course: '大学英语', term: '2024-2025-S1', manual: true },
    ],
  }
  const options = currentTermCourseOptions(data)
  assert.deepEqual(options, ['数据结构', '编译原理', '操作系统'])
})

test('examFormTermOptions 去掉全部学期并将当前学期显示为本学期', () => {
  const examTerms = [
    { code: '', label: '全部学期' },
    { code: '2026-2027-S1', label: '26–27 秋' },
    { code: '2025-2026-S2', label: '25–26 春' },
  ]
  assert.deepEqual(examFormTermOptions(examTerms, '2026-2027-S1'), [
    { code: '2026-2027-S1', label: '本学期' },
    { code: '2025-2026-S2', label: '25–26 春' },
  ])
  // 若列表里暂未包含当前学期，也会补上「本学期」
  assert.deepEqual(examFormTermOptions([{ code: '2025-2026-S2', label: '25–26 春' }], '2026-2027-S1'), [
    { code: '2026-2027-S1', label: '本学期' },
    { code: '2025-2026-S2', label: '25–26 春' },
  ])
})
