package com.luolit.app.core.data.sync

/**
 * 同步包里可以单独勾选的内容项。
 *
 * **只有官网拉不回来的东西**：课表、余额、电费这些是服务端数据的缓存，
 * 换台设备登录一次就回来了，不需要进同步包 —— 放进来的代价是包更大、
 * 冲突更多，还要让用户为它们做没有意义的选择。
 *
 * [key] 落进 `SharedPreferences`，不要改 —— 改了就相当于把所有人的勾选打回默认。
 */
enum class SyncItem(val key: String) {
    EXAMS("exams"),
    PREFS("prefs"),
}

/** 勾选项与存储值之间的互转。 */
object SyncScope {

    val ALL: Set<SyncItem> = SyncItem.entries.toSet()

    /** 「一个都不选」的存储值：空串与「没有这个键」重名，只能另给一个哨兵。 */
    private const val NONE = "none"

    /**
     * 解析存储值。
     *
     * 空串 = 全选：老用户没有这个键，升级后行为与以前完全一致。
     * 认不出任何一个键（配置被写坏）也退回全选，否则会变成「什么都不同步」，
     * 用户只会看到所有开关都灭着，却不知道为什么。
     */
    fun parse(raw: String): Set<SyncItem> {
        val text = raw.trim()
        if (text.isEmpty()) return ALL
        if (text == NONE) return emptySet()
        val keys = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val picked = SyncItem.entries.filter { it.key in keys }.toSet()
        return picked.ifEmpty { ALL }
    }

    fun encode(items: Set<SyncItem>): String {
        if (items.isEmpty()) return NONE
        return SyncItem.entries.filter { it in items }.joinToString(",") { it.key }
    }
}
