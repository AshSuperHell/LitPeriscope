import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

/**
 * 本地工具链目录（JDK / Android SDK / Gradle 缓存）。
 *
 * 约定放在工作区根的 `tools/`，可用 `-Plit.tools.dir=...` 覆盖。
 * 目录不存在时**不写死任何绝对路径**，让 Robolectric 退回自己的默认缓存，
 * 这样别人 clone 下来即使没有这套工具链也能构建与跑单测。
 */
val litToolsDir: File? = run {
    val configured = (findProperty("lit.tools.dir") as String?)?.let { rootProject.file(it) }
    (configured ?: rootProject.file("../tools")).takeIf { it.isDirectory }
}

android {
    namespace = "com.luolit.app"
    compileSdk = 36
    buildToolsVersion = "36.0.0"

    defaultConfig {
        // 包名与 namespace 解耦：namespace 决定 R / BuildConfig 的包路径（代码里的
        // `com.luolit.app`），applicationId 只决定安装后的身份。改名不需要动代码，
        // 也不需要为老用户做数据迁移——旧包保持原样，新包是全新安装。
        applicationId = "com.luolit.lite"
        minSdk = 26
        targetSdk = 36
        // 版本号只在 gradle.properties 里定义一次，发布 tag 必须与之相同
        versionCode = providers.gradleProperty("luolit.versionCode").getOrElse("10101").toInt()
        versionName = providers.gradleProperty("luolit.versionName").getOrElse("1.1.1")

        /*
         * onnxruntime 的 AAR 带四个 ABI，全带上包体直接翻倍。真机是 arm64，
         * x86_64 留给模拟器；armeabi-v7a / x86 直接不要。
         * Release 构建改走 splits.abi 拆包（单架构包再减约一半），Debug 保持全量方便真机/模拟器共用。
         */
        val isReleaseTask = gradle.startParameter.taskNames.any {
            it.contains("Release", ignoreCase = true)
        }
        if (!isReleaseTask) {
            ndk {
                abiFilters += listOf("arm64-v8a", "x86_64")
            }
        }
    }

    val isReleaseBuild = gradle.startParameter.taskNames.any {
        it.contains("Release", ignoreCase = true)
    }
    if (isReleaseBuild) {
        splits {
            abi {
                isEnable = true
                reset()
                include("arm64-v8a", "x86_64")
                isUniversalApk = false
            }
        }
    }

    /**
     * 签名配置从 keystore.properties 读取，该文件不进版本库。
     * 本地没有这个文件时退化为「不签名」的 release，仍能 assembleRelease 出未签名包，
     * 避免别人 clone 下来因为缺密钥直接构建失败。
     */
    val keystorePropsFile = rootProject.file("keystore.properties")
    val keystoreProps = Properties().apply {
        if (keystorePropsFile.exists()) {
            keystorePropsFile.inputStream().use { load(it) }
        }
    }
    val hasKeystore = keystoreProps.getProperty("storeFile") != null

    signingConfigs {
        if (hasKeystore) {
            create("local") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            /*
             * 也用同一把 key，不用系统默认的调试密钥。
             *
             * 手机/平板上早就装着 `keystore/luoli.jks` 签的包（那把也是 CN=Android Debug，
             * 只是不是本机 `~/.android/debug.keystore` 那把）。默认调试密钥签出来的包装不上去：
             * INSTALL_FAILED_UPDATE_INCOMPATIBLE —— 只能先卸载，登录态和缓存一起丢。
             * keystore.properties 里的说明本来就是"以后所有版本都必须用这一把签"。
             */
            if (hasKeystore) {
                signingConfig = signingConfigs.getByName("local")
            }
        }
        release {
            // 开 R8：包体约省一半，顺带做标识符混淆；规则见 proguard-rules.pro
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (hasKeystore) {
                signingConfig = signingConfigs.getByName("local")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        // 设置页要显示版本号，用 BuildConfig 统一来源，避免两处写死后不同步
        buildConfig = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
            all {
                it.maxHeapSize = "2g"
                // Robolectric 的依赖与缓存默认下到用户目录；有本地工具链时全部指到工作区内，
                // 既离线可用，也不往系统盘写东西。
                litToolsDir?.let { tools ->
                    val root = tools.resolve(".robolectric")
                    it.systemProperty("robolectric.dependency.dir", root.absolutePath)
                    it.systemProperty("robolectric.cache.dir", root.resolve("cache").absolutePath)
                    it.systemProperty("user.home", root.resolve("home").absolutePath)
                }
            }
        }
    }

    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}")
        /*
         * 让 .so 走传统打包（压缩进 APK 安装时解压）。
         * 默认的 uncompressed 模式会把 libonnxruntime.so 原样塞进包里（~32MB），
         * 压缩后只有十多 MB —— 这是包体从 48MB 降到 18MB 的关键一步。
         */
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

dependencies {
    val composeBom = platform(libs.compose.bom)
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(libs.compose.ui)
    implementation(libs.compose.ui.text.google.fonts)
    implementation(libs.compose.foundation)
    implementation(libs.compose.animation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material3.window.size)
    implementation(libs.compose.material.icons.core)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.compose.adaptive)

    implementation(libs.androidx.webkit)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.onnxruntime.android)

    testImplementation(libs.junit)
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.androidx.test.core)
}

/**
 * 打 release 包前先校验 tag 与 versionName 同源，避免发布后用户反复收到同一个版本。
 */
tasks.matching { it.name == "assembleRelease" }.configureEach {
    dependsOn(rootProject.tasks.named("checkVersionTag"))
}

/**
 * Web 主界面的构建（Vue 3 + Vite，产物直接落到 src/main/assets/www）。
 *
 * 默认**不跑**：APK 里带着已构建好的产物，没有 Node 的机器也能出包（CI、别人 clone 下来）。
 * 需要重建时加 `-Pweb`：
 *   ./gradlew -Pweb :app:assembleDebug
 * 这样"忘了跑 npm build"和"机器上没装 Node"都不会变成构建失败，只会是产物旧了一点。
 */
val webDir = rootProject.file("web")
val npmCmd = if (System.getProperty("os.name").startsWith("Windows")) "npm.cmd" else "npm"

val buildWeb = tasks.register<Exec>("buildWeb") {
    group = "build"
    description = "构建 Vue 主界面并写入 assets/www"
    workingDir = webDir
    commandLine(npmCmd, "run", "build")
}

tasks.matching { it.name == "preBuild" }.configureEach {
    if (project.hasProperty("web")) dependsOn(buildWeb)
}
