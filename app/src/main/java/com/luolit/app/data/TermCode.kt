package com.luolit.app.data

import java.time.LocalDate

/**
 * 学期代码的解析、归一与比较。
 *
 * 教务系统里同时存在两种写法，必须统一处理，否则同一个学期会被当成两个：
 *  - 日历 / 考试：纯数字 `YYYYH`，如 `202601` → 2026-2027 学年第一学期
 *  - 成绩：`YYYY-YYYY-H`，如 `2025-2026-2`
 *
 * 以前这套规则分散在 `DataService` 和 `OverviewLogic` 两处，各写一份；
 * 现在唯一实现在这里，两边只做转发。
 */
object TermCode {

    /** 只保留数字。 */
    fun digits(value: String): String = value.filter { it in '0'..'9' }

    fun isDigits(value: String): Boolean = value.isNotEmpty() && value.all { it.isDigit() }

    /** 解析结果：起始学年 + 学期序号（1 秋 / 2 春）。无法识别返回 null。 */
    private data class Parts(val startYear: Int, val half: Int)

    private fun parts(code: String): Parts? {
        val text = code.trim()
        if (text.isEmpty()) return null
        val chunks = text.split("-")
        if (chunks.size == 3) {
            if (!isDigits(chunks[0]) || (chunks[2] != "1" && chunks[2] != "2")) return null
            return Parts(chunks[0].toInt(), chunks[2].toInt())
        }
        if (chunks.size == 1 && text.length == 6 && isDigits(text)) {
            val year = text.substring(0, 4).toIntOrNull() ?: return null
            val half = text[5].digitToIntOrNull() ?: return null
            if (half != 1 && half != 2) return null
            return Parts(year, half)
        }
        return null
    }

    /**
     * 归一化成可比较、可排序的短键：`2026-2027-S1`。
     * 无法识别时原样返回，保证不丢数据。
     */
    fun key(code: String): String {
        val text = code.trim()
        val p = parts(text) ?: return text
        return "${p.startYear}-${p.startYear + 1}-S${p.half}"
    }

    /** 中文长标签：`2026-2027 学年第一学期`。无法识别返回空串，由调用方决定兜底文案。 */
    fun label(code: String): String {
        val p = parts(code) ?: return ""
        return "${p.startYear}-${p.startYear + 1} 学年${if (p.half == 1) "第一" else "第二"}学期"
    }

    /** 成绩接口给的是 `2025-2026-2` 这种名字，直接转长标签；不认识就原样保留。 */
    fun labelFrom(name: String): String {
        val p = parts(name)
        if (p != null) return label(name)
        return name.ifBlank { "未知学期" }
    }

    /**
     * 按某一天反推它属于哪个学期，返回 `YYYYH` 形式的学期代码。
     *
     * 为什么需要这个：教务的考试事件（`lx=ks`）是按**日期区间**批量拉的，
     * 一次请求可能横跨两个学期，所以学期不能沿用「这次请求是为哪个学期发的」，
     * 而要看这条记录本身落在哪天——秋季学期 8 月到次年 1 月，春季学期 2 月到 7 月。
     */
    fun ofDate(date: LocalDate): String {
        val month = date.monthValue
        val startYear = if (month >= 8) date.year else date.year - 1
        val half = if (month >= 8 || month <= 1) 1 else 2
        return "%04d0%d".format(startYear, half)
    }

    /**
     * 学期起始日：秋季为起始年的 8/1，春季为**次年的** 2/1。
     *
     * 春季那一半容易写错：`202502` 是 2025-2026 学年第二学期，它在 2026 年 2 月开学，
     * 不是 2025 年 2 月。少算这一年，取数区间就整体前移一年，拉到的全是上一个学年的考试。
     */
    fun startOf(code: String): LocalDate? {
        val p = parts(code) ?: return null
        val year = if (p.half == 1) p.startYear else p.startYear + 1
        return runCatching { LocalDate.of(year, if (p.half == 1) 8 else 2, 1) }.getOrNull()
    }

    /** 排序权重：学年 × 10 + 学期；无法识别的排最后。 */
    private fun order(key: String): Long {
        val match = Regex("(\\d{4})-(\\d{4})-S([12])").matchEntire(key) ?: return Long.MIN_VALUE
        val (year, _, half) = match.destructured
        return year.toLong() * 10 + half.toLong()
    }

    /**
     * 合并「考试出现的学期」与「成绩出现的学期」，归一去重后倒序。
     * 两个来源都不能漏：有的学期只有考试、有的只有成绩。
     */
    fun merge(primary: List<String>, secondary: List<String>): List<String> =
        (primary + secondary)
            .map { key(it) }
            .filter { it.isNotBlank() }
            .distinct()
            .sortedWith(compareByDescending<String> { order(it) }.thenBy { it })
}
