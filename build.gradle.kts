plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}

/**
 * 发布前校验：`litkoi.versionName` 必须是语义化三段式，且当前 commit 的 tag 与之一致。
 *
 * 版本号规范：vMAJOR.MINOR.PATCH（v1 大版本不兼容、v1.1 功能更新、v1.1.1 优化与修复）。
 * 日期不再进版本号 —— 以前 `1.0-20261107` 这种写法会让「是否更新」依赖发布那天，
 * 同一天发两次修复只能靠改日期区分，版本比较还得猜哪一段是日期。
 *
 * 「检查更新」是拿远端 release 的 tag 和包内 versionName 比版本号的。两者不同源时，
 * 会出现「远端 tag 比包内新一天 → 提示更新 → 下载到的还是同一个包 → 再提示」的死循环
 * （v1.0 的 tag 是 1.0-20261107，包内却是 1.0-20261106，线上就踩过）。
 *
 * 没打 tag 时跳过 tag 校验，日常构建不受影响；但三段式格式任何时候都校验。
 */
tasks.register("checkVersionTag") {
    group = "verification"
    description = "校验 litkoi.versionName / versionCode 规则，且与 git tag 一致"

    doLast {
        if (providers.gradleProperty("litkoi.skipVersionCheck").getOrElse("false").toBoolean()) {
            logger.lifecycle("已跳过版本号校验（-Plitkoi.skipVersionCheck=true）")
            return@doLast
        }
        val version = providers.gradleProperty("litkoi.versionName").getOrElse("")
        val match = Regex("""(\d+)\.(\d+)\.(\d+)(?:-(beta|rc)\.(\d+))?""").matchEntire(version)
            ?: throw GradleException(
                "litkoi.versionName（${version.ifEmpty { "空" }}）格式不对。\n" +
                    "请写成 MAJOR.MINOR.PATCH 或 MAJOR.MINOR.PATCH-beta.N / -rc.N，不要带 v 前缀或日期。",
            )
        val major = match.groupValues[1].toLongOrNull()
        val minor = match.groupValues[2].toIntOrNull()
        val patch = match.groupValues[3].toIntOrNull()
        val channel = match.groupValues[4].lowercase()
        val pre = match.groupValues[5].toIntOrNull() ?: 0
        if (major == null || major < 0 || minor == null || minor !in 0..99 || patch == null || patch !in 0..99) {
            throw GradleException("litkoi.versionName（$version）的 MINOR / PATCH 必须在 0..99。")
        }
        if (channel.isNotEmpty() && pre !in 1..49) {
            throw GradleException("litkoi.versionName（$version）的 beta / rc 序号必须在 1..49。")
        }
        if (major.toString() != match.groupValues[1] ||
            minor.toString() != match.groupValues[2] ||
            patch.toString() != match.groupValues[3] ||
            (channel.isNotEmpty() && pre.toString() != match.groupValues[5])
        ) {
            throw GradleException("litkoi.versionName（$version）不能带前导零。")
        }
        val base = (major * 10_000L + minor * 100L + patch) * 100L
        val expectedCode = when (channel) {
            "beta" -> base - 100L + pre
            "rc" -> base - 50L + pre
            else -> base
        }
        val configuredCode = providers.gradleProperty("litkoi.versionCode").getOrElse("").toLongOrNull()
            ?: throw GradleException("litkoi.versionCode 不是数字。")
        if (configuredCode !in 1..2_100_000_000L || expectedCode > 2_100_000_000L) {
            throw GradleException("litkoi.versionCode（$configuredCode）超出 Android 允许范围 1..2100000000。")
        }
        // 2.6.2 是新公式启用前的最后一个测试版本；下一个版本起必须按公式填写 versionCode。
        val legacy = version == "2.6.2" && configuredCode == 20_602L
        if (!legacy && configuredCode != expectedCode) {
            throw GradleException(
                "litkoi.versionCode（$configuredCode）与 versionName（$version）不匹配，应为 $expectedCode。\n" +
                    "规则：base=(MAJOR*10000+MINOR*100+PATCH)*100；稳定版=base，beta.N=base-100+N，rc.N=base-50+N。",
            )
        }

        val proc = ProcessBuilder("git", "describe", "--tags", "--exact-match", "HEAD")
            .directory(rootDir)
            .redirectErrorStream(true)
            .start()
        val out = proc.inputStream.bufferedReader().use { it.readText() }.trim()
        if (proc.waitFor() != 0 || out.isEmpty()) {
            logger.lifecycle("当前提交没有 tag，跳过 tag 校验（日常构建）")
            return@doLast
        }
        val tag = out.removePrefix("v")
        if (tag != version) {
            throw GradleException(
                "git tag（$tag）与 litkoi.versionName（$version）不一致。\n" +
                    "检查更新按 tag 比较版本，两者不同会让用户反复收到同一个版本；" +
                    "请把 tag 改成 v$version 再发布。",
            )
        }
        logger.lifecycle("版本号校验通过：v$tag")
    }
}
