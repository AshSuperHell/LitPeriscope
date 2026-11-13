package com.luolit.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luolit.app.ui.theme.Dim
import com.luolit.app.ui.theme.LocalExtraColors

/**
 * 帮助文档用的**最小 Markdown**。
 *
 * 只支持手册里真正用到的语法，不追求完整实现（没有引用嵌套、没有 HTML、没有脚注）：
 * 一份几百行的文档，为了「语法齐全」去引一个第三方解析库，代价是一个几万行、还要
 * 自己写渲染器的依赖 —— 而这里需要的只有标题、列表、表格、引用、代码块与行内强调。
 *
 * 解析与渲染分开：`parse` 是纯函数（单测直接喂字符串），Compose 只负责把
 * [MdBlock] 画出来。
 */

sealed interface MdBlock {
    data class Heading(val level: Int, val text: String) : MdBlock
    data class Paragraph(val text: String) : MdBlock
    data class Bullets(val items: List<MdItem>) : MdBlock
    data class Ordered(val items: List<MdItem>, val start: Int) : MdBlock
    data class Quote(val text: String) : MdBlock
    data class Code(val text: String) : MdBlock
    data class Table(val header: List<String>, val rows: List<List<String>>) : MdBlock
    data object Rule : MdBlock
}

/** 一条列表项；[level] 是缩进层级（0 起），最多两级。 */
data class MdItem(val text: String, val level: Int = 0)

object Markdown {

    fun parse(source: String): List<MdBlock> {
        val lines = source.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val out = ArrayList<MdBlock>(lines.size / 3)
        val paragraph = StringBuilder()
        var i = 0

        fun flushParagraph() {
            val text = paragraph.toString().trim()
            if (text.isNotEmpty()) out += MdBlock.Paragraph(text)
            paragraph.clear()
        }

        while (i < lines.size) {
            val raw = lines[i]
            val trimmed = raw.trim()

            // 代码块：``` 开头，直到下一个 ``` 或文件结束（未闭合也不吞掉后面的内容）
            if (trimmed.startsWith("```")) {
                flushParagraph()
                val body = StringBuilder()
                i++
                while (i < lines.size && !lines[i].trim().startsWith("```")) {
                    body.append(lines[i]).append('\n')
                    i++
                }
                if (i < lines.size) i++
                out += MdBlock.Code(body.toString().trimEnd())
                continue
            }

            if (trimmed.isEmpty()) {
                flushParagraph()
                i++
                continue
            }

            // 表格：本行以 | 开头，且下一行是 |---|---| 这样的分隔行
            if (trimmed.startsWith("|") && i + 1 < lines.size && isTableSeparator(lines[i + 1])) {
                flushParagraph()
                val header = tableCells(trimmed)
                i += 2
                val rows = ArrayList<List<String>>()
                while (i < lines.size && lines[i].trim().startsWith("|")) {
                    rows += tableCells(lines[i].trim())
                    i++
                }
                out += MdBlock.Table(header, rows)
                continue
            }

            if (trimmed == "---" || trimmed == "***" || trimmed == "___") {
                flushParagraph()
                out += MdBlock.Rule
                i++
                continue
            }

            val level = headingLevel(trimmed)
            if (level > 0) {
                flushParagraph()
                out += MdBlock.Heading(level, trimmed.drop(level).trim())
                i++
                continue
            }

            if (trimmed.startsWith(">")) {
                flushParagraph()
                val quote = ArrayList<String>()
                while (i < lines.size && lines[i].trim().startsWith(">")) {
                    quote += lines[i].trim().removePrefix(">").trim()
                    i++
                }
                out += MdBlock.Quote(quote.joinToString(" "))
                continue
            }

            val bullet = bulletItem(raw)
            if (bullet != null) {
                flushParagraph()
                val items = ArrayList<MdItem>()
                while (i < lines.size) {
                    val item = bulletItem(lines[i]) ?: break
                    items += item
                    i++
                    i = absorbContinuation(lines, i, items)
                }
                out += MdBlock.Bullets(items)
                continue
            }

            val ordered = orderedItem(raw)
            if (ordered != null) {
                flushParagraph()
                val items = ArrayList<MdItem>()
                val start = ordered.second
                while (i < lines.size) {
                    val item = orderedItem(lines[i]) ?: break
                    items += item.first
                    i++
                    i = absorbContinuation(lines, i, items)
                }
                out += MdBlock.Ordered(items, start)
                continue
            }

            paragraph.append(trimmed).append(' ')
            i++
        }
        flushParagraph()
        return out
    }

    /**
     * 把「列表项的续行」并进上一条。
     *
     * 手册里常有「一行写不完的条目」：手工折行后第二行只是缩进，没有新的 `-`。
     * 不合并的话，那半句会被当成一个独立段落，缩进也丢了。
     */
    private fun absorbContinuation(lines: List<String>, from: Int, items: MutableList<MdItem>): Int {
        var i = from
        while (i < lines.size) {
            val line = lines[i]
            if (line.isBlank()) break
            if (bulletItem(line) != null || orderedItem(line) != null) break
            if (!line.first().isWhitespace()) break
            if (line.trim().startsWith("|")) break
            val last = items.removeAt(items.lastIndex)
            items += last.copy(text = last.text + " " + line.trim())
            i++
        }
        return i
    }

    private fun headingLevel(line: String): Int {
        var n = 0
        while (n < line.length && line[n] == '#') n++
        if (n in 1..4 && n < line.length && line[n] == ' ') return n
        return 0
    }

    private fun isTableSeparator(line: String): Boolean {
        val t = line.trim()
        if (!t.startsWith("|")) return false
        return t.all { it == '|' || it == '-' || it == ':' || it == ' ' } && t.contains('-')
    }

    private fun tableCells(line: String): List<String> {
        var body = line.trim()
        if (body.startsWith("|")) body = body.drop(1)
        if (body.endsWith("|")) body = body.dropLast(1)
        return body.split('|').map { it.trim() }
    }

    private fun bulletItem(line: String): MdItem? {
        val indent = line.indexOfFirst { !it.isWhitespace() }
        if (indent < 0) return null
        val rest = line.substring(indent)
        val marker = when {
            rest.startsWith("- ") || rest.startsWith("* ") || rest.startsWith("+ ") -> rest.substring(2)
            else -> return null
        }
        return MdItem(marker.trim(), (indent / 2).coerceIn(0, 2))
    }

    private fun orderedItem(line: String): Pair<MdItem, Int>? {
        val indent = line.indexOfFirst { !it.isWhitespace() }
        if (indent < 0) return null
        val rest = line.substring(indent)
        val digits = rest.takeWhile { it.isDigit() }
        if (digits.isEmpty()) return null
        val after = rest.drop(digits.length)
        if (!(after.startsWith(". ") || after.startsWith(") "))) return null
        val number = digits.toIntOrNull() ?: 1
        return MdItem(after.drop(2).trim(), (indent / 2).coerceIn(0, 2)) to number
    }
}

/* ------------------------------------------------------------------ */
/* 渲染                                                                */
/* ------------------------------------------------------------------ */

@Composable
fun MdBlockView(block: MdBlock) {
    when (block) {
        is MdBlock.Heading -> MdHeading(block)
        is MdBlock.Paragraph -> Text(
            inline(block.text),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            lineHeight = 22.sp,
        )
        is MdBlock.Bullets -> MdList(block.items, ordered = false)
        is MdBlock.Ordered -> MdList(block.items, ordered = true, start = block.start)
        is MdBlock.Quote -> MdQuote(block.text)
        is MdBlock.Code -> MdCode(block.text)
        is MdBlock.Table -> MdTable(block)
        MdBlock.Rule -> Box(
            Modifier
                .fillMaxWidth()
                .padding(vertical = Dim.sm)
                .height(1.dp)
                .background(LocalExtraColors.current.hairline),
        )
    }
}

@Composable
private fun MdHeading(block: MdBlock.Heading) {
    val top = when (block.level) {
        1 -> Dim.xs
        2 -> Dim.section
        else -> Dim.gap
    }
    Column(Modifier.fillMaxWidth().padding(top = top)) {
        when (block.level) {
            // 一级：整份文档的标题
            1 -> Text(
                inline(block.text),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            // 二级：章。左侧一条主题色竖线，翻长文档时一眼能找到「章」的边界
            2 -> Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .width(3.dp)
                        .height(18.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(MaterialTheme.colorScheme.primary),
                )
                Spacer(Modifier.width(Dim.md))
                Text(
                    inline(block.text),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            // 三级：节
            3 -> Text(
                inline(block.text),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            else -> Text(
                inline(block.text),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MdList(items: List<MdItem>, ordered: Boolean, start: Int = 1) {
    Column(verticalArrangement = Arrangement.spacedBy(Dim.sm)) {
        items.forEachIndexed { index, item ->
            Row(Modifier.fillMaxWidth().padding(start = (item.level * 14).dp)) {
                Text(
                    if (ordered) "${start + index}." else "·",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (ordered) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.width(if (ordered) 22.dp else 14.dp),
                )
                Text(
                    inline(item.text),
                    style = MaterialTheme.typography.bodyMedium,
                    lineHeight = 21.sp,
                )
            }
        }
    }
}

@Composable
private fun MdQuote(text: String) {
    // height(IntrinsicSize.Min) 让左侧竖线与文字块等高：
    // 写死一个高度，两行文字时露短、四行时又露长，看着像错位
    Row(
        Modifier
            .fillMaxWidth()
            .height(androidx.compose.foundation.layout.IntrinsicSize.Min)
            .clip(RoundedCornerShape(6.dp))
            .background(LocalExtraColors.current.cardAlt)
            .padding(vertical = Dim.md),
    ) {
        Box(
            Modifier
                .width(3.dp)
                .fillMaxHeight()
                .background(LocalExtraColors.current.muted.copy(alpha = 0.5f)),
        )
        Text(
            inline(text),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 20.sp,
            modifier = Modifier.padding(horizontal = Dim.md),
        )
    }
}

@Composable
private fun MdCode(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(LocalExtraColors.current.cardAlt)
            .padding(Dim.md),
    )
}

@Composable
private fun MdTable(block: MdBlock.Table) {
    val columns = maxOf(block.header.size, block.rows.maxOfOrNull { it.size } ?: 0)
    if (columns == 0) return
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .border(1.dp, LocalExtraColors.current.hairline, RoundedCornerShape(8.dp)),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(LocalExtraColors.current.cardAlt)
                .padding(vertical = Dim.sm),
        ) {
            block.header.forEach { cell ->
                Text(
                    inline(cell),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f).padding(horizontal = Dim.sm),
                )
            }
        }
        block.rows.forEachIndexed { rowIndex, row ->
            if (rowIndex > 0) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(LocalExtraColors.current.hairline.copy(alpha = 0.7f)),
                )
            }
            Row(Modifier.fillMaxWidth().padding(vertical = Dim.sm)) {
                repeat(columns) { column ->
                    Text(
                        inline(row.getOrElse(column) { "" }),
                        style = MaterialTheme.typography.labelSmall,
                        lineHeight = 18.sp,
                        modifier = Modifier.weight(1f).padding(horizontal = Dim.sm),
                    )
                }
            }
        }
    }
}

/**
 * 行内语法：`**粗体**`、`` `代码` ``、`*斜体*`、`[文字](链接)`。
 *
 * 解析器只认这四种，遇到不认识的标记一律当普通字符输出 —— 手册里出现的 `*`、
 * 下划线、括号远多于真正需要转义的场合，宁可少解析，也不要吃掉正文。
 */
private fun inline(text: String): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < text.length) {
        when {
            text.startsWith("**", i) -> {
                val end = text.indexOf("**", i + 2)
                if (end > i) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        append(text.substring(i + 2, end))
                    }
                    i = end + 2
                } else {
                    append(text[i]); i++
                }
            }
            text[i] == '`' -> {
                val end = text.indexOf('`', i + 1)
                if (end > i) {
                    withStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            background = MutedCodeBackground,
                        ),
                    ) {
                        append(text.substring(i + 1, end))
                    }
                    i = end + 1
                } else {
                    append(text[i]); i++
                }
            }
            text[i] == '[' -> {
                val close = text.indexOf(']', i + 1)
                val open = if (close > i) text.indexOf('(', close) else -1
                val end = if (open >= 0) text.indexOf(')', open) else -1
                if (close > i && open == close + 1 && end > open) {
                    val label = text.substring(i + 1, close)
                    val url = text.substring(open + 1, end)
                    withLink(LinkAnnotation.Url(url)) {
                        withStyle(SpanStyle(color = LinkColour, fontWeight = FontWeight.Medium)) {
                            append(label)
                        }
                    }
                    i = end + 1
                } else {
                    append(text[i]); i++
                }
            }
            text[i] == '*' -> {
                val end = text.indexOf('*', i + 1)
                if (end > i + 1) {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                        append(text.substring(i + 1, end))
                    }
                    i = end + 1
                } else {
                    append(text[i]); i++
                }
            }
            else -> {
                append(text[i]); i++
            }
        }
    }
}

// 行内代码与链接的底色/颜色是全局固定值：它们属于「文档语义」，不随主题变
private val MutedCodeBackground = Color(0x1F888888)
private val LinkColour = Color(0xFF3B7DD8)
