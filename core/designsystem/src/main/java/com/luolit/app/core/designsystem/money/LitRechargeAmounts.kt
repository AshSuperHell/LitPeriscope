package com.luolit.app.core.designsystem.money

/**
 * 充值的金额规则与快选档位。
 *
 * ## 为什么放在 `core:designsystem` 而不是各自的 feature
 *
 * 校园卡与电费是**两套后端、两套规则**：卡走农行下单，只收 10–500 的整数；
 * 电费走智慧用电的支付页，接受两位小数。但「给用户几个点一下就好的金额」这件事
 * 两边是同一个交互，界面也该长得一样 —— 各写一份迟早在两处出现不同的档位。
 *
 * 这里只放**两边共用的部分**：快选档位与「输入的是不是个像样的金额」。
 * 真正的上下限校验仍留在各自的 Service 里（`CardRechargeService.validateAmount` /
 * `ZhydService.validateRechargeAmount`），因为它们是接口契约的一部分，不该由界面代管。
 */
object LitRechargeAmounts {

    /** 融球拖动充值面额（元）：校园卡与电费共用，自由拖入组合目标金额。 */
    val Denominations: List<Int> = listOf(1, 5, 10, 20, 50, 100)

    /** 校园卡农行通道允许的金额范围（与后端校验保持一致，用于前端交互引导）。 */
    const val CardMin: Int = 10
    const val CardMax: Int = 500

    /** 电费单次组合上限（元），避免无限累加导致数字溢出。 */
    const val PowerMax: Int = 9999

    /** 电费快选档位（元）。一次充得多，档位比校园卡大一档。 */
    val Power: List<String> = listOf("40", "80", "100", "200", "400")

    /** 校园卡快选档位（元）。必须是整数 —— 农行那边只收整数。 */
    val Card: List<Int> = listOf(10, 20, 30, 50, 80, 100)

    /**
     * 把输入框里的字整理成「可以交给接口」的样子，不像金额时返回 `null`。
     *
     * 只做**格式**判断（是不是正数、最多两位小数），不判断上下限 ——
     * 上限属于各自的后端契约。
     *
     * 这件事必须两边共用一份：金额框允许用户随手打，`1.`、`.5`、`07`、
     * `１２` 这类输入的处理方式若有分歧，就会出现「卡能充、电费不能充」的怪事。
     */
    fun normalize(raw: String): String? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        // 全角数字与全角点在中文输入法下很容易混进来，先折成半角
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

    /** 正数，最多两位小数。不限制整数位数，上限由各自的 Service 判。 */
    private val HALF_WIDTH_AMOUNT = Regex("""^\d+(\.\d{1,2})?$""")
}