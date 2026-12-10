package com.luolit.app.core.data

import com.luolit.app.core.model.Snapshot
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

/** 快照持久化端口。实现只负责文件读写，不依赖 Android Context。 */
interface SnapshotStorage {
    /** 读取快照；文件不存在、内容损坏或无法解析时返回 null。 */
    fun read(): Snapshot?

    /** 写入快照，成功返回 true。 */
    fun write(snapshot: Snapshot): Boolean

    /** 删除快照，成功或本来就不存在时返回 true。 */
    fun clear(): Boolean
}

/**
 * 基于应用私有文件的快照存储。
 *
 * 读回时统一重算派生统计，避免旧缓存里的 `stat` 与新口径不一致。
 * 文件损坏按“没有缓存”处理，不能影响开屏。
 */
class FileSnapshotStorage(
    private val file: File,
    private val json: Json = DEFAULT_JSON,
) : SnapshotStorage {

    override fun read(): Snapshot? {
        if (!file.exists()) return null
        val snapshot = runCatching {
            json.decodeFromString(Snapshot.serializer(), file.readText())
        }.getOrNull() ?: return null
        return runCatching { SnapshotRecalculator.snapshotOf(snapshot) }.getOrDefault(snapshot)
    }

    override fun write(snapshot: Snapshot): Boolean = runCatching {
        val target = file.absoluteFile
        val directory = checkNotNull(target.parentFile)
        directory.mkdirs()
        val pending = File.createTempFile("snapshot-", ".tmp", directory)
        try {
            pending.writeText(json.encodeToString(Snapshot.serializer(), snapshot))
            Files.move(pending.toPath(), target.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            pending.delete()
        }
    }.isSuccess

    override fun clear(): Boolean = runCatching {
        if (file.exists()) file.delete() else true
    }.getOrDefault(false)

    companion object {
        val DEFAULT_JSON: Json = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }
    }
}
