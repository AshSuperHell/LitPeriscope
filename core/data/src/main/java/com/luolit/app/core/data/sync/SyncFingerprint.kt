package com.luolit.app.core.data.sync

import java.security.MessageDigest

/**
 * 云端同步文件的指纹，用来判断「上次同步之后云端有没有被别的设备改过」。
 *
 * 只看 `davLastSyncAt` 是不够的：那是本机时间，另一台设备上传时不会更新它。
 * 比对内容哈希才能发现「云端已经不是我上次看到的那一份」。
 *
 * 抽成纯对象是为了能在 JVM 单测里验证：同一份内容哈希稳定、空白差异不影响判定。
 */
object SyncFingerprint {

    /** 内容哈希（SHA-256，十六进制小写）。空串返回空串。 */
    fun of(body: String): String {
        if (body.isBlank()) return ""
        val digest = MessageDigest.getInstance("SHA-256")
        val bytes = digest.digest(body.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    /**
     * 自动上传前是否应该暂停。
     *
     * @param lastRemoteHash 上次成功同步时记下的云端哈希；空 = 从没同步过
     * @param currentRemoteHash 刚才读到的云端哈希；空 = 云端没有文件
     * @return true 表示云端在别处被改过，需要用户先决定方向
     */
    fun conflicts(lastRemoteHash: String, currentRemoteHash: String): Boolean {
        // 从没同步过，或云端本来就没有文件：没有可冲突的基线
        if (lastRemoteHash.isEmpty()) return false
        // 云端被删了：也算一次外部变化，但覆盖它是用户明确要上传的结果，不拦
        if (currentRemoteHash.isEmpty()) return false
        return lastRemoteHash != currentRemoteHash
    }

    /**
     * 第一次在这台设备上同步时的额外判断。
     *
     * 没有基线哈希就永远比不出「云端变了」，可最典型的丢数据场景恰恰是第一次：
     * 新设备装好、登录教务刷出数据，一启动自动上传就把另一台设备云端更新的数据冲掉。
     * 这时候 `dataAt`（最后一次从教务拉到数据的时刻）是唯一客观的参照 —— 云端那份
     * 比本机新就先问一句。本机更新则照常上传，不多弹一次。
     */
    fun firstSyncNeedsConfirm(lastRemoteHash: String, remoteDataAt: Long, localDataAt: Long): Boolean =
        lastRemoteHash.isEmpty() && localDataAt > 0L && remoteDataAt > localDataAt
}
