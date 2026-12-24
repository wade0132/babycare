package com.babycare.app.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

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
                caregiver TEXT
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_records_start ON $TABLE_RECORDS (start_time)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // 首版数据库，暂无迁移。
    }

    companion object {
        const val DB_NAME = "babycare.db"
        const val DB_VERSION = 1
        const val TABLE_RECORDS = "records"
    }
}

class Repository(context: Context) {
    private val appContext = context.applicationContext
    private val helper = DbHelper(appContext)

    fun getAll(): List<Record> {
        val list = ArrayList<Record>()
        helper.readableDatabase.query(
            DbHelper.TABLE_RECORDS,
            null,
            null,
            null,
            null,
            null,
            "start_time ASC, id ASC"
        ).use { c ->
            while (c.moveToNext()) list.add(c.toRecord())
        }
        return list
    }

    fun insert(record: Record): Long =
        helper.writableDatabase.insertOrThrow(DbHelper.TABLE_RECORDS, null, record.toValues())

    fun update(record: Record): Int =
        helper.writableDatabase.update(
            DbHelper.TABLE_RECORDS,
            record.toValues(),
            "id = ?",
            arrayOf(record.id.toString())
        )

    fun delete(id: Long): Int =
        helper.writableDatabase.delete(DbHelper.TABLE_RECORDS, "id = ?", arrayOf(id.toString()))

    fun deleteAll() {
        helper.writableDatabase.delete(DbHelper.TABLE_RECORDS, null, null)
    }

    /** 最近一次喂养（含辅食）的开始时间，没有记录时返回 null。 */
    fun latestFeedingStart(): Long? {
        val placeholders = RecordType.feedingTypes.joinToString(",") { "?" }
        val args = RecordType.feedingTypes.map { it.name }.toTypedArray()
        helper.readableDatabase.query(
            DbHelper.TABLE_RECORDS,
            arrayOf("start_time"),
            "type IN ($placeholders)",
            args,
            null,
            null,
            "start_time DESC",
            "1"
        ).use { c ->
            return if (c.moveToFirst()) c.getLong(0) else null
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
        caregiver = getStringOrNull("caregiver")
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
        putNullable("weight_kg", weightKg)
        putNullable("height_cm", heightCm)
        putNullable("note", note)
        putNullable("caregiver", caregiver)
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
