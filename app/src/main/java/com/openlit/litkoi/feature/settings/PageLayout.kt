package com.openlit.litkoi.feature.settings

import com.openlit.litkoi.model.NavPage

//概览与课表不可关（NavPage.Required）：标签栏不能只剩一个页面，也不能只剩「页面设置」进不去的那种组合
data class PageLayout(
    val hidden: Set<NavPage> = emptySet(),
) {

    val visible: List<NavPage> = NavPage.entries.filter { it !in hidden }

    fun isVisible(page: NavPage): Boolean = page !in hidden

    fun canHide(page: NavPage): Boolean = page.canHide

    fun withVisible(page: NavPage, visible: Boolean): PageLayout {
        if (visible == isVisible(page)) return this
        if (!visible && !canHide(page)) return this
        val next = if (visible) hidden - page else hidden + page
        return copy(hidden = next)
    }

    fun encode(): String = hidden.joinToString(",") { it.key }

    companion object {

        val Default: PageLayout = PageLayout()

        fun parse(hidden: String): PageLayout {
            val parsed = hidden.split(',')
                .mapNotNull { NavPage.of(it) }
                .filter { it.canHide }
                .toSet()
            return PageLayout(hidden = parsed)
        }
    }
}
