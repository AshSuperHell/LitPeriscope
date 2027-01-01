package com.openlit.litkoi.core.model

//x… 线下公选（如 x摄影基础与鉴赏（线下）） 判定要求前缀后紧跟非 ASCII 字符（中文/书名号），避免误伤 Math…； 0 学分课程（入学教育）本来就不参与加权。
object GradeStats {

    const val EXCELLENT_LINE = 90.0

    const val EXCELLENT_GP_LINE = 4.0

    fun isGeneralElective(course: String): Boolean {
        if (course.length < 2) return false
        val head = course[0]
        if (head != 'm' && head != 'x') return false
        return course[1].code > 0x7F
    }

    fun counted(item: GradeItem): Boolean =
        item.credit > 0 && item.gp != null && !isGeneralElective(item.course)

    //前缀只对统计有意义（区分是否计入 GPA），对用户是噪音，列表里出现「m《论语》精读」 会被当成数据错误。
    //判定与 isGeneralElective 同源，避免两套规则各走各的。
    fun displayCourse(course: String): String =
        if (isGeneralElective(course)) course.substring(1) else course

    fun gpa(items: List<GradeItem>): Double? {
        var credit = 0.0
        var sum = 0.0
        for (item in items) {
            if (!counted(item)) continue
            credit += item.credit
            sum += item.credit * (item.gp ?: 0.0)
        }
        return if (credit > 0) sum / credit else null
    }

    fun average(items: List<GradeItem>): Double? {
        var credit = 0.0
        var sum = 0.0
        for (item in items) {
            val s = item.score ?: continue
            credit += item.credit
            sum += item.credit * s
        }
        return if (credit > 0) sum / credit else null
    }

    fun isExcellent(item: GradeItem): Boolean {
        val score = item.score
        if (score != null) return score >= EXCELLENT_LINE
        val gp = item.gp ?: return false
        return gp >= EXCELLENT_GP_LINE
    }

    fun excellentCount(items: List<GradeItem>): Int = items.count { isExcellent(it) }

    //学期统计、全部统计、搜索后的统计都走这里，避免三处各算一遍、口径悄悄分叉。
    fun statOf(items: List<GradeItem>): GradeStat {
        var credit = 0.0
        for (item in items) credit += item.credit
        return GradeStat(
            courses = items.size,
            credit = round2(credit),
            avg = average(items)?.let(::round2),
            gpa = gpa(items)?.let(::round2),
            excellent = excellentCount(items),
        )
    }

    private fun round2(value: Double): Double = Math.round(value * 100.0) / 100.0
}
