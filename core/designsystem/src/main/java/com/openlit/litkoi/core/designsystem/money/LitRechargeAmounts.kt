package com.openlit.litkoi.core.designsystem.money

object LitRechargeAmounts {

    val Denominations: List<Int> = listOf(1, 5, 10, 20, 50, 100)

    const val CardMin: Int = 10
    const val CardMax: Int = 500

    //电费单次组合上限（元），避免无限累加导致数字溢出。
    const val PowerMax: Int = 9999

    val Power: List<String> = listOf("40", "80", "100", "200", "400")

    //必须是整数，农行那边只收整数。
    val Card: List<Int> = listOf(10, 20, 30, 50, 80, 100)

    //这件事必须两边共用一份：金额框允许用户随手打，1.、.5、07、 １２ 这类输入的处理方式若有分歧，就会出现「卡能充、电费不能充」的怪事。
    fun normalize(raw: String): String? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        val half = text.map { ch ->
            when (ch) {
                in '０'..'９' -> '0' + (ch - '０')
                '．', '。' -> '.'
                else -> ch
            }
        }.joinToString("")
        if (!HALF_WIDTH_AMOUNT.matches(half)) return null
        if (half.none { it in '1'..'9' }) return null
        val parts = half.split('.', limit = 2)
        val whole = parts[0].trimStart('0').ifEmpty { "0" }
        return if (parts.size == 2) "$whole.${parts[1]}" else whole
    }

    private val HALF_WIDTH_AMOUNT = Regex("""^\d+(\.\d{1,2})?$""")
}