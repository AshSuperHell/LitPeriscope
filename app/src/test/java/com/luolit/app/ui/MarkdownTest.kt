package com.luolit.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 手册的 Markdown 解析。
 *
 * 这份解析器是**为这一份文档写的**，不是通用实现：只认手册里出现的语法。
 * 因此测试的重点不是「支持多少语法」，而是「手册里真实出现的写法会不会被解析坏」——
 * 标题层级错位、表格丢列、列表项被吞掉，都是用户直接看得见的排版事故。
 */
class MarkdownTest {

    @Test
    fun `标题层级按井号数量`() {
        val blocks = Markdown.parse("# 总标题\n\n## 第一章\n\n### 1.1 小节\n")
        assertEquals(3, blocks.size)
        assertEquals(MdBlock.Heading(1, "总标题"), blocks[0])
        assertEquals(MdBlock.Heading(2, "第一章"), blocks[1])
        assertEquals(MdBlock.Heading(3, "1.1 小节"), blocks[2])
    }

    @Test
    fun `井号后面没有空格不算标题`() {
        val blocks = Markdown.parse("#标题不是标题")
        assertEquals(MdBlock.Paragraph("#标题不是标题"), blocks.single())
    }

    @Test
    fun `无序列表保留缩进层级`() {
        val blocks = Markdown.parse("- 第一层\n  - 第二层\n- 回到第一层\n")
        val list = blocks.single() as MdBlock.Bullets
        assertEquals(3, list.items.size)
        assertEquals(0, list.items[0].level)
        assertEquals(1, list.items[1].level)
        assertEquals(0, list.items[2].level)
        assertEquals("第二层", list.items[1].text)
    }

    @Test
    fun `有序列表记录起始序号`() {
        val blocks = Markdown.parse("1. 一\n2. 二\n3. 三\n")
        val list = blocks.single() as MdBlock.Ordered
        assertEquals(1, list.start)
        assertEquals(listOf("一", "二", "三"), list.items.map { it.text })
    }

    @Test
    fun `表格按竖线切分并丢掉首尾空列`() {
        val blocks = Markdown.parse(
            """
            | 项目 | 说明 |
            |---|---|
            | 服务器地址 | https://dav.jianguoyun.com/dav/ |
            | 应用密码 | 只显示一次 |
            """.trimIndent(),
        )
        val table = blocks.single() as MdBlock.Table
        assertEquals(listOf("项目", "说明"), table.header)
        assertEquals(2, table.rows.size)
        assertEquals("应用密码", table.rows[1][0])
    }

    @Test
    fun `分隔线单独成块 不会被当成列表`() {
        val blocks = Markdown.parse("上文\n\n---\n\n下文")
        assertEquals(3, blocks.size)
        assertEquals(MdBlock.Rule, blocks[1])
    }

    @Test
    fun `代码块整段保留 不做行内解析`() {
        val blocks = Markdown.parse("```\n**不是粗体**\n| 不是表格 |\n```")
        val code = blocks.single() as MdBlock.Code
        assertTrue(code.text.contains("**不是粗体**"))
        assertTrue(code.text.contains("| 不是表格 |"))
    }

    @Test
    fun `引用合并且去掉尖括号`() {
        val blocks = Markdown.parse("> 注意：应用密码不是登录密码。\n> 生成后只显示一次。")
        assertEquals(MdBlock.Quote("注意：应用密码不是登录密码。 生成后只显示一次。"), blocks.single())
    }

    @Test
    fun `手工折行的列表项并回上一条`() {
        val blocks = Markdown.parse(
            """
            - 第一次取回手册时，
              需要联网
            - 之后可以离线看
            """.trimIndent(),
        )
        val list = blocks.single() as MdBlock.Bullets
        assertEquals(2, list.items.size)
        assertEquals("第一次取回手册时， 需要联网", list.items[0].text)
    }

    @Test
    fun `段落之间的空行不会产生空块`() {
        val blocks = Markdown.parse("\n\n第一段\n\n\n第二段\n\n")
        assertEquals(
            listOf(MdBlock.Paragraph("第一段"), MdBlock.Paragraph("第二段")),
            blocks,
        )
    }

    @Test
    fun `手册本体能被完整解析`() {
        // 拿真实文档跑一遍：解析器与文档是配套维护的，改文档时这里会先炸。
        // 单测的工作目录是 app/ 模块，仓库根在上一级；两种路径都试一下，
        // 免得换个跑法（IDE / CI）就找不到文件。
        val file = listOf("docs/HELP.md", "../docs/HELP.md")
            .map { java.io.File(it) }
            .firstOrNull { it.isFile }
            ?: error("找不到 docs/HELP.md，工作目录=${java.io.File(".").absolutePath}")
        val blocks = Markdown.parse(file.readText())
        assertTrue("手册至少应该有几十个块", blocks.size >= 40)
        assertTrue("必须解析出章标题", blocks.any { it is MdBlock.Heading && it.level == 2 })
        assertTrue("WebDAV 一节必须有表格", blocks.count { it is MdBlock.Table } >= 5)
        // 每一块都要有内容，不能出现空标题/空段落（排版上就是一条莫名的空白）
        blocks.forEach { block ->
            when (block) {
                is MdBlock.Heading -> assertTrue(block.text.isNotBlank())
                is MdBlock.Paragraph -> assertTrue(block.text.isNotBlank())
                is MdBlock.Bullets -> assertTrue(block.items.isNotEmpty())
                is MdBlock.Table -> assertTrue(block.header.isNotEmpty() && block.rows.isNotEmpty())
                else -> Unit
            }
        }
    }
}
