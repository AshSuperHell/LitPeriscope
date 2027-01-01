package com.openlit.litkoi.core.data

import com.openlit.litkoi.core.model.Snapshot
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

interface SnapshotStorage {
    fun read(): Snapshot?

    fun write(snapshot: Snapshot): Boolean

    fun clear(): Boolean
}

//读回时统一重算派生统计，避免旧缓存里的 stat 与新口径不一致。
//文件损坏按“没有缓存”处理，不能影响开屏。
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
