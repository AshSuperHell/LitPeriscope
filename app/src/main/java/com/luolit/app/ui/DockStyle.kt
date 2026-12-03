package com.luolit.app.ui

/**
 * 底栏形态，是**用户偏好**而不是界面实现。
 *
 * 它被 `Store` 持久化、被 `TaskViewModel` 读写、被 `WebState` 序列化给前端，
 * 所以旧界面归档时不能跟着走，单独留在这里。
 * 视觉实现见 `docs/reference/compose-neo-2.0/DockBar.kt`，原生重写时按新设计重做。
 */
enum class DockStyle(val label: String) {
    /** 通栏底栏，占据自己的位置，选中项一块圆角色块。 */
    Classic("经典"),

    /** 悬浮在内容之上的胶囊，不占位，选中项跟着页面连续滑动。 */
    Capsule("胶囊"),
    ;

    companion object {
        fun of(name: String?): DockStyle =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: Classic
    }
}
