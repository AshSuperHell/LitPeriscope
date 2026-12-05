# AGENTS.md

给在本仓库工作的编码 Agent 的入口。这里只写**不读就会做错**的部分。

- 产品功能与发版规则 → [`README.md`](README.md)
- 分层、数据流、导航、扩展点 → [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md)
- 命名与文件组织（含每条规则的来历） → [`docs/NAMING.md`](docs/NAMING.md)
- **已查实的缺陷清单** → [`docs/DEFECTS.md`](docs/DEFECTS.md)

盘点剩余工作量先看 `DEFECTS.md`，**不要信 `ROADMAP.md` 上的「完成」**。

---

## 项目

洛阳理工学院教务客户端。Kotlin 能力层（`core/`）+ Jetpack Compose 原生界面（Mochi）+ Glance 桌面小组件。
**只读访问教务接口，不修改任何教务数据。**

当前 `versionName` 见 `gradle.properties` 的 `luolit.versionName`（唯一来源，别在别处写死）。

## 构建与测试

工具链不在仓库里，路径是本机绝对路径。**提交前必须编译 + 跑单测**：

```bash
export GRADLE_USER_HOME=/w/packages/gradle          # wrapper 缓存与依赖缓存都在这里，不设会重新下载
export JAVA_HOME="/d/Software/jdks/jdk-21.0.13.1+2" # JDK 21

/w/packages/gradle/gradle-9.9.3/bin/gradle.bat \
  :app:testDebugUnitTest :core:data:testDebugUnitTest :app:lintDebug --console=plain
```

有网络时也可以用 `./gradlew`（wrapper 同样是 9.9.3）。`local.properties` 里的 `sdk.dir` 是
`D:/Software/android-sdk`，不入库。

单测就是**约束的可执行版本** —— 改代码后这些测试红了，说明你违反了下面某条规则，不是测试写错了：

| 测试 | 守什么 |
|---|---|
| `NamingConventionTest` | 无 `.java`、文件名 PascalCase、无 `I` 前缀、无 `Manager/Helper/Util` 后缀、`model` 下 `*UiState` |
| `MochiUiConventionTest` | 不许 `import androidx.compose.material*` |
| `FeatureBoundaryTest` | `feature/` 不许 `import com.luolit.app.data` |
| `EventConsumerTest` | `AppEvents` 有人 `emit(` 就必须有 `collect` |
| `PushedPageEntryTest` | 每个推入页都要有可达入口 |
| `CourseColorConsistencyTest` | 同一门课在课表页与小组件颜色一致 |
| `SettingsMapperTest` | 设置项副标题 ≤ 14 汉字（超出会折行、撑高整组行高） |

### 发版

```bash
# 1. 改 gradle.properties 的 versionName / versionCode（code = 主*10000 + 次*100 + 修订）
# 2. git tag v2.1.4   ← 必须与 versionName 同源，checkVersionTag 会挡
# 3. :app:assembleRelease
# 4. adb install -r 装到真机，启动一次，看课表页有没有内容
```

**`assembleRelease` 成功 ≠ release 包能用。** debug 不开 R8，「反射按类名创建、Java 侧没有静态调用点」
的类只在真机装 release 时暴露。已经踩过三次，`app/proguard-rules.pro` 里那三条 keep 规则就是它们的墓碑：
Room 的 `WorkDatabase_Impl`、WorkManager 的 `InputMerger`、Glance 整套。
**加任何用反射创建对象的框架，都要先想 keep 规则。** 排查手法：关键路径加一行日志，debug 与 release 各装一次对比。

## 硬约束

- **界面一律用 Mochi**，缺控件就基于基础件拼，不要引 Material3。唯一例外是 Glance 小组件（跑在
  `RemoteViews` 上），但必须共用同一份色板（`LitPalette` / `CoursePalette`）。
- **两边都要用的东西抽到 `core:model` / `core:designsystem`**，不要各留一份。
- 中文文案硬编码在代码里，**不抽 `strings.xml`**（只有一种语言）。
- `combine` 最多 5 条流，超出打包成 data class。
- 导航：根页 `MochiTabScaffold`（四个标签），其余由 `MochiNavHost` 推入。**不要手写 `Box` 叠加 + `BackHandler`**。

## 这个仓库最常见的坏法是「静默失效」

不崩溃、不报错，界面上只是**没反应**。所以判断「做完了」的标准是**最外层用户能不能点到**，
不是 Controller 写没写完。改代码前后各问一遍：

1. **谁调用它？** 写完一个方法先 `grep` 它的调用方。历史上多次出现「模型 + 存储 + 渲染全通，就差一个入口」。
2. **声明了 Activity 就等于欠一个 `startActivity`。** 新页面上线前 `grep -rn "SomeActivity::class" app/src`。
3. **加状态字段要问三件事：谁写、谁读、谁清。** 只问「谁读」会漏掉「清零方不存在」这类死锁
   （校园卡充过一次后再也充不了，就是这个）。
4. **动偏好读写前先对一遍旧格式。** 把 `putString("on"/"off")` 改成 `putLong(1L/0L)`、读端还在 `num()`，
   不崩溃，只是功能静默不生效。
5. **没有消费方的偏好不许做成开关。** 拨了不生效比没有开关更糟。
6. **图标常量不许两个名字指同一个 Ionicons 名**（`LitIconsTest` 按指向去重）。**新增一行设置项，
   `leadingIcon()` 必须补 key** —— 按分组前缀兜底会让整组同一个图标。

## 提交

```
type(scope) : subject
```

`type` 限 `feat` / `fix` / `docs` / `style` / `refactor` / `perf` / `test` / `build` / `revert` / `chore`；
`scope` 可选（`widget`、`settings`、`build`…）；`subject` ≤ 50 字，说清**改了什么、为什么**。

一个可验证的完整改动一次提交。**每次 commit 之后要向用户说明改了哪些文件、为什么这么改、测试结果。**
