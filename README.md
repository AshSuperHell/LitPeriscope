# 洛lit · Luo-lit

洛阳理工学院教务客户端。Kotlin + Jetpack Compose 原生 Android 应用，支持课表、成绩查询与桌面小组件。

> 只读访问教务接口，不修改任何教务数据。登录态仅保存在本机。

## 功能

### 课表
- **周课表**：7 天网格视图，按周切换；课程卡片显示课程名、教室（校区/教室号分两行）、节次
- **今日时间轴**（概览页）：每节课一个节点 + 唯一的「现在」节点；此刻没课时显示「现在 FREE」，空档不占行
- **学期进度条**：一排小竖条代表每周；长按拖动选周、松手跳转
- **桌面小组件**：2×3 与 4×3 两种规格，按天显示当日课程；随 App 数据刷新自动更新；点击卡片打开 App

### 长按「课表」呼出周次轴
- 竖屏：底部导航栏原地展开为横向周次带，左右滑动点选切周
- 横屏：左侧栏导航区变为纵向周次带，上下滑动点选
- 收起有平滑过渡动效；离开课表页自动收起

### 成绩
- GPA / 加权均分 / 总学分 / 课程数四项汇总（本地按学分加权计算）
- 按学期分组展示每门课的成绩与绩点
- 课程搜索过滤

### 其他
- **检查更新**：通过 Gitee Releases API 检测新版本，按发行时间选取最新 release，版本号比较兼容 `v` 前缀；发现新版本可直接跳转下载
- **账号同步**：生成二维码在另一台设备扫码登录，不会顶掉当前设备
- **主题与字号**：跟随系统 / 浅色 / 深色，字号可调
- **刷新反馈**：按钮内联转圈 / 对号 / 叉号，无弹窗打断

## 构建环境

| 依赖 | 版本 |
|---|---|
| Android Gradle Plugin | 8.x |
| JDK | 17 |
| compileSdk / targetSdk | 36 |
| minSdk | 26 |
| Kotlin | 2.1 |
| Compose BOM | 2025.04.01 |

```powershell
# Windows 示例（路径按实际工具链调整）
$env:JAVA_HOME = "D:\Coding_File\MUI\.toolchain\jdk-17.0.20.1+1"
$env:ANDROID_HOME = "D:\Coding_File\MUI\.toolchain\android-sdk"
$env:GRADLE_USER_HOME = "D:\Coding_File\MUI\.toolchain\gradle-home"
.\gradlew.bat :app:assembleDebug
```

产物：`app/build/outputs/apk/debug/app-debug.apk`

## 测试

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

- `OverviewLogicTest`：课表布局、时间轴、学期进度、地点拆分等纯逻辑（69 个）
- `UpdateCheckerTest`：版本比较与更新检测（12 个）

## 项目结构

```
app/src/main/java/com/luolit/app/
├── data/            # 教务接口（LitApi）、存储（Store）、数据模型、更新检查
├── ui/              # Compose 界面：概览 / 课表 / 成绩 / 设置 / 登录
│   ├── OverviewLogic.kt    # 概览页纯逻辑（可单测）
│   ├── WeekScreen.kt       # 周课表 + 时间列
│   ├── CourseTimeline.kt   # 今日课程导航轴
│   └── LitKbApp.kt         # 应用外壳、导航（底栏/侧栏）、周次轴
├── widget/          # 桌面小组件（Java，RemoteViews）
├── login/           # 登录页
└── scan/            # 二维码扫描
```

## 桌面小组件

长按桌面 → 添加小组件 → 「洛lit课表 2×3」或「洛lit课表 4×3」。

- 数据来源：应用私有目录的 `snapshot.json`（与 App 共享），App 内刷新数据时小组件同步刷新
- 自适应：按小组件实际宽高选择布局，调整大小后自动重建
- 点击卡片打开应用

## 版本

版本号格式 `主版本-日期`，如 `1.0-20261106`。设置页可手动检查更新。

## 相关

- 教务接口：`lljw.lit.edu.cn`（官方 Web 端接口，只读）
- Gitee 仓库：<https://gitee.com/ashsuperhell/lit_-periscope>
- 更新检测：`https://gitee.com/api/v5/repos/ashsuperhell/lit_-periscope/releases`
