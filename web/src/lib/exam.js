/**
 * 考试页手动录入表单的纯逻辑：
 *  - 本学期课程候选：只取本学期课表（及本学期已有考次）的课程，不再混入往年学期考试。
 *  - 表单学期选项：当前学期在录入弹窗里显示为「本学期」而非「26–27 秋」。
 */

/**
 * 提取本学期可选课程名，未排考的排在前面。
 *
 * 优先读整学期课表 `allWeeks`（覆盖单双周与前后半学期课程），
 * 仅在 `allWeeks` 缺失时回退到单周 `weekDays`；
 * `exams` 只纳入属于当前学期的记录，避免往年统考课程混入候选。
 */
export function currentTermCourseOptions(data) {
  const currentTerm = data?.week?.termCode || ''
  const scheduleCourses = new Set()
  const weeks = data?.allWeeks || []
  if (weeks.length) {
    for (const w of weeks) {
      for (const d of w.days || []) {
        for (const l of d.lessons || []) {
          if (l.course) scheduleCourses.add(l.course)
        }
      }
    }
  } else {
    for (const d of data?.weekDays || []) {
      for (const l of d.lessons || []) {
        if (l.course) scheduleCourses.add(l.course)
      }
    }
  }

  const scheduled = new Set()
  const allCurrent = new Set(scheduleCourses)
  for (const e of data?.exams || []) {
    if (!e.course) continue
    const sameTerm = !e.term || (currentTerm && e.term === currentTerm)
    if (!sameTerm) continue
    scheduled.add(e.course)
    allCurrent.add(e.course)
  }

  const pending = []
  const already = []
  for (const c of allCurrent) {
    if (scheduled.has(c)) already.push(c)
    else pending.push(c)
  }
  pending.sort()
  already.sort()
  return [...pending, ...already]
}

/**
 * 录入/编辑弹窗内的学期选项：去掉「全部学期」，当前学期显示为「本学期」。
 */
export function examFormTermOptions(examTerms, currentTerm) {
  const list = (examTerms || []).filter((t) => t.code)
  const hasCurrent = currentTerm && list.some((t) => t.code === currentTerm)
  const mapped = list.map((t) => ({
    ...t,
    label: currentTerm && t.code === currentTerm ? '本学期' : t.label,
  }))
  if (currentTerm && !hasCurrent) {
    return [{ code: currentTerm, label: '本学期' }, ...mapped]
  }
  return mapped
}
