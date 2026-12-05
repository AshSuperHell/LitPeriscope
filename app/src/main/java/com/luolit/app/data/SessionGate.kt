package com.luolit.app.data

import com.luolit.app.core.data.security.SecretStore
import java.util.concurrent.atomic.AtomicInteger

/**
 * 账号代际：**用户主动**登录成功、退出、完全退出各 +1。
 *
 * 自动重登（教务验证码 / 统一身份滑块）不 bump：它发生在一轮刷新内部，bump 会把
 * 触发它的那次刷新自己废掉。自动重登只负责换 cookie，代际仍沿用当前值。
 *
 * 一次刷新要跑几十秒，期间用户完全可能点「退出登录」。如果不做代际判断，那个还在飞的
 * 协程会把刚清掉的余额、刚作废的快照重新写回磁盘，用户下次启动又看见「上一个人的余额」。
 * （`runCatching` 会连 `CancellationException` 一起吞掉，光靠 cancel 协程挡不住这条路径。）
 *
 * 以前它是 `TaskViewModel` 的一个私有 `Int`，五个 Manager 各拿一个 lambda 去读。
 * 现在状态层拆开了，代际必须是**所有协作者共用的一个数**，于是提到容器里。
 *
 * 用法固定为「进协程前取一次，每次写状态/落盘前比一次」：
 * ```
 * val gen = gate.current()
 * …
 * if (!gate.isCurrent(gen)) return@launch
 * ```
 */
class SessionGate {

    private val generation = AtomicInteger(0)

    fun current(): Int = generation.get()

    fun isCurrent(gen: Int): Boolean = generation.get() == gen

    /** 用户主动登录成功、退出、完全退出时调用。自动重登沿用当前代际。 */
    fun bump(): Int = generation.incrementAndGet()
}

/**
 * 本机有没有「统一身份」——决定校园卡 / 澡堂 / 查寝该说「去登录」还是「这次没刷到」。
 *
 * 不能只看某一处 cookie：统一身份登录成功（CAS 的 TGC 或存下的凭证）与
 * 「已经换到某个服务的会话」是两件事，前者完全可以让各控制器静默续签。
 * `cardEverBound` 也算：绑过、后来会话过期，身份仍然存在。
 */
fun Store.hasCampusIdentity(): Boolean =
    session.cardBound ||
        session.cardEverBound ||
        session.secrets.has(SecretStore.Scope.Sso) ||
        CasSso.hasTgc(CasSso.readIdsCookie())
