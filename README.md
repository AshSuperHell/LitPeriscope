# 洛lit · Luo-lit

洛阳理工学院教务客户端。Kotlin + Jetpack Compose 原生 Android 应用，只读访问教务接口，不修改任何教务数据。登录态仅保存在本机。

> 当前版本：**v1.0-20261106**

## 功能

### 课表
- **周课表**：7 天网格，按周切换；课程卡片显示课程名、教室（校区/教室号）、节次，卡片高度按文字行数自适应
- **今日时间轴**（概览）：每节课一个节点 + 唯一的「现在」节点；此刻没课显示「现在 FREE」，空档不占行
- **学期进度**：一排小竖条代表每周，右下角大号百分比数字作背景；长按拖动选周、松手跳转，单击不跳转
- **长按「课表」呼出周次轴**：竖屏底栏变横向周次带，横屏侧栏变纵向周次带；离开课表页自动收起

### 考试
- 新增「考试」导航页，展示考试时间、考场、座位号、周次、状态
- 数据来源：教务日历接口 `/new/desktop/getCalendar` 中 `lx=ks` 的事件（教务没有单独的考试接口）
- 自动枚举历史学期，按学期分组展示
- **长按「考试」呼出学期轴**：切换查看不同学期考试安排，与课表周次轴同一套交互

### 成绩
- GPA / 加权均分 / 总学分 / 课程数四项汇总（本地按学分加权计算）
- 按学期分组展示每门课成绩与绩点，支持搜索过滤

### 桌面小组件
- 2×3 / 4×3 两种规格，白色卡片，跟随系统深浅色
- 点整卡循环切换本周 7 天（周一→周日循环），不跳转 App
- 日期用衬线艺术字 `11/7 周六`，今天显示「今日」胶囊
- 课程用小卡片底托展示；无课时淡色大字 `FREE` 铺满整个组件
- 固定行只改文本，避免桌面缓存导致「日期变、课程不动」

### 其他
- **检查更新**：Gitee Releases API，按发行时间选最新 release，版本号比较兼容 `v` 前缀
- **账号同步**：二维码在另一台设备扫码登录，不顶掉当前设备
- **主题与字号**：跟随系统 / 浅色 / 深色，字号可调
- **刷新反馈**：按钮内联转圈 / 对号 / 叉号，无弹窗打断

## 构建

| 依赖 | 版本 |
|---|---|
| JDK | 17 |
| compileSdk / targetSdk | 36 |
| minSdk | 26 |
| Kotlin | 2.1 |
| Compose BOM | 2025.04.01 |

```powershell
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

93 个单元测试：课表/时间轴/学期进度逻辑（70）、考试解析（5）、更新检测（12）、学期代码规范化（6）。

## 项目结构

```
app/src/main/java/com/luolit/app/
├── data/       # 教务接口（LitApi）、存储（Store）、数据模型、更新检查
├── ui/         # Compose 界面：概览 / 课表 / 考试 / 成绩 / 设置 / 周次轴 / 学期轴
│   ├── OverviewLogic.kt   # 概览纯逻辑（可单测）
│   ├── ExamScreen.kt      # 考试安排页
│   └── LitKbApp.kt        # 应用外壳、导航、长按轴
├── widget/     # 桌面小组件（Java / RemoteViews）
├── login/      # 登录页
└── scan/       # 二维码扫描
```

## 相关

- 教务接口：`lljw.lit.edu.cn`（官方 Web 端接口，只读）
- Gitee 仓库：<https://gitee.com/ashsuperhell/lit_-periscope>
- 更新检测：`https://gitee.com/api/v5/repos/ashsuperhell/lit_-periscope/releases`

## v1.0 发布说明

首个正式版。

- 课表 / 成绩 / 学期进度完整可用，周次轴与学期进度条支持长按交互
- 新增**考试**功能：从教务日历接口提取考试任务，支持按学期切换查看
- 新增**桌面小组件**：白色卡片、点击循环本周、FREE 大字艺术化
- 新增**检查更新**：Gitee Releases 检测，跳转下载
- 修复周末周次提前跳变、状态栏/导航栏遮挡、小组件渲染错乱等问题
- 93 个单元测试全部通过

> 已知：考试数据依赖教务是否发布 `lx=ks` 事件；未发布时页面显示「暂无考试安排」。
