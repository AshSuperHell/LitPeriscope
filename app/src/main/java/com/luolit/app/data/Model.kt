package com.luolit.app.data

import kotlinx.serialization.json.JsonElement

/*
 * 快照与课表模型已移至 core:model。
 *
 * 这里保留类型别名，让迁移期的业务文件继续使用原包名，避免一次性扩散改动。
 * 新代码应直接依赖 com.luolit.app.core.model。
 */
typealias Lesson = com.luolit.app.core.model.Lesson
typealias WeekDay = com.luolit.app.core.model.WeekDay
typealias Week = com.luolit.app.core.model.Week
typealias Term = com.luolit.app.core.model.Term
typealias Span = com.luolit.app.core.model.Span
typealias Exam = com.luolit.app.core.model.Exam
typealias TimetableData = com.luolit.app.core.model.TimetableData
typealias User = com.luolit.app.core.model.User
typealias Snapshot = com.luolit.app.core.model.Snapshot

// 成绩模型同样保留别名，避免本次重构扩散到所有业务文件。
typealias GradeItem = com.luolit.app.core.model.GradeItem
typealias Stat = com.luolit.app.core.model.GradeStat
typealias GradeTerm = com.luolit.app.core.model.GradeTerm
typealias Grades = com.luolit.app.core.model.Grades

/** 接口错误：auth=true 表示登录态失效。 */
class ApiException(
    val auth: Boolean,
    message: String,
    val raw: JsonElement? = null,
    /** 统一身份认证进入了企业微信动态码步骤：后台静默登录必须停手，改由用户手动完成。 */
    val codeRequired: Boolean = false,
) : Exception(message)
