# 洛lit 本地开发与平板联调环境

> 本文件为**本机环境备忘**，不入版本库（已在 `.gitignore` 中忽略）。
> 最后更新：2026-11-06

## 1. 分支现状

| 分支 | 提交 | 说明 |
|---|---|---|
| `master`（当前） | `c0e6a85` 洛lit 0.1-20261105：Kotlin + Compose 重写 | 唯一开发分支，跟踪 `origin/master`，与远程同步 |
| `origin/main` | `c0e6a85` | 已与 master 同点，保留但不再使用 |

> 旧版 Java + WebView 实现（`b5b4911`，包名 `cn.lit.kb`）已按要求彻底删除：本地分支与远程 `backup-master-java` 均已清除。

## 2. 工具链路径

| 组件 | 路径 |
|---|---|
| JDK 17 | `D:\Coding_File\MUI\.toolchain\jdk-17.0.20.1+1` |
| Android SDK | `D:\Coding_File\MUI\.toolchain\android-sdk` |
| Gradle 缓存 | `D:\Coding_File\MUI\.toolchain\gradle-home` |
| adb | `C:\apps\platform-tools\adb.exe` |
| sdkmanager | `<SDK>\cmdline-tools\latest\bin\sdkmanager.bat` |

已安装 SDK 组件：`platforms;android-36`、`build-tools;36.0.0`、`platforms;android-35`、`build-tools;35.0.0`、`platform-tools 37.0.1`。
`local.properties` 已写好 `sdk.dir`（该文件不入库）。

## 3. 构建命令

`JAVA_HOME`、`ANDROID_HOME`、`GRADLE_USER_HOME` 当前都**没有**设为系统环境变量，每次构建前需在 shell 内显式赋值：

```powershell
$env:JAVA_HOME       = "D:\Coding_File\MUI\.toolchain\jdk-17.0.20.1+1"
$env:ANDROID_HOME    = "D:\Coding_File\MUI\.toolchain\android-sdk"
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
$env:GRADLE_USER_HOME = "D:\Coding_File\MUI\.toolchain\gradle-home"

cd C:\Users\ling\Documents\Documents\lit_-periscope
.\gradlew.bat :app:assembleDebug --console=plain
```

产物：`app\build\outputs\apk\debug\app-debug.apk`（约 16.5 MB）
首次全量构建约 8 分钟；后续增量构建 30 秒内。

## 4. 测试平板

| 项目 | 值 |
|---|---|
| 型号 | 小米平板 `25053RP5CC`（`violin`） |
| 序列号 | `0800441205441540` |
| 系统 | Android 17（API 37），HyperOS `V816` / OS4.0.0.14.XOTCNXM |
| ABI | `arm64-v8a` |
| 分辨率 / 密度 | 2136×3200，400 dpi |
| 连接方式 | USB（`adb devices` 中稳定显示为 `device`） |

### 已做的设备准备

- `svc power stayon usb` 与 `settings put global stay_on_while_plugged_in 3`：插 USB 时屏幕不熄灭，方便连续测试。
- 测试期间屏幕保持唤醒（`mWakefulness=Awake`），未锁屏。
- 已安装 debug 版 `com.luolit.app`（`DEBUGGABLE`，versionName `0.1-20261105`），启动正常，无崩溃。

### ⚠️ 签名冲突（重要）

平板上原先装的是**私有签名 release 版**（证书 `CN=Luo-lit, OU=App, O=Luo-lit, L=Luoyang, ST=Henan, C=CN`，SHA-256 `d876e169…21f4`），
而本地构建的 debug 版用 Android 默认调试证书（SHA-256 `47b86fa7…61cb`），**无法覆盖安装**：
`INSTALL_FAILED_UPDATE_INCOMPATIBLE`。

已通过卸载旧版解决。**这意味着平板上原有数据（登录态、课表缓存）已被清空**，需要重新登录教务系统。

将来的两种处理方式：

1. **继续用 debug 版测试**（当前状态）：每次 `adb install -r` 或 Android Studio Run 都能直接覆盖，最省事。
2. **要出 release 包**：需要 `keystore.properties` + `.jks`，但本机当前**找不到**这两样东西（`D:\Projects\Luo-lit` 路径在 `app/build.gradle.kts` 的 robolectric 配置中出现，但该目录不存在）。
   若要恢复原签名，需找回原 keystore；否则只能生成新 keystore，出包后同样要卸载重装。

## 5. 常用 adb 命令

```powershell
$adb = "C:\apps\platform-tools\adb.exe"
$s   = "0800441205441540"

& $adb devices -l                              # 确认连接
& $adb -s $s install -r app\build\outputs\apk\debug\app-debug.apk
& $adb -s $s uninstall com.luolit.app          # 签名冲突时才需要
& $adb -s $s shell monkey -p com.luolit.app -c android.intent.category.LAUNCHER 1
& $adb -s $s logcat -c                         # 清日志
& $adb -s $s logcat -d -b crash                # 只看崩溃
& $adb -s $s shell screencap -p /sdcard/_s.png
& $adb -s $s pull /sdcard/_s.png test-artifacts\shot.png
& $adb -s $s shell rm -f /sdcard/_s.png
```

截图、日志等本地产物统一放 `test-artifacts/`（已加入 `.gitignore`）。

## 6. 已知构建警告（不影响运行）

- `LoginActivity.kt:44` `setDecorFitsSystemWindows` 已废弃
- `LoginActivity.kt:110` `databaseEnabled` 已废弃
- Gradle 8.13 提示存在与 Gradle 9.0 不兼容的废弃用法
- `libandroidx.graphics.path.so` 无法 strip，原样打包

## 7. 待办

- [ ] 在平板上重新登录教务系统，验证课表 / 成绩同步
- [ ] 确认 release 签名方案（找回原 keystore 或换新）
- [ ] 决定 `origin/main` 的去留（内容已与 master 相同）
