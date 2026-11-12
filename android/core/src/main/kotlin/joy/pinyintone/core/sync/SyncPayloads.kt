package joy.pinyintone.core.sync

import joy.pinyintone.core.practice.AspirationRecord
import joy.pinyintone.core.practice.FreeTextRecord
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * 旧业务表上行同步（`POST /api/sync/…`）的请求体。键名与 iOS 的 `SyncDTOs.swift`、后端的
 * `schemas.py` 完全相同（`PracticeRecordTest` 解析 Swift 文件核对；后端另有测试拿这里产出的样例过一遍校验）。
 * 声调记录的那一份在 `TrainingRecord.toDtoJson()`。
 */
object SyncPayloads {

    /** 时间统一 ISO8601、秒精度（与 iOS 相同） */
    fun timestamp(millis: Long): String = Instant.ofEpochMilli(millis).truncatedTo(ChronoUnit.SECONDS).toString()

    fun aspiration(r: AspirationRecord): Map<String, Any?> = mapOf(
        "id" to r.id, "deviceID" to r.deviceID, "classCode" to r.classCode, "role" to r.role,
        "targetWord" to r.targetWord, "triggerRate" to r.triggerRate, "passed" to r.passed,
        "timestamp" to timestamp(r.timestampMillis), "phase" to r.phase,
        "schemaVersion" to r.schemaVersion, "appVersion" to r.appVersion, "platform" to r.platform,
    )

    fun freeText(r: FreeTextRecord): Map<String, Any?> = mapOf(
        "id" to r.id, "deviceID" to r.deviceID, "classCode" to r.classCode, "role" to r.role,
        "originalText" to r.originalText, "tokenizedWord" to r.tokenizedWord, "pinyin" to r.pinyin,
        "toneSequence" to r.toneSequence, "f0Track" to r.f0Track.toList(), "duration" to r.duration,
        "timestamp" to timestamp(r.timestampMillis), "phase" to r.phase,
        "schemaVersion" to r.schemaVersion, "appVersion" to r.appVersion, "platform" to r.platform,
    )
}
