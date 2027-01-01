package com.openlit.litkoi.data

import com.openlit.litkoi.core.data.security.SecretStore
import java.util.concurrent.atomic.AtomicInteger

class SessionGate {

    private val generation = AtomicInteger(0)

    fun current(): Int = generation.get()

    fun isCurrent(gen: Int): Boolean = generation.get() == gen

    fun bump(): Int = generation.incrementAndGet()
}

//不能只看某一处 cookie：统一身份登录成功（CAS 的 TGC 或存下的凭证）与 「已经换到某个服务的会话」是两件事，前者完全可以让各控制器静默续签。
fun Store.hasCampusIdentity(): Boolean =
    session.cardBound ||
        session.cardEverBound ||
        session.secrets.has(SecretStore.Scope.Sso) ||
        CasSso.hasTgc(CasSso.readIdsCookie())
