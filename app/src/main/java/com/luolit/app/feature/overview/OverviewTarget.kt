package com.luolit.app.feature.overview

/**
 * 概览卡片能把人送到哪里。
 *
 * 上一版这里是裸 `String`（`onOpenRoute("bath")`），结果是**点了没反应也不报错** ——
 * `"bath"` 没有对应页面，外壳的路由表里查不到，`fromRoute` 返回 null，静默吞掉。
 * 换成枚举之后，能发出去的目标就是这一份清单的全部，多写一个编译不过。
 *
 * 澡堂、查寝这两张卡暂时**没有目标**：新界面只有五个一级标签，这两个模块的详情页
 * 还没做。它们的卡片做成纯展示（不给点击），等 M7 补页面时再往这里加一项 ——
 * 「能点但点了不动」比「不能点」更伤人。
 */
enum class OverviewTarget(val route: String) {
    /** 课表页，「这一周」卡与学期进度的某一周都跳这里 */
    Schedule("schedule"),

    /** 考试页，「考试倒计时」卡跳这里 */
    Exams("exams"),
}