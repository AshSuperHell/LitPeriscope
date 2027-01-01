package com.openlit.litkoi.core.model

//只依赖字符码，不能用 hashCode()，后者在不同 JVM / 不同进程之间不保证一致，而小组件跑在另一个进程里。
object CourseColor {

    //页面与小组件各自的色板长度必须与它一致。
    const val PALETTE_SIZE = 6

    fun indexOf(course: String): Int {
        var hash = 0
        for (ch in course) hash = (hash * 31 + ch.code) % 1000
        return hash
    }

    fun slotOf(course: String): Int = indexOf(course) % PALETTE_SIZE
}