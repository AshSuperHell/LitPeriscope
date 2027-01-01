package com.openlit.litkoi.feature.overview

enum class OverviewSection(val label: String) {
    Timeline("课程状态"),
    Card("校园卡余额"),
    Power("寝室电费"),
    Bath("澡堂用水码"),
    Checkin("签到与查寝"),
    Exams("考试倒计时"),
    Homework("待完成作业"),
    Semester("学期进度"),
    ThisWeek("这一周"),
}

data class OverviewLayout(
    val order: List<OverviewSection>,
    val hidden: Set<OverviewSection> = emptySet(),
) {

    val visible: List<OverviewSection> = order.filter { it !in hidden }

    fun isVisible(section: OverviewSection): Boolean = section !in hidden

    //最后一张不给关，否则概览会变成一张白纸。
    fun canHide(section: OverviewSection): Boolean =
        !isVisible(section) || visible.size > 1

    fun withVisible(section: OverviewSection, visible: Boolean): OverviewLayout {
        if (visible == isVisible(section)) return this
        if (!visible && !canHide(section)) return this
        val next = if (visible) hidden - section else hidden + section
        return copy(hidden = next)
    }

    fun moved(section: OverviewSection, up: Boolean): OverviewLayout {
        val from = order.indexOf(section)
        if (from < 0) return this
        val to = if (up) from - 1 else from + 1
        if (to !in order.indices) return this
        val next = order.toMutableList()
        next[from] = order[to]
        next[to] = order[from]
        return copy(order = next)
    }

    fun encodeOrder(): String = order.joinToString(",") { it.name }

    fun encodeHidden(): String = hidden.joinToString(",") { it.name }

    companion object {

        val Default: OverviewLayout = OverviewLayout(order = OverviewSection.entries.toList())

        private val LEGACY_DEFAULT_ORDER = listOf(
            OverviewSection.Timeline,
            OverviewSection.Exams,
            OverviewSection.Card,
            OverviewSection.Semester,
            OverviewSection.ThisWeek,
            OverviewSection.Power,
        )

        private val V2_DEFAULT_ORDER = listOf(
            OverviewSection.Timeline,
            OverviewSection.Card,
            OverviewSection.Exams,
            OverviewSection.Semester,
            OverviewSection.ThisWeek,
            OverviewSection.Power,
        )

        private val V3_DEFAULT_ORDER = listOf(
            OverviewSection.Timeline,
            OverviewSection.Card,
            OverviewSection.Power,
            OverviewSection.Bath,
            OverviewSection.Checkin,
            OverviewSection.Exams,
            OverviewSection.Semester,
            OverviewSection.ThisWeek,
        )

        private const val LEGACY_POWER_NAME = "Grades"

        private fun parseSection(raw: String): OverviewSection? {
            val name = raw.trim()
            if (name == LEGACY_POWER_NAME) return OverviewSection.Power
            return OverviewSection.entries.firstOrNull { it.name == name }
        }

        //容错三条（丢脏名字、补缺失项、去重）与同类解析器一致：偏好是可以被手工改坏的字符串，不能假设它规整。
        //全被藏掉（脏数据或旧版本规则不同）就回落默认，不给空白首页。
        fun parse(order: String, hidden: String): OverviewLayout {
            val parsed = order.split(',')
                .mapNotNull { parseSection(it) }
                .distinct()
            val full = if (
                parsed == LEGACY_DEFAULT_ORDER ||
                parsed == V2_DEFAULT_ORDER ||
                parsed == V3_DEFAULT_ORDER
            ) {
                OverviewSection.entries.toList()
            } else {
                parsed + OverviewSection.entries.filter { it !in parsed }
            }

            val hiddenSet = hidden.split(',')
                .mapNotNull { parseSection(it) }
                .toSet()

            val layout = OverviewLayout(order = full, hidden = hiddenSet)
            return if (layout.visible.isEmpty()) Default else layout
        }
    }
}
