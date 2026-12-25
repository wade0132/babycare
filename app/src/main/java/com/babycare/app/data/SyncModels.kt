package com.babycare.app.data

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** 当前同步文件格式版本。格式不兼容时宁可停止同步，也不覆盖云端数据。 */
const val SYNC_SCHEMA_VERSION = 1

/** 云端同步文件中一条记录的结构（纯 Kotlin，可在 JVM 单元测试中直接使用）。 */
data class SyncRecord(
    val uid: String,
    val type: RecordType,
    val startTime: Long,
    val endTime: Long? = null,
    val amountMl: Int? = null,
    val durationMin: Int? = null,
    val subtype: String? = null,
    val foodType: String? = null,
    val foodName: String? = null,
    val weightKg: Double? = null,
    val heightCm: Double? = null,
    val note: String? = null,
    val caregiver: String? = null,
    val updatedAt: Long = 0L,
    val deleted: Boolean = false
) {
    /**
     * 记录内容指纹（不含 deleted 与 updatedAt 以外的元数据），用于「更新时间相同」时的
     * 确定性裁决：两台设备分别用 (A, B) 和 (B, A) 顺序合并都会得到同一个结果。
     */
    fun contentKey(): String = listOf(
        type.name,
        startTime.toString(),
        endTime?.toString(),
        amountMl?.toString(),
        durationMin?.toString(),
        subtype,
        foodType,
        foodName,
        weightKg?.toString(),
        heightCm?.toString(),
        note,
        caregiver,
        updatedAt.toString(),
        deleted.toString()
    ).joinToString("\u0001") { it ?: "\u0000" }
}

fun Record.toSyncRecord(): SyncRecord = SyncRecord(
    uid = uid,
    type = type,
    startTime = startTime,
    endTime = endTime,
    amountMl = amountMl,
    durationMin = durationMin,
    subtype = subtype,
    foodType = foodType,
    foodName = foodName,
    weightKg = weightKg,
    heightCm = heightCm,
    note = note,
    caregiver = caregiver,
    updatedAt = updatedAt,
    deleted = deleted
)

fun SyncRecord.toRecord(id: Long = 0L): Record = Record(
    id = id,
    type = type,
    startTime = startTime,
    endTime = endTime,
    amountMl = amountMl,
    durationMin = durationMin,
    subtype = subtype,
    foodType = foodType,
    foodName = foodName,
    weightKg = weightKg,
    heightCm = heightCm,
    note = note,
    caregiver = caregiver,
    uid = uid,
    updatedAt = updatedAt,
    deleted = deleted
)

/**
 * 合并规则（纯函数）：
 * - 以稳定 [SyncRecord.uid] 为键做并集，**绝不丢弃任何一方的记录**（只有被更高版本的
 *   tombstone 遮盖时才标记为已删除，本机行仍然保留）。
 * - 同一 uid：`updatedAt` 更新者胜出；时间相同则 tombstone 优先；仍相同则按 [contentKey]
 *   的字典序取较大者，保证多端合并结果确定、收敛。
 */
object SyncMerge {

    fun winner(a: SyncRecord, b: SyncRecord): SyncRecord {
        require(a.uid == b.uid) { "uid mismatch: ${a.uid} vs ${b.uid}" }
        if (a.updatedAt != b.updatedAt) return if (a.updatedAt > b.updatedAt) a else b
        if (a.deleted != b.deleted) return if (a.deleted) a else b
        return if (a.contentKey() >= b.contentKey()) a else b
    }

    /** 返回按 uid 排序的并集，便于稳定地比较与上传。 */
    fun merge(local: List<SyncRecord>, remote: List<SyncRecord>): List<SyncRecord> {
        val byUid = HashMap<String, SyncRecord>(local.size + remote.size)
        for (r in local) {
            val old = byUid[r.uid]
            byUid[r.uid] = if (old == null) r else winner(old, r)
        }
        for (r in remote) {
            val old = byUid[r.uid]
            byUid[r.uid] = if (old == null) r else winner(old, r)
        }
        return byUid.values.sortedBy { it.uid }
    }
}

class SyncFormatException(message: String) : Exception(message)

/** 云端同步文件（JSON）编解码。解析失败必须抛异常，由调用方中止同步，避免用半截数据覆盖云端。 */
object SyncCodec {

    fun encode(records: List<SyncRecord>, now: Long = System.currentTimeMillis()): String {
        val array = JSONArray()
        for (r in records.sortedBy { it.uid }) {
            val o = JSONObject()
            o.put("uid", r.uid)
            o.put("type", r.type.name)
            o.put("startTime", r.startTime)
            r.endTime?.let { o.put("endTime", it) }
            r.amountMl?.let { o.put("amountMl", it) }
            r.durationMin?.let { o.put("durationMin", it) }
            r.subtype?.let { o.put("subtype", it) }
            r.foodType?.let { o.put("foodType", it) }
            r.foodName?.let { o.put("foodName", it) }
            r.weightKg?.takeIf { it.isFinite() }?.let { o.put("weightKg", it) }
            r.heightCm?.takeIf { it.isFinite() }?.let { o.put("heightCm", it) }
            r.note?.let { o.put("note", it) }
            r.caregiver?.let { o.put("caregiver", it) }
            o.put("updatedAt", r.updatedAt)
            o.put("deleted", r.deleted)
            array.put(o)
        }
        return JSONObject()
            .put("schemaVersion", SYNC_SCHEMA_VERSION)
            .put("updatedAt", now)
            .put("records", array)
            .toString()
    }

    @Throws(SyncFormatException::class)
    fun decode(text: String): List<SyncRecord> {
        val root: JSONObject = try {
            JSONObject(text)
        } catch (e: JSONException) {
            throw SyncFormatException("云端同步文件不是有效的 JSON，已停止同步以保护数据")
        }
        val schemaValue = root.opt("schemaVersion")
        if (schemaValue !is Number) {
            throw SyncFormatException("云端同步文件缺少版本信息，已停止同步以保护数据")
        }
        val schema = schemaValue.toInt()
        if (schema != SYNC_SCHEMA_VERSION) {
            throw SyncFormatException(
                "云端同步数据版本为 v$schema，当前应用仅支持 v$SYNC_SCHEMA_VERSION；为避免覆盖较新数据已停止同步，请升级应用"
            )
        }
        val array = root.opt("records")
        if (array !is JSONArray) {
            throw SyncFormatException("云端同步文件缺少记录列表，已停止同步以保护数据")
        }
        val result = ArrayList<SyncRecord>(array.length())
        for (i in 0 until array.length()) {
            val o = array.opt(i)
            if (o !is JSONObject) throw SyncFormatException("云端同步文件第 ${i + 1} 条记录格式不正确")
            result.add(parseRecord(o, i))
        }
        return result
    }

    private fun parseRecord(o: JSONObject, index: Int): SyncRecord {
        val where = "第 ${index + 1} 条记录"
        try {
            val uid = o.opt("uid")
            if (uid !is String || uid.isBlank()) throw SyncFormatException("$where 缺少 uid")
            val typeName = o.opt("type")
            if (typeName !is String) throw SyncFormatException("$where 缺少类型")
            val type = RecordType.fromNameOrNull(typeName)
                ?: throw SyncFormatException("$where 包含当前版本不支持的类型：$typeName")
            val startTime = o.opt("startTime")
            if (startTime !is Number) throw SyncFormatException("$where 缺少开始时间")
            val updatedAt = o.opt("updatedAt").let { v ->
                when {
                    v == null || v == JSONObject.NULL -> 0L
                    v is Number -> v.toLong()
                    else -> throw SyncFormatException("$where 的 updatedAt 格式不正确")
                }
            }
            val deleted = o.opt("deleted").let { v ->
                when {
                    v == null || v == JSONObject.NULL -> false
                    v is Boolean -> v
                    else -> throw SyncFormatException("$where 的 deleted 格式不正确")
                }
            }
            return SyncRecord(
                uid = uid,
                type = type,
                startTime = startTime.toLong(),
                endTime = o.nullableLong("endTime", where),
                amountMl = o.nullableInt("amountMl", where),
                durationMin = o.nullableInt("durationMin", where),
                subtype = o.nullableString("subtype", where),
                foodType = o.nullableString("foodType", where),
                foodName = o.nullableString("foodName", where),
                weightKg = o.nullableDouble("weightKg", where),
                heightCm = o.nullableDouble("heightCm", where),
                note = o.nullableString("note", where),
                caregiver = o.nullableString("caregiver", where),
                updatedAt = updatedAt,
                deleted = deleted
            )
        } catch (e: JSONException) {
            throw SyncFormatException("$where 无法解析：${e.message ?: "格式错误"}")
        }
    }

    private fun JSONObject.isAbsent(key: String): Boolean = !has(key) || isNull(key)

    private fun JSONObject.nullableString(key: String, where: String): String? {
        if (isAbsent(key)) return null
        val v = opt(key)
        if (v !is String) throw SyncFormatException("$where 的 $key 字段格式不正确")
        return v
    }

    private fun JSONObject.nullableLong(key: String, where: String): Long? {
        if (isAbsent(key)) return null
        val v = opt(key)
        if (v !is Number) throw SyncFormatException("$where 的 $key 字段格式不正确")
        return v.toLong()
    }

    private fun JSONObject.nullableInt(key: String, where: String): Int? {
        if (isAbsent(key)) return null
        val v = opt(key)
        if (v !is Number) throw SyncFormatException("$where 的 $key 字段格式不正确")
        return v.toInt()
    }

    private fun JSONObject.nullableDouble(key: String, where: String): Double? {
        if (isAbsent(key)) return null
        val v = opt(key)
        if (v !is Number) throw SyncFormatException("$where 的 $key 字段格式不正确")
        val d = v.toDouble()
        if (!d.isFinite()) throw SyncFormatException("$where 的 $key 字段超出范围")
        return d
    }
}

/** 本机同步数据读写（由 Repository 实现；测试中用内存实现）。 */
interface SyncLocalStore {
    fun loadAllForSync(): List<SyncRecord>

    /** 把合并结果写回本机（只插入或更新，绝不物理删除任何行），返回实际变更的行数。 */
    fun applyMergedForSync(records: List<SyncRecord>): Int
}

data class RemoteFile(val content: ByteArray, val etag: String?)

interface RemoteStore {
    /** 远端不存在时返回 null。 */
    fun fetch(): RemoteFile?

    /**
     * 上传成功返回新的 ETag（可能为 null）。
     * - [etag] 非空时带 `If-Match` 做条件更新；
     * - 否则当 [ifMissing] 为 true（本次拉取时远端不存在）时带 `If-None-Match: *`，避免并发覆盖；
     * - 两者都不满足时只能无条件 PUT（服务器没给 ETag，应用层仍会先合并再上传）。
     * 冲突时抛 [SyncErrorKind.CONFLICT] 异常。
     */
    fun upload(content: ByteArray, etag: String?, ifMissing: Boolean): String?
}

enum class SyncErrorKind {
    NETWORK, AUTH, RATE_LIMIT, CONFLICT, SERVER, FORMAT, CONFIG, STORAGE
}

class SyncException(
    val kind: SyncErrorKind,
    val userMessage: String,
    val retryable: Boolean = false,
    cause: Throwable? = null
) : Exception(userMessage, cause)
