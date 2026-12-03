/**
 * 浏览器里跑（vite dev / 没有原生桥）时的假数据。
 *
 * 结构和 Kotlin 的 WebState 一一对应。它只为一件事存在：**改样式时不用装 APK**。
 * 所以这里的内容要像真的——空列表会把"今日课程""下一节"这些版式测不出来。
 */
import { WEEKDAYS, minutes } from './format'

const T = (h, m) => `${String(h).padStart(2, '0')}:${String(m).padStart(2, '0')}`

const LESSONS = [
  { course: '高等数学 A(2)', teacher: '王建国', place: '开元校区 教三 302', startTime: T(8, 0), endTime: T(9, 40), startSection: 1, endSection: 2, periods: 2, sectionLabel: '01-02 节' },
  { course: '大学物理', teacher: '刘敏', place: '开元校区 教二 105', startTime: T(10, 0), endTime: T(11, 40), startSection: 3, endSection: 4, periods: 2, sectionLabel: '03-04 节' },
  { course: '数据结构与算法', teacher: '陈立', place: '开元校区 实验楼 B401', startTime: T(14, 0), endTime: T(15, 40), startSection: 5, endSection: 6, periods: 2, sectionLabel: '05-06 节' },
  { course: '大学英语视听说', teacher: 'Sarah', place: '开元校区 外语楼 208', startTime: T(16, 0), endTime: T(17, 40), startSection: 7, endSection: 8, periods: 2, sectionLabel: '07-08 节' },
  { course: '马克思主义基本原理', teacher: '张华', place: '开元校区 公教 409', startTime: T(10, 0), endTime: T(11, 40), startSection: 3, endSection: 4, periods: 2, sectionLabel: '03-04 节' },
  { course: '离散数学', teacher: '李明', place: '开元校区 DE201', startTime: T(8, 0), endTime: T(9, 40), startSection: 1, endSection: 2, periods: 2, sectionLabel: '01-02 节' },
  { course: '计算机组成原理', teacher: '赵峰', place: '开元校区 实训 B203', startTime: T(14, 0), endTime: T(15, 40), startSection: 5, endSection: 6, periods: 2, sectionLabel: '05-06 节' },
  { course: 'Python 核心编程', teacher: '周洁', place: '开元校区 信息楼 506', startTime: T(19, 0), endTime: T(20, 40), startSection: 9, endSection: 10, periods: 2, sectionLabel: '09-10 节' },
]

const COURSE_TONES_LIGHT = {
  c1: '#0B57D0', c2: '#5E5CE6', c3: '#146C2E', c4: '#B06000', c5: '#B3261E', c6: '#006A6A',
  c1Bg: '#D3E3FD', c2Bg: '#E3DFFF', c3Bg: '#C4EED0', c4Bg: '#FFE0B2', c5Bg: '#FFDAD6', c6Bg: '#BCECE9',
  c1Fg: '#041E49', c2Fg: '#1E1659', c3Fg: '#072711', c4Fg: '#381B00', c5Fg: '#410E0B', c6Fg: '#002020',
}

const COURSE_TONES_DARK = {
  c1: '#A8C7FA', c2: '#BDB7FF', c3: '#6DD58C', c4: '#FFB86B', c5: '#F2B8B5', c6: '#80D8D6',
  c1Bg: '#1D3354', c2Bg: '#2E295A', c3Bg: '#133C24', c4Bg: '#442C10', c5Bg: '#4F1E20', c6Bg: '#113B3B',
  c1Fg: '#D3E3FD', c2Fg: '#E3DFFF', c3Fg: '#C4EED0', c4Fg: '#FFE0B2', c5Fg: '#FFDAD6', c6Fg: '#BCECE9',
}

const PRESETS = {
  GoogleBlue: {
    light: {
      bg: '#EFF2F8', surface: '#FFFFFF', surfaceLow: '#F7F9FC', surfaceHigh: '#E4E8F1', surfaceHighest: '#DCE1EC',
      onSurface: '#191C22', onSurfaceVariant: '#44474F',
      primary: '#0B57D0', onPrimary: '#FFFFFF', primaryContainer: '#D3E3FD', onPrimaryContainer: '#041E49',
      secondary: '#4A5D7A', onSecondary: '#FFFFFF', secondaryContainer: '#C2E7FF', onSecondaryContainer: '#001D35',
      tertiary: '#146C2E', onTertiary: '#FFFFFF', tertiaryContainer: '#C4EED0', onTertiaryContainer: '#072711',
      error: '#B3261E', onError: '#FFFFFF', errorContainer: '#F9DEDC', onErrorContainer: '#410E0B',
      outline: '#74777F', outlineVariant: '#C4C7D0',
    },
    dark: {
      bg: '#12141A', surface: '#1C1F27', surfaceLow: '#171A21', surfaceHigh: '#262A34', surfaceHighest: '#313643',
      onSurface: '#E4E6EE', onSurfaceVariant: '#C4C7D2',
      primary: '#A8C7FA', onPrimary: '#062E6F', primaryContainer: '#0842A0', onPrimaryContainer: '#D3E3FD',
      secondary: '#B8C8DF', onSecondary: '#223246', secondaryContainer: '#004A77', onSecondaryContainer: '#C2E7FF',
      tertiary: '#6DD58C', onTertiary: '#003916', tertiaryContainer: '#0F5223', onTertiaryContainer: '#C4EED0',
      error: '#F2B8B5', onError: '#601410', errorContainer: '#8C1D18', onErrorContainer: '#F9DEDC',
      outline: '#8E919B', outlineVariant: '#44474F',
    },
  },
  LitTeal: {
    light: {
      bg: '#ECF3F1', surface: '#FFFFFF', surfaceLow: '#F5FAF8', surfaceHigh: '#E0EAE6', surfaceHighest: '#D6E2DD',
      onSurface: '#161D1B', onSurfaceVariant: '#3F4946',
      primary: '#006B5B', onPrimary: '#FFFFFF', primaryContainer: '#9EF2DE', onPrimaryContainer: '#00201A',
      secondary: '#4A635D', onSecondary: '#FFFFFF', secondaryContainer: '#CDE8E0', onSecondaryContainer: '#06201B',
      tertiary: '#43617A', onTertiary: '#FFFFFF', tertiaryContainer: '#C9E6FF', onTertiaryContainer: '#001E31',
      error: '#BA1A1A', onError: '#FFFFFF', errorContainer: '#FFDAD6', onErrorContainer: '#410002',
      outline: '#6F7976', outlineVariant: '#BFC9C5',
    },
    dark: {
      bg: '#101514', surface: '#19201E', surfaceLow: '#151B19', surfaceHigh: '#232B28', surfaceHighest: '#2D3633',
      onSurface: '#DFE4E1', onSurfaceVariant: '#BFC9C5',
      primary: '#81D5C2', onPrimary: '#00382F', primaryContainer: '#005144', onPrimaryContainer: '#9EF2DE',
      secondary: '#B1CCC4', onSecondary: '#1C352F', secondaryContainer: '#334B45', onSecondaryContainer: '#CDE8E0',
      tertiary: '#ACCBE4', onTertiary: '#123449', tertiaryContainer: '#2A4A61', onTertiaryContainer: '#C9E6FF',
      error: '#FFB4AB', onError: '#690005', errorContainer: '#93000A', onErrorContainer: '#FFDAD6',
      outline: '#89938F', outlineVariant: '#3F4946',
    },
  },
  ExpressiveViolet: {
    light: {
      bg: '#F2EEF9', surface: '#FFFFFF', surfaceLow: '#F9F6FD', surfaceHigh: '#E8E2F2', surfaceHighest: '#DFD8EC',
      onSurface: '#1D1B22', onSurfaceVariant: '#494552',
      primary: '#6750A4', onPrimary: '#FFFFFF', primaryContainer: '#EADDFF', onPrimaryContainer: '#21005D',
      secondary: '#625B71', onSecondary: '#FFFFFF', secondaryContainer: '#E8DEF8', onSecondaryContainer: '#1D192B',
      tertiary: '#7D5260', onTertiary: '#FFFFFF', tertiaryContainer: '#FFD8E4', onTertiaryContainer: '#31111D',
      error: '#B3261E', onError: '#FFFFFF', errorContainer: '#F9DEDC', onErrorContainer: '#410E0B',
      outline: '#79747E', outlineVariant: '#CAC4D0',
    },
    dark: {
      bg: '#141219', surface: '#1F1C26', surfaceLow: '#1A1720', surfaceHigh: '#292632', surfaceHighest: '#34303F',
      onSurface: '#E6E1EC', onSurfaceVariant: '#CAC4D0',
      primary: '#D0BCFF', onPrimary: '#381E72', primaryContainer: '#4F378B', onPrimaryContainer: '#EADDFF',
      secondary: '#CCC2DC', onSecondary: '#332D41', secondaryContainer: '#4A4458', onSecondaryContainer: '#E8DEF8',
      tertiary: '#EFB8C8', onTertiary: '#492532', tertiaryContainer: '#633B48', onTertiaryContainer: '#FFD8E4',
      error: '#F2B8B5', onError: '#601410', errorContainer: '#8C1D18', onErrorContainer: '#F9DEDC',
      outline: '#938F99', outlineVariant: '#49454F',
    },
  },
  Coral: {
    light: {
      bg: '#F9EFEA', surface: '#FFFFFF', surfaceLow: '#FCF7F4', surfaceHigh: '#F0E3DC', surfaceHighest: '#E7D8D0',
      onSurface: '#221A17', onSurfaceVariant: '#52443E',
      primary: '#B24322', onPrimary: '#FFFFFF', primaryContainer: '#FFDBD0', onPrimaryContainer: '#3B0B00',
      secondary: '#77574D', onSecondary: '#FFFFFF', secondaryContainer: '#FFDBD0', onSecondaryContainer: '#2C160F',
      tertiary: '#6A5E2F', onTertiary: '#FFFFFF', tertiaryContainer: '#F3E2A7', onTertiaryContainer: '#221B00',
      error: '#BA1A1A', onError: '#FFFFFF', errorContainer: '#FFDAD6', onErrorContainer: '#410002',
      outline: '#85736C', outlineVariant: '#D7C2B9',
    },
    dark: {
      bg: '#191210', surface: '#251C19', surfaceLow: '#201715', surfaceHigh: '#302522', surfaceHighest: '#3B2F2B',
      onSurface: '#EFE0DA', onSurfaceVariant: '#D7C2B9',
      primary: '#FFB59F', onPrimary: '#601500', primaryContainer: '#8D2B0D', onPrimaryContainer: '#FFDBD0',
      secondary: '#E7BDB0', onSecondary: '#442A21', secondaryContainer: '#5D4036', onSecondaryContainer: '#FFDBD0',
      tertiary: '#D6C68E', onTertiary: '#393006', tertiaryContainer: '#51461A', onTertiaryContainer: '#F3E2A7',
      error: '#FFB4AB', onError: '#690005', errorContainer: '#93000A', onErrorContainer: '#FFDAD6',
      outline: '#9F8D85', outlineVariant: '#52443E',
    },
  },
  Amber: {
    light: {
      bg: '#F7F1E8', surface: '#FFFFFF', surfaceLow: '#FBF8F3', surfaceHigh: '#ECE4D8', surfaceHighest: '#E3DACB',
      onSurface: '#201B13', onSurfaceVariant: '#4E4639',
      primary: '#855300', onPrimary: '#FFFFFF', primaryContainer: '#FFDCBA', onPrimaryContainer: '#2B1700',
      secondary: '#715B41', onSecondary: '#FFFFFF', secondaryContainer: '#FCDEBC', onSecondaryContainer: '#281805',
      tertiary: '#53643E', onTertiary: '#FFFFFF', tertiaryContainer: '#D6E9B9', onTertiaryContainer: '#111F03',
      error: '#BA1A1A', onError: '#FFFFFF', errorContainer: '#FFDAD6', onErrorContainer: '#410002',
      outline: '#807567', outlineVariant: '#D1C5B4',
    },
    dark: {
      bg: '#17130E', surface: '#231E17', surfaceLow: '#1E1913', surfaceHigh: '#2E2820', surfaceHighest: '#393228',
      onSurface: '#ECE1D4', onSurfaceVariant: '#D1C5B4',
      primary: '#FFB964', onPrimary: '#472A00', primaryContainer: '#653E00', onPrimaryContainer: '#FFDCBA',
      secondary: '#DEC2A2', onSecondary: '#3F2D17', secondaryContainer: '#57432B', onSecondaryContainer: '#FCDEBC',
      tertiary: '#BACD9E', onTertiary: '#263514', tertiaryContainer: '#3B4C28', onTertiaryContainer: '#D6E9B9',
      error: '#FFB4AB', onError: '#690005', errorContainer: '#93000A', onErrorContainer: '#FFDAD6',
      outline: '#9A8F80', outlineVariant: '#4E4639',
    },
  },
}

export function resolveMockPalette({ seedColor = 'GoogleBlue', dark = false, amoled = false } = {}) {
  const preset = PRESETS[seedColor] || PRESETS.GoogleBlue
  const base = { ...(dark ? preset.dark : preset.light), ...(dark ? COURSE_TONES_DARK : COURSE_TONES_LIGHT) }
  if (dark && amoled) {
    base.bg = '#000000'
    base.surface = '#111318'
    base.surfaceLow = '#090B0E'
    base.surfaceHigh = '#1A1D24'
    base.surfaceHighest = '#242832'
    base.outlineVariant = '#2C303A'
  }
  return base
}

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

function lessonsForDay(weekNo, dayIdx, todayIdx, todayLessons) {
  if (weekNo >= 19) return []
  if (weekNo === 12 && dayIdx === todayIdx) return todayLessons.map((l) => ({ ...l }))
  // 周六/日大多无课（第 13 周周六加一节选修，方便测有课周末 vs 无课周末折叠）
  if (dayIdx === 5) return weekNo === 13 ? [{ ...LESSONS[7] }] : []
  if (dayIdx === 6) return []
  const matrix = [
    [LESSONS[0], LESSONS[2]],
    [LESSONS[1], LESSONS[3]],
    [LESSONS[5], LESSONS[4], LESSONS[6]],
    [LESSONS[0], LESSONS[3]],
    [LESSONS[2], LESSONS[7]],
  ]
  const base = matrix[(dayIdx + weekNo) % matrix.length]
  return base.map((l) => ({ ...l, weekday: dayIdx + 1 }))
}

export function buildMock() {
  const today = todayISO()
  const monday = mondayOf(today)
  const weekday = (new Date(`${today}T00:00:00`).getDay() + 6) % 7
  const termLabel = '2026-2027 第一学期'

  const todayLessons = LESSONS.slice(0, 4).map((l) => ({ ...l, weekday: weekday + 1 }))
  const now = new Date()
  const nowMin = now.getHours() * 60 + now.getMinutes()
  const next = todayLessons.find((l) => minutes(l.startTime) > nowMin) || null

  const totalWeeks = 20
  const currentWeekIdx = 11 // 第 12 周
  const allWeeks = Array.from({ length: totalWeeks }, (_, wIdx) => {
    const no = wIdx + 1
    const wMonday = shift(monday, (wIdx - currentWeekIdx) * 7)
    const days = WEEKDAYS.map((label, dIdx) => {
      const date = shift(wMonday, dIdx)
      return {
        date,
        weekday: dIdx + 1,
        label,
        isToday: date === today,
        lessons: lessonsForDay(no, dIdx, weekday, todayLessons),
      }
    })
    return {
      no,
      start: wMonday,
      end: shift(wMonday, 6),
      days,
    }
  })

  const weekDays = allWeeks[currentWeekIdx].days

  return {
    dark: false,
    phase: 'Ready',
    hasSnapshot: true,
    themeMode: 'Light',
    version: 'v2.0.0',
    fontScale: 1.15,
    fontScaleName: 'Large',
    routeHint: null,
    ui: {
      style: 'M3E',
      dynamicColor: true,
      seedColor: 'GoogleBlue',
      amoled: false,
      scheduleViewMode: 'week',
      hideEmptyWeekend: false,
      scheduleDays: 5,
      supportsDynamic: true,
    },
    palette: resolveMockPalette({ seedColor: 'GoogleBlue', dark: false, amoled: false }),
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
      { id: 'grades', label: '寝室电费', visible: true, canHide: true },
      { id: 'bath', label: '澡堂用水码', visible: true, canHide: true },
      { id: 'checkin', label: '智能查寝', visible: true, canHide: true },
      { id: 'exams', label: '考试倒计时', visible: true, canHide: true },
      { id: 'semester', label: '学期进度', visible: true, canHide: true },
      { id: 'week', label: '这一周', visible: true, canHide: true },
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
      total: totalWeeks,
      termLabel,
      termCode: '2026-2027-1',
      start: allWeeks[currentWeekIdx].start,
      end: allWeeks[currentWeekIdx].end,
    },
    weekIndex: currentWeekIdx,
    allWeeks,
    today: { date: today, weekday, label: WEEKDAYS[weekday] },
    todayLessons,
    next,
    nextClass: {
      label: '明天',
      date: shift(today, 1),
      lessons: [LESSONS[1], LESSONS[3]],
    },
    weekDays,
    weekLoads: allWeeks.map((w) => w.days.reduce((s, d) => s + d.lessons.length, 0)),
    semesterPercent: 58,
    stats: {
      todayCount: todayLessons.length,
      weekCount: allWeeks[currentWeekIdx].days.reduce((s, d) => s + d.lessons.length, 0),
      examCount: 2,
      ...summarize(GRADE_TERMS),
    },
    exams: [
      {
        date: shift(today, 3),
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
      canRecharge: true,
      recharging: false,
      rechargeError: null,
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
    },
    power: {
      building: '子衿学生公寓',
      room: '子衿楼-221',
      kwh: '38.43',
      money: '65.00',
      subsidy: '0.00',
      subsidyMoney: '0.00',
      at: Date.now() - 1000 * 60 * 90,
      busy: false,
      error: null,
      canRecharge: true,
      recharging: false,
      rechargeError: null,
      devices: [{ roomId: '18962', device: '【宿舍】子衿楼-221', buildName: '子衿学生公寓', room: '子衿楼-221', syl: '38.43' }],
      depleteDate: shift(today, 8).slice(5),
      daysLeft: 8,
      forecastText: `预计 ${shift(today, 8).slice(5)} 用完（约 8 天 · 日均 4.8 度）`,
      recentUsage: [4.22, 4.59, 3.65, 6.46, 5.12, 4.88, 3.94, 5.36, 4.71, 6.08, 4.15, 5.02, 4.44, 3.89].map((kwh, idx) => ({
        date: shift(today, -(idx + 1)),
        kwh,
      })),
    },
    eduAuto: {
      enabled: false,
      busy: false,
      error: null,
    },
    ssoAuto: {
      enabled: false,
      busy: false,
      error: null,
      autoLogin: false,
      blockedReason: '',
      testBusy: false,
      testOk: null,
      testMessage: null,
    },
    eduRefresh: { enabled: false, minutes: 60, at: 0 },
    cardRefresh: { enabled: false, minutes: 60, at: 0 },
    notify: {
      classReminderOn: false,
      powerLowAlertOn: false,
      checkinReminderOn: false,
      keepAliveOn: false,
      keepAliveLastAt: 0,
      keepAliveLastSummary: '',
      notificationsAllowed: true,
      ignoringBatteryOptimizations: false,
      exactAlarmAllowed: true,
      keepAliveScheduled: false,
      watchdogScheduled: false,
      probeBusy: false,
    },
    checkin: {
      bound: false,
      busy: false,
      locating: false,
      signing: false,
      loaded: false,
      cqfs: '',
      kqrq: '',
      inDate: false,
      inTime: false,
      hasQd: false,
      qdsj: '',
      isZcgs: false,
      isWg: false,
      isQj: false,
      isCqmd: false,
      canSign: false,
      statusText: '',
      nearestName: '',
      distanceMeters: null,
      allowMeters: null,
      inRange: null,
      accuracyMeters: null,
      at: 0,
      message: null,
      messageErr: false,
      error: null,
    },
    bath: {
      bound: true,
      busy: false,
      ordering: false,
      revoking: false,
      terminalsBusy: false,
      loaded: true,
      defaultCode: '109',
      selectedCode: '109',
      selectedSlot: '00:00 - 23:59',
      freeTerminals: 128,
      bathrooms: [
        { code: '109', name: '开元校区第二浴池', sex: '0', openTime: '00:00', closeTime: '23:59', slots: ['00:00 - 23:59'] },
        { code: '102', name: '开元校区男浴', sex: '1', openTime: '00:00', closeTime: '23:59', slots: ['00:00 - 23:59'] },
        { code: '103', name: '开元校区女浴', sex: '0', openTime: '00:00', closeTime: '23:59', slots: ['00:00 - 23:59'] },
        { code: '111', name: '九都校区男浴', sex: '1', openTime: '00:00', closeTime: '23:59', slots: ['00:00 - 23:59'] },
        { code: '110', name: '九都校区女浴', sex: '0', openTime: '00:00', closeTime: '23:59', slots: ['00:00 - 23:59'] },
        { code: '105', name: '铭一宿舍浴室', sex: '0', openTime: '00:00', closeTime: '23:59', slots: ['00:00 - 23:59'] },
        { code: '106', name: '铭二宿舍浴室', sex: '0', openTime: '00:00', closeTime: '23:59', slots: ['00:00 - 23:59'] },
        { code: '107', name: '铭三宿舍浴室', sex: '1', openTime: '00:00', closeTime: '23:59', slots: ['00:00 - 23:59'] },
        { code: '108', name: '铭四宿舍浴室', sex: '1', openTime: '00:00', closeTime: '23:59', slots: ['00:00 - 23:59'] },
      ],
      activeOrder: {
        orderNo: '67242076',
        bathroomCode: '109',
        bathroomName: '开元校区第二浴池',
        orderDate: today,
        beginTime: '00:00',
        endTime: '23:59',
        verificationCode: '661365',
        verificationType: '六位预约码',
      },
      history: [
        { bathroomName: '开元校区第二浴池', status: '已使用', orderDate: `${shift(today, -1)} 16:57:28`, beginTime: '00:00', endTime: '23:59', verificationCode: '773159' },
        { bathroomName: '开元校区第二浴池', status: '用户撤销', orderDate: `${shift(today, -2)} 12:09:20`, beginTime: '00:00', endTime: '23:59', verificationCode: '373868' },
      ],
      at: Date.now() - 1000 * 60 * 5,
      message: null,
      messageErr: false,
      error: null,
    },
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

export const MOCK_HELP = `# 洛理Lite 使用手册（预览）

- **文档编号**：LIT-LITE-MANUAL-01
- **适用版本**：v2.0.0 及以后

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
