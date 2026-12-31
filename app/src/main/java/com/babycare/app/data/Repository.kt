package com.babycare.app.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.util.UUID

class DbHelper(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $TABLE_RECORDS (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                type TEXT NOT NULL,
                start_time INTEGER NOT NULL,
                end_time INTEGER,
                amount_ml INTEGER,
                duration_min INTEGER,
                subtype TEXT,
                food_type TEXT,
                food_name TEXT,
                weight_kg REAL,
                height_cm REAL,
                note TEXT,
                caregiver TEXT,
                uid TEXT NOT NULL,
                updated_at INTEGER NOT NULL DEFAULT 0,
                deleted INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_records_start ON $TABLE_RECORDS (start_time)")
        db.execSQL("CREATE UNIQUE INDEX idx_records_uid ON $TABLE_RECORDS (uid)")
        createVaccineSchema(db)
    }

    private fun createVaccineSchema(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_VACCINES (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                uid TEXT NOT NULL,
                dose_key TEXT NOT NULL,
                name TEXT NOT NULL,
                dose_label TEXT NOT NULL,
                date_epoch_day INTEGER NOT NULL,
                status TEXT NOT NULL,
                place TEXT,
                batch_no TEXT,
                reaction TEXT,
                note TEXT,
                self_paid INTEGER NOT NULL DEFAULT 0,
                custom INTEGER NOT NULL DEFAULT 0,
                updated_at INTEGER NOT NULL DEFAULT 0,
                deleted INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_vaccines_date ON $TABLE_VACCINES (date_epoch_day)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS idx_vaccines_uid ON $TABLE_VACCINES (uid)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 3) {
            // v2 -> v3：新增疫苗接种记录表，原有记录与设置不受影响。
            createVaccineSchema(db)
        }
        if (oldVersion < 2) {
            // v1 -> v2：增加跨设备稳定 ID、最后修改时间与软删除标记；已有记录全部保留并分配随机 UUID。
            db.execSQL("ALTER TABLE $TABLE_RECORDS ADD COLUMN uid TEXT")
            db.execSQL("ALTER TABLE $TABLE_RECORDS ADD COLUMN updated_at INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE $TABLE_RECORDS ADD COLUMN deleted INTEGER NOT NULL DEFAULT 0")
            val now = System.currentTimeMillis()
            val ids = ArrayList<Long>()
            db.query(TABLE_RECORDS, arrayOf("id"), null, null, null, null, null).use { c ->
                while (c.moveToNext()) ids.add(c.getLong(0))
            }
            for (id in ids) {
                val values = ContentValues().apply {
                    put("uid", UUID.randomUUID().toString())
                    put("updated_at", now)
                    put("deleted", 0)
                }
                db.update(TABLE_RECORDS, values, "id = ?", arrayOf(id.toString()))
            }
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS idx_records_uid ON $TABLE_RECORDS (uid)")
        }
    }

    companion object {
        const val DB_NAME = "babycare.db"
        const val DB_VERSION = 3
        const val TABLE_RECORDS = "records"
        const val TABLE_VACCINES = "vaccine_records"
    }
}

class Repository(context: Context) : SyncLocalStore {
    private val appContext = context.applicationContext
    private val helper = DbHelper(appContext)
    private val prefs = Prefs(appContext)

    /** 界面可见的记录（已软删除的 tombstone 不显示，但行仍保留在数据库中）。 */
    fun getAll(): List<Record> {
        val list = ArrayList<Record>()
        helper.readableDatabase.query(
            DbHelper.TABLE_RECORDS,
            null,
            "deleted = 0",
            null,
            null,
            null,
            "start_time ASC, id ASC"
        ).use { c ->
            while (c.moveToNext()) list.add(c.toRecord())
        }
        return list
    }

    /** 用户新增：生成/沿用 uid，updated_at 取当前时间，并清除删除标记。 */
    fun insert(record: Record): Long {
        val now = System.currentTimeMillis()
        val normalized = record.copy(
            uid = record.uid.ifBlank { UUID.randomUUID().toString() },
            updatedAt = now,
            deleted = false
        )
        return helper.writableDatabase.insertOrThrow(DbHelper.TABLE_RECORDS, null, normalized.toValues())
    }

    /** 用户编辑：保留原有 uid（即使调用方未携带），刷新 updated_at。 */
    fun update(record: Record): Int {
        val now = System.currentTimeMillis()
        val uid = record.uid.takeIf { it.isNotBlank() }
            ?: findUidById(record.id)?.takeIf { it.isNotBlank() }
            ?: UUID.randomUUID().toString()
        val normalized = record.copy(uid = uid, updatedAt = now, deleted = false)
        return helper.writableDatabase.update(
            DbHelper.TABLE_RECORDS,
            normalized.toValues(),
            "id = ?",
            arrayOf(record.id.toString())
        )
    }

    /** 用户删除：只写软删除标记（tombstone）并刷新 updated_at，不物理删除行。 */
    fun delete(id: Long): Int {
        val values = ContentValues().apply {
            put("deleted", 1)
            put("updated_at", System.currentTimeMillis())
        }
        return helper.writableDatabase.update(
            DbHelper.TABLE_RECORDS,
            values,
            "id = ?",
            arrayOf(id.toString())
        )
    }

    /** 用户「清空记录」：逐条软删除，便于通过同步让其他设备也隐藏；数据库行仍保留。 */
    fun deleteAll() {
        val values = ContentValues().apply {
            put("deleted", 1)
            put("updated_at", System.currentTimeMillis())
        }
        helper.writableDatabase.update(
            DbHelper.TABLE_RECORDS,
            values,
            "deleted = 0",
            null
        )
    }

    /**
     * 仅清除本机全部记录（日常记录 + 疫苗接种记录），直接物理删除两张表的所有行：
     * - 不写 tombstone、不触发同步，也不影响云端数据；
     * - 用于「清除本地所有记录」后，可再通过「从云端下载并合并到本地」把云端记录恢复回来。
     */
    fun clearLocalAll(): Int {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            val deleted = db.delete(DbHelper.TABLE_RECORDS, null, null) +
                db.delete(DbHelper.TABLE_VACCINES, null, null)
            db.setTransactionSuccessful()
            return deleted
        } finally {
            db.endTransaction()
        }
    }

    /** 最近一次喂养（含辅食）的开始时间，没有记录时返回 null。 */
    fun latestFeedingStart(): Long? {
        val placeholders = RecordType.feedingTypes.joinToString(",") { "?" }
        val args = RecordType.feedingTypes.map { it.name }.toTypedArray()
        helper.readableDatabase.query(
            DbHelper.TABLE_RECORDS,
            arrayOf("start_time"),
            "deleted = 0 AND type IN ($placeholders)",
            args,
            null,
            null,
            "start_time DESC",
            "1"
        ).use { c ->
            return if (c.moveToFirst()) c.getLong(0) else null
        }
    }

    // ---------------------------------------------------------------- 疫苗接种记录

    /** 界面可见的疫苗记录（不含软删除的 tombstone）。 */
    fun getAllVaccines(): List<VaccineRecord> {
        val list = ArrayList<VaccineRecord>()
        helper.readableDatabase.query(
            DbHelper.TABLE_VACCINES,
            null,
            "deleted = 0",
            null,
            null,
            null,
            "date_epoch_day ASC, id ASC"
        ).use { c ->
            while (c.moveToNext()) list.add(c.toVaccineRecord())
        }
        return list
    }

    /** 新增疫苗记录：生成/沿用 uid，刷新 updated_at 并清除删除标记。 */
    fun insertVaccine(record: VaccineRecord): Long {
        val now = System.currentTimeMillis()
        val uid = record.uid.ifBlank { UUID.randomUUID().toString() }
        val doseKey = record.doseKey.ifBlank {
            if (record.custom) "custom:$uid" else throw IllegalArgumentException("规划内疫苗缺少剂次标识")
        }
        val normalized = record.copy(uid = uid, doseKey = doseKey, updatedAt = now, deleted = false)
        return helper.writableDatabase.insertOrThrow(DbHelper.TABLE_VACCINES, null, normalized.toVaccineValues())
    }

    /** 编辑疫苗记录：保留原有 uid，刷新 updated_at。 */
    fun updateVaccine(record: VaccineRecord): Int {
        val now = System.currentTimeMillis()
        val uid = record.uid.takeIf { it.isNotBlank() }
            ?: findVaccineUidById(record.id)
            ?: UUID.randomUUID().toString()
        val normalized = record.copy(uid = uid, updatedAt = now, deleted = false)
        return helper.writableDatabase.update(
            DbHelper.TABLE_VACCINES,
            normalized.toVaccineValues(),
            "id = ?",
            arrayOf(record.id.toString())
        )
    }

    /** 删除疫苗记录：只写软删除标记并刷新 updated_at，不物理删除。 */
    fun deleteVaccine(id: Long): Int {
        val values = ContentValues().apply {
            put("deleted", 1)
            put("updated_at", System.currentTimeMillis())
        }
        return helper.writableDatabase.update(
            DbHelper.TABLE_VACCINES,
            values,
            "id = ?",
            arrayOf(id.toString())
        )
    }

    override fun loadVaccinesForSync(): List<VaccineRecord> {
        val db = helper.writableDatabase
        val rows = ArrayList<VaccineRecord>()
        db.query(DbHelper.TABLE_VACCINES, null, null, null, null, null, "uid ASC, id ASC").use { c ->
            while (c.moveToNext()) rows.add(c.toVaccineRecord())
        }
        val now = System.currentTimeMillis()
        return rows.map { r ->
            if (r.uid.isBlank()) {
                val fixed = r.copy(
                    uid = UUID.randomUUID().toString(),
                    updatedAt = if (r.updatedAt > 0L) r.updatedAt else now
                )
                db.update(DbHelper.TABLE_VACCINES, fixed.toVaccineValues(), "id = ?", arrayOf(r.id.toString()))
                fixed
            } else {
                r
            }
        }
    }

    override fun applyMergedVaccinesForSync(vaccines: List<VaccineRecord>): Int {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            val existing = HashMap<String, VaccineRecord>()
            db.query(DbHelper.TABLE_VACCINES, null, null, null, null, null, null).use { c ->
                while (c.moveToNext()) {
                    val row = c.toVaccineRecord()
                    if (row.uid.isNotBlank()) existing[row.uid] = row
                }
            }
            var changed = 0
            for (incoming in vaccines) {
                val local = existing[incoming.uid]
                if (local == null) {
                    db.insertOrThrow(DbHelper.TABLE_VACCINES, null, incoming.copy(id = 0L).toVaccineValues())
                    changed++
                } else {
                    val winner = VaccineMerge.winner(local, incoming)
                    if (winner != local) {
                        db.update(
                            DbHelper.TABLE_VACCINES,
                            winner.copy(id = local.id).toVaccineValues(),
                            "id = ?",
                            arrayOf(local.id.toString())
                        )
                        changed++
                    }
                }
            }
            db.setTransactionSuccessful()
            return changed
        } finally {
            db.endTransaction()
        }
    }

    private fun findVaccineUidById(id: Long): String? {
        if (id <= 0L) return null
        helper.readableDatabase.query(
            DbHelper.TABLE_VACCINES,
            arrayOf("uid"),
            "id = ?",
            arrayOf(id.toString()),
            null,
            null,
            null,
            "1"
        ).use { c ->
            return if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null
        }
    }

    private fun Cursor.toVaccineRecord(): VaccineRecord {
        val status = VaccineStatus.entries.firstOrNull { it.name == getStringOrNull("status") }
            ?: VaccineStatus.PLANNED
        return VaccineRecord(
            id = getLong(getColumnIndexOrThrow("id")),
            uid = getStringOrNull("uid") ?: "",
            doseKey = getStringOrNull("dose_key") ?: "",
            name = getStringOrNull("name") ?: "",
            doseLabel = getStringOrNull("dose_label") ?: "",
            dateEpochDay = getLong(getColumnIndexOrThrow("date_epoch_day")),
            status = status,
            place = getStringOrNull("place"),
            batchNo = getStringOrNull("batch_no"),
            reaction = getStringOrNull("reaction"),
            note = getStringOrNull("note"),
            selfPaid = (getIntOrNull("self_paid") ?: 0) != 0,
            custom = (getIntOrNull("custom") ?: 0) != 0,
            updatedAt = getLongOrNull("updated_at") ?: 0L,
            deleted = (getIntOrNull("deleted") ?: 0) != 0
        )
    }

    private fun VaccineRecord.toVaccineValues(): ContentValues = ContentValues().apply {
        put("uid", uid)
        put("dose_key", doseKey)
        put("name", name)
        put("dose_label", doseLabel)
        put("date_epoch_day", dateEpochDay)
        put("status", status.name)
        putNullable("place", place)
        putNullable("batch_no", batchNo)
        putNullable("reaction", reaction)
        putNullable("note", note)
        put("self_paid", if (selfPaid) 1 else 0)
        put("custom", if (custom) 1 else 0)
        put("updated_at", updatedAt)
        put("deleted", if (deleted) 1 else 0)
    }

    /** 同步读取：包含已软删除的行（tombstone 需要继续参与合并），并修复缺失 uid 的历史行。 */
    override fun loadAllForSync(): List<SyncRecord> {
        val db = helper.writableDatabase
        val rows = ArrayList<Record>()
        db.query(DbHelper.TABLE_RECORDS, null, null, null, null, null, "uid ASC, id ASC").use { c ->
            while (c.moveToNext()) rows.add(c.toRecord())
        }
        val now = System.currentTimeMillis()
        return rows.map { r ->
            if (r.uid.isBlank()) {
                val fixed = r.copy(
                    uid = UUID.randomUUID().toString(),
                    updatedAt = if (r.updatedAt > 0L) r.updatedAt else now
                )
                db.update(DbHelper.TABLE_RECORDS, fixed.toValues(), "id = ?", arrayOf(r.id.toString()))
                fixed.toSyncRecord()
            } else {
                r.toSyncRecord()
            }
        }
    }

    /**
     * 把合并结果写回本机：
     * - 只做插入或更新，**绝不执行 DELETE**，远端缺失或合并结果里没有的本机行原样保留；
     * - 远端带来的删除只写 `deleted = 1` 的 tombstone，不物理删除本地记录；
     * - 同 uid 再次用 [SyncMerge.winner] 裁决，保证不会用旧数据覆盖本机更新的版本。
     */
    override fun applyMergedForSync(records: List<SyncRecord>): Int {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            val existing = HashMap<String, Record>()
            db.query(DbHelper.TABLE_RECORDS, null, null, null, null, null, null).use { c ->
                while (c.moveToNext()) {
                    val row = c.toRecord()
                    if (row.uid.isNotBlank()) existing[row.uid] = row
                }
            }
            var changed = 0
            for (incoming in records) {
                val local = existing[incoming.uid]
                if (local == null) {
                    // 远端已有的 tombstone 也记录下来，避免被其他设备后续误当作新记录。
                    db.insertOrThrow(DbHelper.TABLE_RECORDS, null, incoming.toRecord().toValues())
                    changed++
                } else {
                    val localSync = local.toSyncRecord()
                    val winner = SyncMerge.winner(localSync, incoming)
                    if (winner != localSync) {
                        db.update(
                            DbHelper.TABLE_RECORDS,
                            winner.toRecord(id = local.id).toValues(),
                            "id = ?",
                            arrayOf(local.id.toString())
                        )
                        changed++
                    }
                }
            }
            db.setTransactionSuccessful()
            return changed
        } finally {
            db.endTransaction()
        }
    }

    /**
     * 同步读取出生日期（YYYY-MM-DD；本机从未设置时为 null）。
     * 旧版本（1.0.0 及之前）设置过出生日期但还没有修改时间时，视为 0（云端的有效值会胜出）。
     */
    override fun loadBirthDateForSync(): BirthDateValue {
        val settings = prefs.load()
        val date = BirthDateRules.normalize(settings.birthDate)
        return if (date == null) BirthDateValue(null, 0L)
        else BirthDateValue(date, settings.birthDateUpdatedAt.coerceAtLeast(0L))
    }

    /**
     * 把合并后的出生日期写回本机设置（只更新出生日期相关字段，不触碰其他设置）。
     * 返回 1 表示本机出生日期有变化，否则返回 0。
     */
    override fun applyMergedBirthDateForSync(value: BirthDateValue): Int {
        val incoming = BirthDateRules.normalize(value.date) ?: return 0
        val current = prefs.load()
        val local = BirthDateValue(BirthDateRules.normalize(current.birthDate), current.birthDateUpdatedAt)
        val winner = BirthDateRules.winner(local, BirthDateValue(incoming, value.updatedAt.coerceAtLeast(0L)))
        val localDate = local.date.orEmpty()
        val winnerDate = winner.date.orEmpty()
        val winnerUpdatedAt = winner.updatedAt.coerceAtLeast(0L)
        if (winnerDate == localDate && winnerUpdatedAt == current.birthDateUpdatedAt.coerceAtLeast(0L)) return 0
        prefs.saveBirthDate(winnerDate, winnerUpdatedAt)
        return 1
    }

    private fun findUidById(id: Long): String? {
        if (id <= 0L) return null
        helper.readableDatabase.query(
            DbHelper.TABLE_RECORDS,
            arrayOf("uid"),
            "id = ?",
            arrayOf(id.toString()),
            null,
            null,
            null,
            "1"
        ).use { c ->
            return if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null
        }
    }

    private fun Cursor.toRecord(): Record = Record(
        id = getLong(getColumnIndexOrThrow("id")),
        type = RecordType.fromName(getString(getColumnIndexOrThrow("type"))),
        startTime = getLong(getColumnIndexOrThrow("start_time")),
        endTime = getLongOrNull("end_time"),
        amountMl = getIntOrNull("amount_ml"),
        durationMin = getIntOrNull("duration_min"),
        subtype = getStringOrNull("subtype"),
        foodType = getStringOrNull("food_type"),
        foodName = getStringOrNull("food_name"),
        weightKg = getDoubleOrNull("weight_kg"),
        heightCm = getDoubleOrNull("height_cm"),
        note = getStringOrNull("note"),
        caregiver = getStringOrNull("caregiver"),
        uid = getStringOrNull("uid") ?: "",
        updatedAt = getLongOrNull("updated_at") ?: 0L,
        deleted = (getIntOrNull("deleted") ?: 0) != 0
    )

    private fun Cursor.getLongOrNull(column: String): Long? {
        val i = getColumnIndexOrThrow(column)
        return if (isNull(i)) null else getLong(i)
    }

    private fun Cursor.getIntOrNull(column: String): Int? {
        val i = getColumnIndexOrThrow(column)
        return if (isNull(i)) null else getInt(i)
    }

    private fun Cursor.getDoubleOrNull(column: String): Double? {
        val i = getColumnIndexOrThrow(column)
        return if (isNull(i)) null else getDouble(i)
    }

    private fun Cursor.getStringOrNull(column: String): String? {
        val i = getColumnIndexOrThrow(column)
        return if (isNull(i)) null else getString(i)
    }

    private fun Record.toValues(): ContentValues = ContentValues().apply {
        put("type", type.name)
        put("start_time", startTime)
        putNullable("end_time", endTime)
        putNullable("amount_ml", amountMl)
        putNullable("duration_min", durationMin)
        putNullable("subtype", subtype)
        putNullable("food_type", foodType)
        putNullable("food_name", foodName)
        putNullable("weight_kg", weightKg?.takeIf { it.isFinite() })
        putNullable("height_cm", heightCm?.takeIf { it.isFinite() })
        putNullable("note", note)
        putNullable("caregiver", caregiver)
        put("uid", uid)
        put("updated_at", updatedAt)
        put("deleted", if (deleted) 1 else 0)
    }

    private fun ContentValues.putNullable(key: String, value: Any?) {
        when (value) {
            null -> putNull(key)
            is String -> put(key, value)
            is Int -> put(key, value)
            is Long -> put(key, value)
            is Double -> put(key, value)
            is Float -> put(key, value)
            else -> put(key, value.toString())
        }
    }
}
