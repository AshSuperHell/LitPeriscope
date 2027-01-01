package com.openlit.litkoi.core.model

//界面是空的，不刷就只能显示「加载中」，用户会以为坏了。
fun shouldAutoRefreshOnStart(
    loggedIn: Boolean,
    hasSnapshot: Boolean,
    autoRefreshOn: Boolean,
    ageSeconds: Long?,
    staleSeconds: Long = 300L,
): Boolean {
    if (!loggedIn) return false
    //没有缓存 = 首次加载，必须刷，否则界面一直空着
    if (!hasSnapshot) return true
    if (!autoRefreshOn) return false
    return (ageSeconds ?: Long.MAX_VALUE) > staleSeconds
}
