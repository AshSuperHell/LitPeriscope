package com.luolit.app.ui

/**
 * 底部导航的排布：**顺序** + **哪些页被隐藏**。
 *
 * 为什么要有这个类：分页、dock、横屏侧栏三处原来都直接读 `Route.entries`，页码就是
 * 枚举下标。一旦允许用户改顺序，下标与枚举顺序就对不上了 —— 点击「考试」会翻到
 * 第 2 页（枚举里是考试），但那一页上画的可能是别的页面。所以把「哪个位置是哪一页」
 * 收成一份显式的列表，三处统一从 [visible] 取，页码一律由 [pageOf] 换算。
 *
 * 几条不变的规则（都写在 [parse] 与 [withVisible] 里，UI 只负责展示）：
 *  - **设置页永远可见**：它是唯一的自救入口（登录态坏了、想改回来都在这儿），
 *    一旦能隐藏，误操作后就只剩重装一条路；
 *  - **隐藏的页面保留它在顺序里的位置**：重新显示时回到原处，不用再拖一遍；
 *  - **新增页面自动出现在末尾**：升级后 [Route] 多一项时，老用户的排布里没有它，
 *    [parse] 会补上且默认可见。
 */
data class NavLayout(
    val order: List<Route>,
    val hidden: Set<Route> = emptySet(),
) {

    /** 真正参与导航的页面，按用户排布的顺序。 */
    val visible: List<Route> = order.filter { it !in hidden }

    /** 某页在导航里的位置；不可见时返回 -1。 */
    fun pageOf(route: Route): Int = visible.indexOf(route)

    /** 位置上是哪一页；越界返回 null（排布刚变、分页还没校正时会读到）。 */
    fun routeAt(page: Int): Route? = visible.getOrNull(page)

    fun isVisible(route: Route): Boolean = route !in hidden

    /** 设置页不给隐藏。 */
    fun canHide(route: Route): Boolean = route != Route.Settings

    /**
     * 显示 / 隐藏某一页。
     *
     * 不允许隐藏设置页；也不允许把最后一页藏掉 —— 目前由「设置页不可隐藏」保证，
     * 这里再兜一道，将来若放开设置页也不会出现空导航。
     */
    fun withVisible(route: Route, visible: Boolean): NavLayout {
        if (visible == isVisible(route)) return this
        if (!visible && (!canHide(route) || visibleCount == 1)) return this
        val next = if (visible) hidden - route else hidden + route
        return copy(hidden = next)
    }

    /**
     * 上移 / 下移一格。
     *
     * 整份 [order] 一起换位（包括隐藏的页），长度不变，所以隐藏页的「坑位」也跟着走 ——
     * 重新显示时它还在相邻的位置，而不是被甩到最末尾。
     */
    fun moved(route: Route, up: Boolean): NavLayout {
        val from = order.indexOf(route)
        if (from < 0) return this
        val to = if (up) from - 1 else from + 1
        if (to !in order.indices) return this
        val next = order.toMutableList()
        next[from] = order[to]
        next[to] = order[from]
        return copy(order = next)
    }

    private val visibleCount: Int get() = visible.size

    fun encodeOrder(): String = order.joinToString(",") { it.name }

    fun encodeHidden(): String = hidden.joinToString(",") { it.name }

    companion object {

        /** 默认排布：枚举顺序，全部可见。 */
        val Default: NavLayout = NavLayout(order = Route.entries.toList())

        /**
         * 从偏好里还原。
         *
         * 三个容错都是必须的，因为这两串字符串会长期留在用户手机上：
         *  - 认不出的名字（旧版本删掉的页、手改偏好写坏的）直接丢弃；
         *  - 重复项只留第一次，否则同一个页面会占两格；
         *  - 没提到的页面按枚举顺序补到末尾 —— 升级新增页面时靠这条自动出现。
         */
        fun parse(order: String, hidden: String): NavLayout {
            val parsed = order.split(',')
                .mapNotNull { name -> Route.entries.firstOrNull { it.name == name.trim() } }
                .distinct()
            val full = parsed + Route.entries.filter { it !in parsed }

            val hiddenSet = hidden.split(',')
                .mapNotNull { name -> Route.entries.firstOrNull { it.name == name.trim() } }
                .filter { it != Route.Settings }
                .toSet()

            val layout = NavLayout(order = full, hidden = hiddenSet)
            // 全藏了（脏数据）就按默认来：宁可丢一次偏好，也不能给一个空导航
            return if (layout.visible.isEmpty()) Default else layout
        }
    }
}
