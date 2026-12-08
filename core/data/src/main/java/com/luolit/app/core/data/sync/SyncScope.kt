package com.luolit.app.core.data.sync

/**
 * 同步包里可以单独勾选的内容项。
 *
 * 存在的理由：整包同步把「课表」「考试」「电费」「主题」绑在一起，
 * 只想要课表的人也会被覆盖设置，反过来只想要设置的人也会把课表冲掉。
 * 现在由用户决定传什么、取什么。
 *
 * [key] 落进 `SharedPreferences`，不要改 —— 改了就相当于把所有人的勾选打回默认。
 */
enum class SyncItem(val key: String) {
    SNAPSHOT("snapshot"),
    EXAMS("exams"),
    CARD("card"),
    POWER("power"),
    BATH("bath"),
    CHECKIN("checkin"),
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
