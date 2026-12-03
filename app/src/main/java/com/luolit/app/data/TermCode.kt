package com.luolit.app.data

import java.time.LocalDate

/**
 * 学期代码兼容入口。
 *
 * 唯一实现已移至 core:model；这里保留旧包名，避免本次成绩页重构改动考试与概览逻辑。
 */
object TermCode {
    fun digits(value: String): String = com.luolit.app.core.model.TermCode.digits(value)
    fun isDigits(value: String): Boolean = com.luolit.app.core.model.TermCode.isDigits(value)
    fun key(code: String): String = com.luolit.app.core.model.TermCode.key(code)
    fun label(code: String): String = com.luolit.app.core.model.TermCode.label(code)
    fun labelFrom(name: String): String = com.luolit.app.core.model.TermCode.labelFrom(name)
    fun ofDate(date: LocalDate): String = com.luolit.app.core.model.TermCode.ofDate(date)
    fun startOf(code: String): LocalDate? = com.luolit.app.core.model.TermCode.startOf(code)
    fun merge(primary: List<String>, secondary: List<String>): List<String> =
        com.luolit.app.core.model.TermCode.merge(primary, secondary)
}
