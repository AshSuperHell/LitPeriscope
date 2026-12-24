package com.luolit.app.feature.settings

//OpenSourceNoticesTest 守一条：这里写到的库都必须真的在依赖里，防止抄错或残留。
data class OpenSourceLibrary(
    val name: String,
    val author: String,
    val license: String,
    val role: String,
    val url: String,
)

val OPEN_SOURCE_LIBRARIES: List<OpenSourceLibrary> = listOf(
    OpenSourceLibrary(
        name = "Mochi Compose",
        author = "feice11",
        license = "Apache-2.0",
        role = "全部界面的组件与动效",
        url = "https://github.com/feice11/mochi-compose",
    ),
    OpenSourceLibrary(
        name = "Jetpack Compose",
        author = "Google / Android Open Source Project",
        license = "Apache-2.0",
        role = "原生界面的声明式框架",
        url = "https://developer.android.com/jetpack/compose",
    ),
    OpenSourceLibrary(
        name = "Glance AppWidget",
        author = "Google / Android Open Source Project",
        license = "Apache-2.0",
        role = "桌面小组件",
        url = "https://developer.android.com/jetpack/androidx/releases/glance",
    ),
    OpenSourceLibrary(
        name = "AndroidX",
        author = "Google / Android Open Source Project",
        license = "Apache-2.0",
        role = "生命周期、Activity、测试基座",
        url = "https://developer.android.com/jetpack/androidx",
    ),
    OpenSourceLibrary(
        name = "Kotlin & kotlinx.coroutines",
        author = "JetBrains",
        license = "Apache-2.0",
        role = "开发语言与协程调度",
        url = "https://kotlinlang.org",
    ),
    OpenSourceLibrary(
        name = "kotlinx.serialization",
        author = "JetBrains",
        license = "Apache-2.0",
        role = "快照与同步包的序列化",
        url = "https://github.com/Kotlin/kotlinx.serialization",
    ),
    OpenSourceLibrary(
        name = "kotlinx.collections.immutable",
        author = "JetBrains",
        license = "Apache-2.0",
        role = "界面用的不可变集合",
        url = "https://github.com/Kotlin/kotlinx.collections.immutable",
    ),
    OpenSourceLibrary(
        name = "OkHttp",
        author = "Square",
        license = "Apache-2.0",
        role = "全应用唯一的 HTTP 出口，含 WebDAV",
        url = "https://square.github.io/okhttp",
    ),
    OpenSourceLibrary(
        name = "ONNX Runtime",
        author = "Microsoft",
        license = "MIT",
        role = "登录验证码的本地识别",
        url = "https://onnxruntime.ai",
    ),
    OpenSourceLibrary(
        name = "Robolectric",
        author = "Robolectric 贡献者",
        license = "MIT",
        role = "单元测试里跑 Android 代码",
        url = "https://robolectric.org",
    ),
    OpenSourceLibrary(
        name = "JUnit 4",
        author = "JUnit 团队",
        license = "Eclipse Public License 1.0",
        role = "单元测试框架",
        url = "https://junit.org/junit4",
    ),
)
