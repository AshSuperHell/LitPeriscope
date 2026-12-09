package com.luolit.app.feature.settings

import com.luolit.app.model.NavPage

/**
 * 底部标签栏显示哪些页面。
 *
 * 与 `OverviewLayout` 是两件事：那个管「首页先看什么」，这个管「底部有哪几页」。
 * 两者都**真的被渲染层读**（`NativeApp` 按 [visible] 生成标签），这是与已删除的
 * `NavLayout` 最大的区别 —— 那个模型齐全但界面从不读，等于没做。
 *
 * 几条规则：
 *  - **概览与课表不可关**（[NavPage.Required]）：标签栏不能只剩一个页面，
 *    也不能只剩「页面设置」进不去的那种组合；
 *  - **存 key 不存下标**：调整枚举顺序不会把「考试」的开关读到「成绩」上去；
 *  - **认不出的名字丢掉**：偏好是可以被手改坏的字符串。
 *
 * 没有「顺序」：标签顺序固定。曾经可排序的 `NavLayout` 从来没被界面读过，
 * 顺序跟着枚举走反而让人一眼能对上代码。
 */
data class PageLayout(
    val hidden: Set<NavPage> = emptySet(),
) {

    /** 真正会出现在标签栏里的页面，按枚举顺序。 */
    val visible: List<NavPage> = NavPage.entries.filter { it !in hidden }

    fun isVisible(page: NavPage): Boolean = page !in hidden

    /**
     * 能不能关掉。
     *
     * 概览与课表恒为 false；其余页面随便关 —— 标签栏最少还有两页，
     * 不存在「一页都不剩」的组合，所以不需要像概览卡那样再判「最后一张」。
     */
    fun canHide(page: NavPage): Boolean = page.canHide

    fun withVisible(page: NavPage, visible: Boolean): PageLayout {
        if (visible == isVisible(page)) return this
        if (!visible && !canHide(page)) return this
        val next = if (visible) hidden - page else hidden + page
        return copy(hidden = next)
    }

    fun encode(): String = hidden.joinToString(",") { it.key }

    companion object {

        /** 默认：五页全开。 */
        val Default: PageLayout = PageLayout()

        /**
         * 从偏好还原。
         *
         * 认不出的名字（旧版本删掉的页、手改坏的）直接丢弃；不可关闭的页面即使
         * 出现在隐藏串里也放出来 —— 否则一次手工导入就能把概览关掉，用户连
         * 「页面设置」都进不去。
         */
        fun parse(hidden: String): PageLayout {
            val parsed = hidden.split(',')
                .mapNotNull { NavPage.of(it) }
                .filter { it.canHide }
                .toSet()
            return PageLayout(hidden = parsed)
        }
    }
}
