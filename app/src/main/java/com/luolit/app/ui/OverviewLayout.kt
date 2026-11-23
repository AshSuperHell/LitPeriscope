package com.luolit.app.ui

/**
 * 概览页里一张卡的种类。名字会写进偏好文件，**改名等于丢掉老用户的排布**。
 *
 * 顺序即默认顺序：先「此刻」——现在在上什么课、饭卡还有多少钱、下一场考试还有几天；
 * 再「整学期」——进度走到哪；最后是「这一周」与「寝室电费」这两个回头看的汇总。
 * 时钟/校园卡那张合成卡在前，考试倒计时紧跟其后。
 */
enum class OverviewSection(val label: String) {
    Timeline("课程状态"),
    Card("校园卡余额"),
    Exams("考试倒计时"),
    Semester("学期进度"),
    ThisWeek("这一周"),
    Grades("寝室电费"),
}

/**
 * 概览页卡片的排布：**顺序** + **哪些卡被隐藏**。
 *
 * 和 [NavLayout] 是一对孪生：那边管「有哪些页」，这边管「首页上有哪些卡」。
 * 分开存是因为两者的变更频率与心理模型不同——页面排布是「界面结构」，
 * 卡片排布更像「我的首页想先看什么」，很多人会按学期阶段来回调。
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
            OverviewSection.Grades,
        )

        /**
         * 从偏好里还原。容错三条与 [NavLayout.parse] 同因：
         * 认不出的名字（旧版本删掉的卡、手改坏的）丢弃、重复项只留第一次、
         * 没提到的按枚举顺序补到末尾（升级新增卡时靠这条自动出现）。
         * 全被藏掉（脏数据或旧版本规则不同）就回落默认，不给空白首页。
         */
        fun parse(order: String, hidden: String): OverviewLayout {
            val parsed = order.split(',')
                .mapNotNull { name -> OverviewSection.entries.firstOrNull { it.name == name.trim() } }
                .distinct()
            val full = if (parsed == LEGACY_DEFAULT_ORDER) {
                OverviewSection.entries.toList()
            } else {
                parsed + OverviewSection.entries.filter { it !in parsed }
            }

            val hiddenSet = hidden.split(',')
                .mapNotNull { name -> OverviewSection.entries.firstOrNull { it.name == name.trim() } }
                .toSet()

            /*
             * 考试倒计时固定在时钟/校园卡那张合成卡后面。
             *
             * 只靠上面那条「旧默认顺序」迁移不够：设备上只要存过一次别的顺序
             * （哪怕只是曾经拖动过一张卡），旧位置就会原样保留，考试卡继续顶在首屏。
             * 这里统一收口一次，Web 与原生读到的都是「卡在前、考试在后」。
             */
            val fixed = run {
                val cardAt = full.indexOf(OverviewSection.Card)
                val examAt = full.indexOf(OverviewSection.Exams)
                if (cardAt < 0 || examAt < 0 || examAt > cardAt) return@run full
                val next = full.toMutableList()
                next.removeAt(examAt)
                // 移除考试后校园卡前移一位，插回 cardAt 就是紧跟在它后面
                next.add(cardAt, OverviewSection.Exams)
                next
            }

            val layout = OverviewLayout(order = fixed, hidden = hiddenSet)
            return if (layout.visible.isEmpty()) Default else layout
        }
    }
}
