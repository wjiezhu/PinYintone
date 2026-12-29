package joy.pinyintone.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import joy.pinyintone.core.json.Json
import joy.pinyintone.core.json.toJson
import joy.pinyintone.core.practice.AspirationRecord
import joy.pinyintone.core.practice.AspirationRecordSink
import joy.pinyintone.core.practice.AspirationSession
import joy.pinyintone.core.practice.FeedbackStyle
import joy.pinyintone.core.practice.FreeTextRecord
import joy.pinyintone.core.practice.FreeTextRecordSink
import joy.pinyintone.core.practice.PracticeStore
import joy.pinyintone.core.practice.RecordSink
import joy.pinyintone.core.practice.TrainingRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * 声调记录（普通练习与自测）。列与 iOS 上报的 `TrainingSessionDTO` 一一对应，外加两列本机状态：
 * - `synced`：是否已送达后端。失败保持 false，下次启动 / 回到前台重试。
 * - `accountKey`：这条记录是哪个账号产生的。**上传只传当前登录账号自己的记录**——
 *   登录之前产生的（NULL）永远不传，也不会算到后来登录的人名下。
 */
@Entity(tableName = "training_records")
data class TrainingRecordEntity(
    @PrimaryKey val id: String,
    val deviceID: String,
    val classCode: String?,
    val role: String,
    val groupAssignment: String,
    val lexemeID: String,
    val dtwScore: Double,
    val grade: String,
    val attemptNumber: Int,
    val timestampMillis: Long,
    val referenceType: String?,
    val voicedFrameCount: Int,
    val qualityFlag: Boolean,
    val referenceSwitchedDuringAttempt: Boolean,
    val phase: String?,
    val wordSetID: String?,
    val presentationOrder: String?,
    val assessmentSetVersion: String?,
    val feedbackMode: String?,
    val resultStatus: String?,
    val failureReason: String?,
    val schemaVersion: Int,
    val appVersion: String,
    val synced: Boolean,
    /** v8 起：走势跨度（半音）；技术失败或无法计算为 null。见 [TrainingRecord.pitchSpanSemitones] */
    val pitchSpanSemitones: Double? = null,
    /** v8 起："android"。数据库版本 1 的旧行由迁移补成 "android"（本端只会产生本端的记录） */
    val platform: String = "android",
    /** 产生这条记录的账号（本机键）；登录功能上线之前的记录为 null，不上传 */
    val accountKey: String? = null,
) {
    fun toRecord() = TrainingRecord(
        id, deviceID, classCode, role, groupAssignment, lexemeID, dtwScore, grade, attemptNumber,
        timestampMillis, referenceType, voicedFrameCount, qualityFlag, referenceSwitchedDuringAttempt,
        phase, wordSetID, presentationOrder, assessmentSetVersion, feedbackMode, resultStatus,
        failureReason, schemaVersion, appVersion,
        pitchSpanSemitones = pitchSpanSemitones, platform = platform, synced = synced,
    )

    companion object {
        fun of(r: TrainingRecord, accountKey: String?) = TrainingRecordEntity(
            r.id, r.deviceID, r.classCode, r.role, r.groupAssignment, r.lexemeID, r.dtwScore, r.grade,
            r.attemptNumber, r.timestampMillis, r.referenceType, r.voicedFrameCount, r.qualityFlag,
            r.referenceSwitchedDuringAttempt, r.phase, r.wordSetID, r.presentationOrder,
            r.assessmentSetVersion, r.feedbackMode, r.resultStatus, r.failureReason, r.schemaVersion,
            r.appVersion, r.synced, r.pitchSpanSemitones, r.platform, accountKey,
        )
    }
}

@Dao
interface TrainingRecordDao {
    @Insert
    suspend fun insert(record: TrainingRecordEntity)

    /** 当前账号待上传的记录（失败保持 false，下次启动 / 回到前台重试） */
    @Query("SELECT * FROM training_records WHERE synced = 0 AND accountKey = :accountKey ORDER BY timestampMillis")
    suspend fun unsynced(accountKey: String): List<TrainingRecordEntity>

    /** 学习记录页：当前账号在本机的全部声调记录，新的在前 */
    @Query("SELECT * FROM training_records WHERE accountKey = :accountKey ORDER BY timestampMillis DESC")
    suspend fun history(accountKey: String): List<TrainingRecordEntity>

    /** 首页「继续练习」：当前账号最近一次**实际练过**的词（技术失败不算练过） */
    @Query("SELECT * FROM training_records WHERE accountKey = :accountKey AND phase = 'training' " +
        "AND resultStatus != 'technical_retry' ORDER BY timestampMillis DESC LIMIT 1")
    suspend fun lastPracticed(accountKey: String): TrainingRecordEntity?

    @Query("DELETE FROM training_records WHERE accountKey = :accountKey")
    suspend fun deleteForAccount(accountKey: String)

    @Query("UPDATE training_records SET synced = 1 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<String>)

    /** 诊断页：最近一次录音的技术信息（不取词条、分数等内容） */
    @Query("SELECT voicedFrameCount, resultStatus, failureReason, timestampMillis FROM training_records " +
        "ORDER BY timestampMillis DESC LIMIT 1")
    suspend fun latestAttempt(): LatestAttempt?
}

data class LatestAttempt(
    val voicedFrameCount: Int,
    val resultStatus: String?,
    val failureReason: String?,
    val timestampMillis: Long,
)

/** 送气记录。列与 iOS 上报的 `AspirationAttemptDTO` 一一对应，外加 `synced` 与 `accountKey` */
@Entity(tableName = "aspiration_records")
data class AspirationRecordEntity(
    @PrimaryKey val id: String,
    val deviceID: String,
    val classCode: String?,
    val role: String,
    val targetWord: String,
    val triggerRate: Double,
    val passed: Boolean,
    val timestampMillis: Long,
    val phase: String?,
    val schemaVersion: Int,
    val appVersion: String,
    val platform: String,
    val synced: Boolean,
    val accountKey: String?,
) {
    fun toRecord() = AspirationRecord(id, deviceID, classCode, role, targetWord, triggerRate, passed,
                                      timestampMillis, phase, schemaVersion, appVersion, platform, synced)

    companion object {
        fun of(r: AspirationRecord, accountKey: String?) = AspirationRecordEntity(
            r.id, r.deviceID, r.classCode, r.role, r.targetWord, r.triggerRate, r.passed, r.timestampMillis,
            r.phase, r.schemaVersion, r.appVersion, r.platform, r.synced, accountKey)
    }
}

/**
 * 自由文本记录。列与 iOS 上报的 `FreeTextRecordDTO` 一一对应，外加 `synced` 与 `accountKey`。
 * 声调序列与 F0 轨迹存成 JSON 文本。
 */
@Entity(tableName = "freetext_records")
data class FreeTextRecordEntity(
    @PrimaryKey val id: String,
    val deviceID: String,
    val classCode: String?,
    val role: String,
    val originalText: String,
    val tokenizedWord: String,
    val pinyin: String,
    val toneSequenceJson: String,
    val f0TrackJson: String,
    val duration: Double,
    val timestampMillis: Long,
    val phase: String?,
    val schemaVersion: Int,
    val appVersion: String,
    val platform: String,
    val synced: Boolean,
    val accountKey: String?,
) {
    fun toRecord() = FreeTextRecord(
        id, deviceID, classCode, role, originalText, tokenizedWord, pinyin,
        (Json.parse(toneSequenceJson) as List<*>).map { (it as Json.Num).toInt() },
        (Json.parse(f0TrackJson) as List<*>).let { l -> FloatArray(l.size) { (l[it] as Json.Num).toFloat() } },
        duration, timestampMillis, phase, schemaVersion, appVersion, platform, synced)

    companion object {
        fun of(r: FreeTextRecord, accountKey: String?) = FreeTextRecordEntity(
            r.id, r.deviceID, r.classCode, r.role, r.originalText, r.tokenizedWord, r.pinyin,
            toJson(r.toneSequence), toJson(r.f0Track), r.duration, r.timestampMillis, r.phase,
            r.schemaVersion, r.appVersion, r.platform, r.synced, accountKey)
    }
}

@Dao
interface AspirationRecordDao {
    @Insert
    suspend fun insert(record: AspirationRecordEntity)

    @Query("SELECT * FROM aspiration_records WHERE synced = 0 AND accountKey = :accountKey ORDER BY timestampMillis")
    suspend fun unsynced(accountKey: String): List<AspirationRecordEntity>

    @Query("UPDATE aspiration_records SET synced = 1 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<String>)

    @Query("DELETE FROM aspiration_records WHERE accountKey = :accountKey")
    suspend fun deleteForAccount(accountKey: String)
}

@Dao
interface FreeTextRecordDao {
    @Insert
    suspend fun insert(record: FreeTextRecordEntity)

    @Query("SELECT * FROM freetext_records WHERE synced = 0 AND accountKey = :accountKey ORDER BY timestampMillis")
    suspend fun unsynced(accountKey: String): List<FreeTextRecordEntity>

    @Query("SELECT * FROM freetext_records WHERE accountKey = :accountKey ORDER BY timestampMillis DESC")
    suspend fun history(accountKey: String): List<FreeTextRecordEntity>

    @Query("UPDATE freetext_records SET synced = 1 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<String>)

    @Query("DELETE FROM freetext_records WHERE accountKey = :accountKey")
    suspend fun deleteForAccount(accountKey: String)
}

@Database(
    entities = [TrainingRecordEntity::class, AspirationRecordEntity::class, FreeTextRecordEntity::class],
    version = 3, exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun records(): TrainingRecordDao
    abstract fun aspirations(): AspirationRecordDao
    abstract fun freeTexts(): FreeTextRecordDao

    companion object {
        /**
         * 1 → 2（记录 schemaVersion 8）：加走势跨度与 platform 两列。旧行保持原样：
         * 跨度为 NULL（当时没算），platform 补 "android"。不用破坏性重建——那会丢掉未上传的记录。
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE training_records ADD COLUMN pitchSpanSemitones REAL")
                db.execSQL("ALTER TABLE training_records ADD COLUMN platform TEXT NOT NULL DEFAULT 'android'")
            }
        }

        /**
         * 2 → 3（登录与上传）：声调记录加 `accountKey`；新建送气、自由文本两张表。
         * 旧行的 `accountKey` 保持 NULL：那是登录功能上线之前在本机产生的，不知道是谁的，**不上传**。
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE training_records ADD COLUMN accountKey TEXT")
                db.execSQL("""CREATE TABLE IF NOT EXISTS aspiration_records (
                    id TEXT NOT NULL PRIMARY KEY, deviceID TEXT NOT NULL, classCode TEXT, role TEXT NOT NULL,
                    targetWord TEXT NOT NULL, triggerRate REAL NOT NULL, passed INTEGER NOT NULL,
                    timestampMillis INTEGER NOT NULL, phase TEXT, schemaVersion INTEGER NOT NULL,
                    appVersion TEXT NOT NULL, platform TEXT NOT NULL, synced INTEGER NOT NULL, accountKey TEXT)""")
                db.execSQL("""CREATE TABLE IF NOT EXISTS freetext_records (
                    id TEXT NOT NULL PRIMARY KEY, deviceID TEXT NOT NULL, classCode TEXT, role TEXT NOT NULL,
                    originalText TEXT NOT NULL, tokenizedWord TEXT NOT NULL, pinyin TEXT NOT NULL,
                    toneSequenceJson TEXT NOT NULL, f0TrackJson TEXT NOT NULL, duration REAL NOT NULL,
                    timestampMillis INTEGER NOT NULL, phase TEXT, schemaVersion INTEGER NOT NULL,
                    appVersion TEXT NOT NULL, platform TEXT NOT NULL, synced INTEGER NOT NULL, accountKey TEXT)""")
            }
        }

        fun open(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "pinyintone.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build()
    }
}

/**
 * 记录落库：在应用级作用域里异步写，页面关掉也写得完。每条记录记下产生它的账号；
 * 写完通知同步（[onSaved]）——练完立刻异步上报，不等下次打开 App。
 */
class RoomRecordSink(
    private val db: AppDatabase,
    private val scope: CoroutineScope,
    private val accountKey: () -> String?,
    private val onSaved: () -> Unit,
) : RecordSink, AspirationRecordSink, FreeTextRecordSink {

    override fun save(record: TrainingRecord) {
        val owner = accountKey()
        scope.launch { db.records().insert(TrainingRecordEntity.of(record, owner)); onSaved() }
    }

    override fun save(record: AspirationRecord) {
        val owner = accountKey()
        scope.launch { db.aspirations().insert(AspirationRecordEntity.of(record, owner)); onSaved() }
    }

    override fun save(record: FreeTextRecord) {
        val owner = accountKey()
        scope.launch { db.freeTexts().insert(FreeTextRecordEntity.of(record, owner)); onSaved() }
    }
}

/** 练习位置、按词尝试次数、显示模式偏好、是否问过麦克风权限 */
class PrefsPracticeStore(private val prefs: SharedPreferences) : PracticeStore, AspirationSession.Cursor {

    /** 送气词表的游标（键名沿用 iOS 的 `pt_corpus_cursor_aspiration`） */
    override var aspirationCursor: Int
        get() = prefs.getInt(ASPIRATION_CURSOR, 0)
        set(value) { prefs.edit().putInt(ASPIRATION_CURSOR, value).apply() }

    override fun attempts(lexemeID: String): Int = prefs.getInt(ATTEMPTS + lexemeID, 0)

    override fun incrementAttempts(lexemeID: String): Int {
        val next = attempts(lexemeID) + 1
        prefs.edit().putInt(ATTEMPTS + lexemeID, next).apply()
        return next
    }

    override var practiceCursor: Int
        get() = prefs.getInt(CURSOR, 0)
        set(value) { prefs.edit().putInt(CURSOR, value).apply() }

    /** 显示模式：学习者自选，默认动态曲线。**不是实验条件** */
    var feedbackStyle: FeedbackStyle
        get() = FeedbackStyle.of(prefs.getString(STYLE, null))
        set(value) { prefs.edit().putString(STYLE, value.rawValue).apply() }

    /** 是否已经弹过系统的麦克风授权框（用来区分「还没问过」与「被永久拒绝」） */
    var micPermissionRequested: Boolean
        get() = prefs.getBoolean(MIC_ASKED, false)
        set(value) { prefs.edit().putBoolean(MIC_ASKED, value).apply() }

    /** 最近一次成功启动录音时的输入采样率与音源（诊断页用；没录过为 0 / null） */
    var lastInputSampleRate: Int
        get() = prefs.getInt(LAST_RATE, 0)
        set(value) { prefs.edit().putInt(LAST_RATE, value).apply() }
    var lastAudioSource: String?
        get() = prefs.getString(LAST_SOURCE, null)
        set(value) { prefs.edit().putString(LAST_SOURCE, value).apply() }

    /** 学习者关掉过提示的那个新版本号（只对可选更新生效） */
    var dismissedUpdateVersionCode: Int
        get() = prefs.getInt(DISMISSED_UPDATE, 0)
        set(value) { prefs.edit().putInt(DISMISSED_UPDATE, value).apply() }

    private companion object {
        const val LAST_RATE = "diag_last_input_sample_rate"
        const val LAST_SOURCE = "diag_last_audio_source"
        const val DISMISSED_UPDATE = "update_dismissed_version_code"
        // 键名沿用 iOS 的 UserDefaults 键，方便对照
        const val ATTEMPTS = "pt_tone_attempts."
        const val CURSOR = "pt_tone_practice_cursor"
        const val STYLE = "pt_feedback_style"
        const val MIC_ASKED = "mic_permission_requested"
        const val ASPIRATION_CURSOR = "pt_corpus_cursor_aspiration"
    }
}
