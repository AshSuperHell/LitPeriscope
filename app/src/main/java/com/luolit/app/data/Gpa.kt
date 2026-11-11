package com.luolit.app.data

/**
 * 绩点口径。
 *
 * 教务「平均学分绩点」的算式本身很简单：Σ(学分 × 课程绩点) / Σ学分。
 * 但它的分母**不包含通识选修课**（线上慕课、线下公选），而这些课的成绩
 * 往往偏高，一并算进去会把 GPA 抬高 0.05~0.23，与教务显示对不上。
 *
 * 成绩接口没有课程类别字段，只能按课程名前缀识别，这是本校教务自己的
 * 命名约定：
 *  - `m…` 线上慕课（如 `m《论语》精读`）
 *  - `x…` 线下公选（如 `x摄影基础与鉴赏（线下）`）
 *
 * 用 2024-2025 至 2025-2026 四个学期的真实成绩验证过：
 * 剔除这两类课后，逐学期结果与教务显示逐位一致（2.66 / 2.61 / 2.91 / 2.86）。
 *
 * 判定要求前缀后面紧跟非 ASCII 字符（中文/书名号），避免误伤 `Math…`
 * 这类正常课程名；0 学分课程（入学教育）本来就不参与加权。
 */
object Gpa {

    /** 是否为不计入 GPA 的通识选修课。 */
    fun isGeneralElective(course: String): Boolean {
        if (course.length < 2) return false
        val head = course[0]
        if (head != 'm' && head != 'x') return false
        return course[1].code > 0x7F
    }

    /** 该课程是否计入 GPA：有学分、且不是通识选修。 */
    fun counted(item: GradeItem): Boolean =
        item.credit > 0 && item.gp != null && !isGeneralElective(item.course)

    /** 教务口径的加权平均绩点；没有可计入的课程时返回 null。 */
    fun of(items: List<GradeItem>): Double? {
        var credit = 0.0
        var sum = 0.0
        for (item in items) {
            if (!counted(item)) continue
            credit += item.credit
            sum += item.credit * (item.gp ?: 0.0)
        }
        return if (credit > 0) sum / credit else null
    }
}
