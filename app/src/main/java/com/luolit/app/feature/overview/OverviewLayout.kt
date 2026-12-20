package com.luolit.app.feature.overview

/**
 * 概览页里一张卡的种类。名字会写进偏好文件，**改名等于丢掉老用户的排布**。
 *
 * 顺序即默认顺序：先「此刻」——现在在上什么课、饭卡还有多少钱、下一场考试还有几天；
 * 再「整学期」——进度走到哪；最后是「这一周」与「寝室电费」这两个回头看的汇总。
 * 时钟/校园卡那张合成卡在前，考试倒计时紧跟其后。
 *
 * `Power` 曾经叫 `Grades`（那一格原来是「学业」卡）。旧偏好里存的仍是 `Grades`，
 * [parse] 会把它映射回来，用户调过的顺序与显隐才不会丢。
 */
enum class OverviewSection(val label: String) {
    Timeline("课程状态"),
    Card("校园卡余额"),
    Power("寝室电费"),
    Bath("澡堂用水码"),
    Checkin("智能查寝"),
    Exams("考试倒计时"),
    Homework("待完成作业"),
    Semester("学期进度"),
    ThisWeek("这一周"),
}

/**
 * 概览页卡片的排布：**顺序** + **哪些卡被隐藏**。
 *
 * 它曾经有一个孪生兄弟 `NavLayout`（管「有哪些页」），两者模型几乎一样。但那一套
 * **界面层从来不读** —— 标签顺序由 `MochiTabScaffold` 的固定顺序决定 —— 已于
 * 2026-12-04 删除。**这一份是接通的**：`MainActivity` 把它传给概览页，
 * 页面真按它决定渲染哪些卡、什么顺序。
 *
 * 分开存的理由仍然成立：页面结构 vs「我的首页想先看什么」是两种心理模型，
 * 不该共用一个「恢复默认」。
 *
 * 几条规则：
 *  - **至少留一张卡**：整页空白会被当成加载失败，而不是「我自己全关了」；
 *    所以最后一张的开关会变成「固定」标，不给关；
 *  - **隐藏的卡保留原位置**：重新打开时回到它原来的次序，不用再挪一遍；
 *  - **新增区块自动补到末尾**：以后加卡时老用户的排布里没有它，[parse] 会补上。
 */
data class OverviewLayout(
    val order: List<OverviewSection>,
    val hidden: Set<OverviewSection> = emptySet(),
) {

    /** 真正会渲染的卡片，按用户排布的顺序。 */
    val visible: List<OverviewSection> = order.filter { it !in hidden }

    fun isVisible(section: OverviewSection): Boolean = section !in hidden

    /** 最后一张不给关，否则概览会变成一张白纸。已经藏起来的可以再打开。 */
    fun canHide(section: OverviewSection): Boolean =
        !isVisible(section) || visible.size > 1

    fun withVisible(section: OverviewSection, visible: Boolean): OverviewLayout {
        if (visible == isVisible(section)) return this
        if (!visible && !canHide(section)) return this
        val next = if (visible) hidden - section else hidden + section
        return copy(hidden = next)
    }

    /**
     * 上移 / 下移一格。
     *
     * 换的是整份 [order]（含隐藏项），所以隐藏的卡也跟着挪位置 —— 重新打开时它还在
     * 相邻处，而不是被甩到末尾。
     */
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

        /** 默认排布：枚举顺序，全部可见。 */
        val Default: OverviewLayout = OverviewLayout(order = OverviewSection.entries.toList())

        /**
         * 旧版默认顺序（考试在校园卡前面）。
         *
         * 用户没动过排布时，升级后直接迁到新默认，把考试倒计时挪到时钟卡下面；
         * 自己调过顺序的人保持原样，不擅自覆盖。
         */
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

        /** 电费卡改名前的枚举名；旧偏好里存的是它。 */
        private const val LEGACY_POWER_NAME = "Grades"

        private fun parseSection(raw: String): OverviewSection? {
            val name = raw.trim()
            if (name == LEGACY_POWER_NAME) return OverviewSection.Power
            return OverviewSection.entries.firstOrNull { it.name == name }
        }

        /**
         * 从偏好里还原。容错三条（丢脏名字、补缺失项、去重）与
         * 同类解析器一致：偏好是可以被手工改坏的字符串，不能假设它规整。
         * 认不出的名字（旧版本删掉的卡、手改坏的）丢弃、重复项只留第一次、
         * 没提到的按枚举顺序补到末尾（升级新增卡时靠这条自动出现）。
         * 全被藏掉（脏数据或旧版本规则不同）就回落默认，不给空白首页。
         */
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
