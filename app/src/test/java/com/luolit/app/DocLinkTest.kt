package com.luolit.app

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 文档硬约束：文档里的相对链接与源码路径必须真实存在。
 *
 * 为什么用测试守：文档漂移是**静默**的。引用一个已删除的测试或搬走的文件，
 * Markdown 预览不报错、编译也不报错，只有下次有人照着文档找过去才发现是空的。
 * 这与仓库里「代码齐全、入口没有」的静默失效是同一类问题。
 *
 * 这里只检查**可机械判定**的部分：
 * - Markdown 相对链接能落到真实文件；
 * - 反引号里的 `app/…`、`core/…`、`docs/…` 等完整路径存在。
 *
 * 行号、函数名、语义是否过期不做检查（那需要 review）。
 */
class DocLinkTest {

    /** 测试的工作目录是 `app/`。 */
    private val repoRoot = File("..")

    private val docs = buildList {
        add(repoRoot.resolve("README.md"))
        add(repoRoot.resolve("AGENTS.md"))
        add(repoRoot.resolve("CLAUDE.md"))
        addAll(repoRoot.resolve("docs").listFiles { file -> file.extension == "md" }.orEmpty())
    }

    private val markdownLink = Regex("""\[[^\]]*]\(([^)]+)\)""")
    private val backtickPath =
        Regex("""`([^`]+\.(?:kt|kts|md|toml|properties|xml|pro|yml|yaml|json))`""")

    private val rootPathPrefixes = listOf("app/", "core/", "docs/", "gradle/", ".github/", ".workflow/")
    private val rootFiles = setOf("README.md", "AGENTS.md", "CLAUDE.md", "build.gradle.kts", "settings.gradle.kts")

    @Test
    fun `文档里的相对链接都能落到真实文件`() {
        val missing = docs.flatMap { doc ->
            val dir = doc.absoluteFile.parentFile ?: repoRoot
            doc.readLines().flatMapIndexed { index, line ->
                markdownLink.findAll(line)
                    .map { it.groupValues[1] }
                    .filterNot { it.startsWith("http://") || it.startsWith("https://") || it.startsWith("#") || it.startsWith("mailto:") }
                    .map { it.substringBefore('#') }
                    .filter { it.isNotBlank() }
                    .filterNot { target -> dir.resolve(target).exists() }
                    .map { target -> "${doc.relativeTo(repoRoot)}:${index + 1} -> $target" }
                    .toList()
            }
        }
        assertTrue("文档里有打不开的相对链接：\n${missing.joinToString("\n")}", missing.isEmpty())
    }

    @Test
    fun `文档里引用的完整源码路径都存在`() {
        val missing = docs.flatMap { doc ->
            doc.readLines().flatMapIndexed { index, line ->
                backtickPath.findAll(line)
                    .map { it.groupValues[1] }
                    .filter { ref -> rootPathPrefixes.any(ref::startsWith) || ref in rootFiles }
                    .filterNot { ref -> repoRoot.resolve(ref).exists() }
                    .map { ref -> "${doc.relativeTo(repoRoot)}:${index + 1} -> $ref" }
                    .toList()
            }
        }
        assertTrue("文档里引用了不存在的源码路径：\n${missing.joinToString("\n")}", missing.isEmpty())
    }

    @Test
    fun `docs 索引覆盖所有文档`() {
        val index = repoRoot.resolve("docs/README.md")
        assertTrue("docs/README.md 不存在", index.isFile)
        val text = index.readText()
        val unlisted = repoRoot.resolve("docs")
            .listFiles { file -> file.extension == "md" && file.name != "README.md" }
            .orEmpty()
            .filterNot { text.contains(it.name) }
            .map { it.name }
        assertTrue("docs/README.md 没有收录：\n${unlisted.joinToString("\n")}", unlisted.isEmpty())
    }
}
