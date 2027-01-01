package com.openlit.litkoi.core.designsystem.money

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

//这段逻辑被校园卡与电费两处共用，所以它必须对两边的输入都成立：校园卡要整数、电费要两位小数，而用户在两处打字的习惯是一样的（都会打出
//任何一边单独处理，就会出现「卡能充、电费不能充」这种没道理的区别。
class LitRechargeAmountsTest {

    @Test
    fun `普通整数原样通过`() {
        assertEquals("50", LitRechargeAmounts.normalize("50"))
        assertEquals("1", LitRechargeAmounts.normalize("1"))
    }

    @Test
    fun `两位小数保留`() {
        assertEquals("10.5", LitRechargeAmounts.normalize("10.5"))
        assertEquals("10.55", LitRechargeAmounts.normalize("10.55"))
    }

    @Test
    fun `前导零被吃掉但不改变数值`() {
        assertEquals("7", LitRechargeAmounts.normalize("07"))
        assertEquals("7.5", LitRechargeAmounts.normalize("007.5"))
    }

    @Test
    fun `全零不算有效金额`() {
        assertNull(LitRechargeAmounts.normalize("0"))
        assertNull(LitRechargeAmounts.normalize("000"))
        assertNull(LitRechargeAmounts.normalize("0.00"))
    }

    @Test
    fun `半成品输入不通过`() {
        assertNull("空的", LitRechargeAmounts.normalize(""))
        assertNull("只有点", LitRechargeAmounts.normalize("."))
        assertNull("小数点后没数", LitRechargeAmounts.normalize("1."))
        assertNull("三位小数", LitRechargeAmounts.normalize("1.234"))
        assertNull("负号", LitRechargeAmounts.normalize("-10"))
    }

    @Test
    fun `全角数字与全角点折成半角`() {
        assertEquals("10", LitRechargeAmounts.normalize("１０"))
        assertEquals("10.5", LitRechargeAmounts.normalize("１０．５"))
    }

    @Test
    fun `全角句号当小数点后没数字仍然不通过`() {
        assertNull(LitRechargeAmounts.normalize("３。"))
    }

    //快选档位必须落在各自后端允许的范围内。
    @Test
    fun `校园卡档位都在 10 到 500 的整数区间`() {
        assertEquals("快选必须保持升序，否则界面上的按钮顺序看着像乱排", LitRechargeAmounts.Card.sorted(), LitRechargeAmounts.Card)
        LitRechargeAmounts.Card.forEach { amount ->
            assertEquals("校园卡档位 $amount 应当是整数", true, amount in 10..500)
        }
    }

    @Test
    fun `电费档位都能通过自身校验`() {
        LitRechargeAmounts.Power.forEach { preset ->
            assertEquals("电费档位 $preset 必须是规范形式", preset, LitRechargeAmounts.normalize(preset))
        }
    }
}