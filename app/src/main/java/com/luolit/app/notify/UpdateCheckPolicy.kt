package com.luolit.app.notify

import java.time.LocalDateTime

/**
 * 自动检查更新的时间规则。
 *
 * 需求是「每天 9 点以后第一次打开应用时查一次」，不是后台定时任务：
 * 所以判据只有两条 —— 已经过了 9 点，且今天还没查过。
 *
 * 抽成纯函数是为了能在 JVM 单测里验证跨天、9 点边界和重复打开。
 */
internal object UpdateCheckPolicy {

    const val START_HOUR: Int = 9

    fun isDue(lastCheckDate: String, now: LocalDateTime): Boolean =
        now.hour >= START_HOUR && lastCheckDate != today(now)

    fun today(now: LocalDateTime): String = now.toLocalDate().toString()
}
