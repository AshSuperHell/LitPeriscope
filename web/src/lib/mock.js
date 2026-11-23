/**
 * 浏览器里跑（vite dev / 没有原生桥）时的假数据。
 *
 * 结构和 Kotlin 的 WebState 一一对应。它只为一件事存在：**改样式时不用装 APK**。
 * 所以这里的内容要像真的——空列表会把"今日课程""下一节"这些版式测不出来。
 */
import { WEEKDAYS, minutes } from './format'

const T = (h, m) => `${String(h).padStart(2, '0')}:${String(m).padStart(2, '0')}`

const LESSONS = [
  { course: '高等数学 A(2)', teacher: '王建国', place: '教三 302', startTime: T(8, 0), endTime: T(9, 40), startSection: 1, endSection: 2, sectionLabel: '01-02 节' },
  { course: '大学物理', teacher: '刘敏', place: '教二 105', startTime: T(10, 0), endTime: T(11, 40), startSection: 3, endSection: 4, sectionLabel: '03-04 节' },
  { course: '数据结构与算法', teacher: '陈立', place: '实验楼 B401', startTime: T(14, 0), endTime: T(15, 40), startSection: 5, endSection: 6, sectionLabel: '05-06 节' },
  { course: '大学英语视听说', teacher: 'Sarah', place: '外语楼 208', startTime: T(16, 0), endTime: T(17, 40), startSection: 7, endSection: 8, sectionLabel: '07-08 节' },
]

function todayISO() {
  const d = new Date()
  const p = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`
}

function shift(iso, days) {
  const d = new Date(`${iso}T00:00:00`)
  d.setDate(d.getDate() + days)
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
}

function mondayOf(iso) {
  const d = new Date(`${iso}T00:00:00`)
  const wd = (d.getDay() + 6) % 7
  return shift(iso, -wd)
}

const GRADE_TERMS = [
  {
    name: '2025-2026-2',
    label: '2025-2026 第二学期',
    items: [
      { course: '离散数学', credit: 3, score: 94, scoreText: '94', gp: 4.5 },
      { course: '面向对象程序设计', credit: 4, score: 88, scoreText: '88', gp: 3.8 },
      { course: '概率论与数理统计', credit: 3, score: 81, scoreText: '81', gp: 3.1 },
      { course: '中国近现代史纲要', credit: 2, score: 86, scoreText: '86', gp: 3.6 },
      { course: '体育(2)', credit: 1, score: 90, scoreText: '90', gp: 4.0 },
      { course: '工程训练', credit: 2, score: null, scoreText: '优秀', gp: 4.5 },
    ],
  },
  {
    name: '2026-2027-1',
    label: '2026-2027 第一学期',
    items: [
      { course: '高等数学 A(2)', credit: 5, score: 92, scoreText: '92', gp: 4.3 },
      { course: '大学物理', credit: 4, score: 78, scoreText: '78', gp: 2.8 },
      { course: '数据结构与算法', credit: 4, score: 89, scoreText: '89', gp: 3.9 },
      { course: '大学英语视听说', credit: 2, score: 85, scoreText: '85', gp: 3.5 },
      { course: '马克思主义基本原理', credit: 3, score: 83, scoreText: '83', gp: 3.3 },
    ],
  },
]

function summarize(terms) {
  const items = terms.flatMap((t) => t.items)
  const credit = items.reduce((s, i) => s + i.credit, 0)
  const scored = items.filter((i) => i.score != null)
  const weighted = scored.reduce((s, i) => s + i.score * i.credit, 0)
  const avg = scored.length ? weighted / scored.reduce((s, i) => s + i.credit, 0) : null
  const gp = items.reduce((s, i) => s + (i.gp || 0) * i.credit, 0) / (credit || 1)
  return {
    courses: items.length,
    credit,
    avg: avg == null ? null : Math.round(avg * 10) / 10,
    gpa: Math.round(gp * 100) / 100,
    excellent: items.filter((i) => (i.score ?? 0) >= 90).length,
  }
}

export function buildMock() {
  const today = todayISO()
  const monday = mondayOf(today)
  const weekday = (new Date(`${today}T00:00:00`).getDay() + 6) % 7
  const termLabel = '2026-2027 第一学期'

  const todayLessons = LESSONS.map((l) => ({ ...l }))
  const now = new Date()
  const nowMin = now.getHours() * 60 + now.getMinutes()
  const next = todayLessons.find((l) => minutes(l.startTime) > nowMin) || null

  const weekDays = WEEKDAYS.map((label, i) => ({
    date: shift(monday, i),
    weekday: i,
    label,
    isToday: i === weekday,
    // 只给今天排课，其余日子留空：演示"这天没有课"的空态
    lessons: i === weekday ? todayLessons : i === (weekday + 1) % 7 ? [LESSONS[0], LESSONS[2]] : [],
  }))

  return {
    dark: false,
    themeMode: 'Light',
    version: 'v1.0.0',    fontScale: 1.15,
    fontScaleName: 'Large',
    nav: [
      { id: 'overview', label: '概览', visible: true, canHide: true },
      { id: 'schedule', label: '课表', visible: true, canHide: true },
      { id: 'exam', label: '考试', visible: true, canHide: true },
      { id: 'grades', label: '成绩', visible: true, canHide: true },
      { id: 'settings', label: '设置', visible: true, canHide: false },
    ],
    overview: [
      { id: 'timeline', label: '课程状态', visible: true, canHide: true },
      { id: 'card', label: '校园卡余额', visible: true, canHide: true },
      { id: 'exams', label: '考试倒计时', visible: true, canHide: true },
      { id: 'semester', label: '学期进度', visible: true, canHide: true },
      { id: 'week', label: '这一周', visible: true, canHide: true },
      { id: 'grades', label: '寝室电费', visible: true, canHide: true },
    ],
    user: {
      name: '李知行',
      realName: '李知行',
      id: '2023041318',
      loggedIn: true,
      readOnly: false,
      expired: false,
      nameMode: 'Real',
      nickname: '',
      haptics: true,
    },
    week: {
      todayNo: 12,
      no: 12,
      total: 20,
      termLabel,
      termCode: '2026-2027-1',
      start: shift(monday, -77),
      end: shift(monday, 49),
    },
    today: { date: today, weekday, label: WEEKDAYS[weekday] },
    todayLessons,
    next,
    weekDays,
    // 20 周的课量：得有起伏，不然「哪几周最挤」这件事在预览里看不出来
    weekLoads: [18, 22, 20, 24, 16, 12, 14, 10, 8, 6, 4, 20, 22, 24, 18, 14, 12, 10, 8, 6],
    semesterPercent: 58,
    stats: {
      todayCount: todayLessons.length,
      weekCount: todayLessons.length + 2,
      examCount: 2,
      ...summarize(GRADE_TERMS),
    },
    exams: [
      {
        date: shift(today, 9),
        startTime: '09:00',
        endTime: '11:00',
        course: '高等数学 A(2)',
        place: '教三 302',
        seat: '座位 27',
        week: '第 12 周',
        note: '期末',
        id: '',
        manual: false,
        term: '2026-2027-1',
        termLabel: '2026-2027-1',
      },
      {
        date: shift(today, 15),
        startTime: '14:30',
        endTime: '16:30',
        course: '大学物理',
        place: '待定',
        seat: '',
        week: '',
        note: '期末',
        id: 'mdemo01',
        manual: true,
        term: '2026-2027-1',
        termLabel: '2026-2027-1',
      },
    ],
    grades: { stat: summarize(GRADE_TERMS), terms: GRADE_TERMS },
    termOptions: [
      { code: '', label: '全部学期' },
      ...GRADE_TERMS.map((t) => ({ code: t.name, label: t.label })),
    ],
    examTerm: '',
    examTerms: [
      { code: '', label: '全部学期' },
      { code: '2026-2027-1', label: '26–27 秋' },
      { code: '2025-2026-2', label: '25–26 春' },
    ],
    card: {
      bound: true,
      hasBalance: true,
      balance: '86.40',
      holder: '李知行',
      name: '李知行',
      cardNo: '6222 0210 0012 3456',
      department: '计算机科学与技术',
      validUntil: '2028-08',
      at: Date.now() - 1000 * 60 * 90,
      busy: false,
      error: null,
      auto: true,
      autoBusy: false,
      autoError: null,
      autoCode: false,
      autoCodeHint: '',
    },
    power: {
      building: '子衿学生公寓',
      room: '子衿楼-220',
      kwh: '116.07',
      money: '65.00',
      subsidy: '0.00',
      subsidyMoney: '0.00',
      at: Date.now() - 1000 * 60 * 90,
      busy: false,
      error: null,
    },
    eduAuto: {
      enabled: false,
      busy: false,
      error: null,
    },
    eduRefresh: { enabled: false, minutes: 60, at: 0 },
    cardRefresh: { enabled: false, minutes: 60, at: 0 },
    dav: {
      server: 'https://dav.jianguoyun.com/dav',
      directory: '/luolit',
      user: 'demo@example.com',
      hasPassword: true,
      file: 'luolit-sync.json',
      autoUpload: true,
      autoDownload: true,
      configured: true,
      busy: false,
      busyLabel: '',
      lastAt: Date.now() - 1000 * 60 * 60 * 26,
      tested: true,
      message: null,
      messageOk: true,
      pendingImport: null,
    },
    toast: null,
    lastSync: Date.now() - 1000 * 60 * 42,
    refresh: { busy: false, mark: 'None', reason: null },
  }
}

/**
 * 浏览器预览用的手册片段。
 *
 * 只放手册里真正出现过的语法（标题、列表、表格、引用、代码），用来检验排版；
 * 真机上这份内容会被 Gitee 上的完整文档替换。
 */
export const MOCK_HELP = `# 洛理Lite 使用手册（预览）

- **文档编号**：LIT-LITE-MANUAL-01
- **适用版本**：v1.2.9 及以后

---

## 第一章 总则

### 1.1 文档目的

本手册规定洛理Lite 的功能范围、操作流程与故障处置办法。应用内出现与本手册不一致的描述时，**以本手册为准**。

| 术语 | 定义 |
|---|---|
| 教务系统 | 洛阳理工学院教学管理平台，本应用的数据来源 |
| 快照 | 一次成功刷新后落盘的完整数据副本 |
| 只读态 | 有快照但没有可用登录态时的浏览状态 |

> 本应用为只读查询工具，不写入、不修改教务系统中的任何数据。

### 1.2 刷新策略

1. 打开应用时读取本机快照；
2. 有登录态则后台刷新一次；
3. 刷新失败保留旧快照，并在顶部标出原因。

\`\`\`
设置 → 刷新 → 查看顶部胶囊
\`\`\`

#### 1.2.1 离线时

地铁里、校园网抖动时仍可阅读缓存内容，此时来源条上会标「离线」。
`

