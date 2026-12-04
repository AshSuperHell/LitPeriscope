import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "com.luolit.app.core.data"
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        minSdk = 26
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
            all {
                it.maxHeapSize = "2g"
                // 与 :app 一致：Robolectric 的依赖与缓存全部指到工作区内的 tools/，
                // 离线可用，也不往系统盘写东西。没有工具链时退回 Robolectric 自己的默认目录。
                val tools = rootProject.file(
                    (findProperty("lit.tools.dir") as String?) ?: "../tools",
                )
                if (tools.isDirectory) {
                    val root = tools.resolve(".robolectric")
                    it.systemProperty("robolectric.dependency.dir", root.absolutePath)
                    it.systemProperty("robolectric.cache.dir", root.resolve("cache").absolutePath)
                    it.systemProperty("user.home", root.resolve("home").absolutePath)
                }
            }
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    api(project(":core:model"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
}
