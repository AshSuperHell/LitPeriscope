package com.luolit.app.notify

/**
 * 自动检查更新的冷却策略。
 *
 * - 上次**成功**检查后冷却 [SUCCESS_COOLDOWN_MS]（2 小时），避免切回前台就反复发请求；
 * - 上次**失败**（断网/超时/限流）只退避 [FAIL_BACKOFF_MS]（30 分钟），不再把整天锁死；
 * - 发现新版本后由调用方配合 `updateNotifiedVersion` 保证同一版本只自动弹一次。
 */
internal object UpdateCheckPolicy {

    const val SUCCESS_COOLDOWN_MS: Long = 2 * 60 * 60 * 1000L
    const val FAIL_BACKOFF_MS: Long = 30 * 60 * 1000L

    fun isDue(
        lastSuccessAt: Long,
        lastFailAt: Long,
        nowMs: Long,
    ): Boolean {
        if (lastSuccessAt > 0L && nowMs >= lastSuccessAt && nowMs - lastSuccessAt < SUCCESS_COOLDOWN_MS) {
            return false
        }
        if (lastFailAt > 0L && nowMs >= lastFailAt && nowMs - lastFailAt < FAIL_BACKOFF_MS) {
            return false
        }
        return true
    }
}
