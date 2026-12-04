package com.luolit.app.data

import java.util.concurrent.atomic.AtomicInteger

/**
 * 账号代际：登录、退出、完全退出各 +1。
 *
 * 一次刷新要跑几十秒，期间用户完全可能点「退出登录」。如果不做代际判断，那个还在飞的
 * 协程会把刚清掉的余额、刚作废的快照重新写回磁盘，用户下次启动又看见「上一个人的余额」。
 * （`runCatching` 会连 `CancellationException` 一起吞掉，光靠 cancel 协程挡不住这条路径。）
 *
 * 以前它是 `TaskViewModel` 的一个私有 `Int`，五个 Manager 各拿一个 lambda 去读。
 * 现在状态层拆开了，代际必须是**所有协作者共用的一个数**，于是提到容器里。
 *
 * 用法固定为「进协程前取一次，每次写状态/落盘前比一次」：
 * ```
 * val gen = gate.current()
 * …
 * if (!gate.isCurrent(gen)) return@launch
 * ```
 */
class SessionGate {

    private val generation = AtomicInteger(0)

    fun current(): Int = generation.get()

    fun isCurrent(gen: Int): Boolean = generation.get() == gen

    /** 登录成功、退出、完全退出时调用。 */
    fun bump(): Int = generation.incrementAndGet()
}
