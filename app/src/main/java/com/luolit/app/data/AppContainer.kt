package com.luolit.app.data

import com.luolit.app.data.checkin.CheckinController
import com.luolit.app.data.exams.ExamController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * 应用级依赖容器（手写，不引 Hilt）。
 *
 * 为什么不用 DI 框架：这里一共十来个对象、依赖关系是一棵浅树，注解处理器带来的构建时间
 * 与「注入点在哪」的阅读成本，比手写一行 `by lazy` 高得多。
 *
 * **职责边界**：
 *  - 容器只做「创建并持有」，不持有界面状态；每个 Controller 自己管自己的 `StateFlow`。
 *  - 容器在 `Application` 里创建一次，进程内唯一；Activity 重建不影响它。
 *  - 作用域是进程级的：这些 Controller 的协程本来就该活到进程结束（比如退出登录后
 *    还在飞的刷新要能被代际判断挡掉），跟某个 Activity 或 ViewModel 的生死无关。
 *
 * 迁移进行中：`TaskViewModel` 还在，仍从 [store] 直接取数；新的 Controller 逐个接管后，
 * 它会被删掉（见 `docs/ROADMAP.md` M2）。
 */
class AppContainer(val store: Store) {

    /** 一次性事件（提示、拉起登录、打开网页）。 */
    val events = AppEvents()

    /** 账号代际，所有 Controller 共用同一个数。 */
    val gate = SessionGate()

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val checkin: CheckinController by lazy {
        CheckinController(store, events, gate, appScope)
    }

    val exams: ExamController by lazy { ExamController(store, events) }
}
