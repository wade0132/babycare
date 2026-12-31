package com.babycare.app.data

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.LocalDate

/**
 * 当前同步文件格式版本。
 * - v1：只有 `records`（喂养等日常记录）。
 * - v2：新增 `vaccines`（疫苗接种记录）；仍能读取 v1 并自动升级上传为 v2。
 * 遇到高于 [SYNC_SCHEMA_VERSION] 的版本宁可停止同步，也不覆盖云端数据。
 */
const val SYNC_SCHEMA_VERSION = 2
const val SYNC_SCHEMA_VERSION_V1 = 1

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

/** 疫苗记录的合并规则（与 [SyncMerge] 相同：并集、较新者胜出、同时间 tombstone 优先、内容指纹裁决）。 */
object VaccineMerge {

    fun winner(a: VaccineRecord, b: VaccineRecord): VaccineRecord {
        require(a.uid == b.uid) { "uid mismatch: ${a.uid} vs ${b.uid}" }
        if (a.updatedAt != b.updatedAt) return if (a.updatedAt > b.updatedAt) a else b
        if (a.deleted != b.deleted) return if (a.deleted) a else b
        return if (a.contentKey() >= b.contentKey()) a else b
    }

    fun merge(local: List<VaccineRecord>, remote: List<VaccineRecord>): List<VaccineRecord> {
        val byUid = HashMap<String, VaccineRecord>(local.size + remote.size)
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

/** 同步文件里的全部数据：日常记录 + 疫苗接种记录。 */
data class SyncSnapshot(
    val records: List<SyncRecord> = emptyList(),
    val vaccines: List<VaccineRecord> = emptyList(),
    /** 这份快照来自哪个版本的云端文件（v1 读取后会在下次同步时升级上传为 v2）。 */
    val schemaVersion: Int = SYNC_SCHEMA_VERSION,
    /** 宝宝出生日期（YYYY-MM-DD，可选字段；1.0.1 起同步，供云端按出生日期推算疫苗计划）。 */
    val birthDate: String? = null,
    /** 出生日期最近一次修改时间（毫秒时间戳），用于多端「最新者胜出」。 */
    val birthDateUpdatedAt: Long = 0L
)

/** 宝宝出生日期及其修改时间，用于多端同步合并。 */
data class BirthDateValue(
    val date: String? = null,
    val updatedAt: Long = 0L
)

/** 出生日期的校验与合并规则（纯函数）。 */
object BirthDateRules {
    private val PATTERN = Regex("^\\d{4}-\\d{2}-\\d{2}$")

    /** 只接受合法的 YYYY-MM-DD；空值或非法值一律返回 null。 */
    fun normalize(raw: String?): String? {
        val text = raw?.trim().orEmpty()
        if (!PATTERN.matches(text)) return null
        return try {
            LocalDate.parse(text).toString()
        } catch (e: Exception) {
            null
        }
    }

    /** 合并本机与云端的出生日期：合法值优先、修改时间新者胜出，相同时间取日期字典序较大者，保证多端收敛。 */
    fun winner(local: BirthDateValue, remote: BirthDateValue): BirthDateValue {
        val l = BirthDateValue(normalize(local.date), local.updatedAt.coerceAtLeast(0L))
        val r = BirthDateValue(normalize(remote.date), remote.updatedAt.coerceAtLeast(0L))
        if (l.date == null && r.date == null) return BirthDateValue(null, 0L)
        if (l.date == null) return r
        if (r.date == null) return l
        if (l.updatedAt != r.updatedAt) return if (l.updatedAt > r.updatedAt) l else r
        return if (l.date >= r.date) l else r
    }
}

class SyncFormatException(message: String) : Exception(message)

/** 云端同步文件（JSON）编解码。解析失败必须抛异常，由调用方中止同步，避免用半截数据覆盖云端。 */
object SyncCodec {

    /** 兼容旧调用：只编码日常记录（疫苗列表为空），新代码应使用 [encodeSnapshot]。 */
    fun encode(records: List<SyncRecord>, now: Long = System.currentTimeMillis()): String =
        encodeSnapshot(SyncSnapshot(records = records), now)

    fun encodeSnapshot(snapshot: SyncSnapshot, now: Long = System.currentTimeMillis()): String {
        val recordsArray = JSONArray()
        for (r in snapshot.records.sortedBy { it.uid }) {
            recordsArray.put(recordToJson(r))
        }
        val vaccinesArray = JSONArray()
        for (v in snapshot.vaccines.sortedBy { it.uid }) {
            vaccinesArray.put(vaccineToJson(v))
        }
        val root = JSONObject()
            .put("schemaVersion", SYNC_SCHEMA_VERSION)
            .put("updatedAt", now)
            .put("records", recordsArray)
            .put("vaccines", vaccinesArray)
        BirthDateRules.normalize(snapshot.birthDate)?.let { birth ->
            root.put("birthDate", birth)
            if (snapshot.birthDateUpdatedAt > 0L) root.put("birthDateUpdatedAt", snapshot.birthDateUpdatedAt)
        }
        return root.toString()
    }

    private fun recordToJson(r: SyncRecord): JSONObject = JSONObject().apply {
        put("uid", r.uid)
        put("type", r.type.name)
        put("startTime", r.startTime)
        r.endTime?.let { put("endTime", it) }
        r.amountMl?.let { put("amountMl", it) }
        r.durationMin?.let { put("durationMin", it) }
        r.subtype?.let { put("subtype", it) }
        r.foodType?.let { put("foodType", it) }
        r.foodName?.let { put("foodName", it) }
        r.weightKg?.takeIf { it.isFinite() }?.let { put("weightKg", it) }
        r.heightCm?.takeIf { it.isFinite() }?.let { put("heightCm", it) }
        r.note?.let { put("note", it) }
        r.caregiver?.let { put("caregiver", it) }
        put("updatedAt", r.updatedAt)
        put("deleted", r.deleted)
    }

    private fun vaccineToJson(v: VaccineRecord): JSONObject = JSONObject().apply {
        put("uid", v.uid)
        put("doseKey", v.doseKey)
        put("name", v.name)
        put("doseLabel", v.doseLabel)
        put("dateEpochDay", v.dateEpochDay)
        put("status", v.status.name)
        v.place?.let { put("place", it) }
        v.batchNo?.let { put("batchNo", it) }
        v.reaction?.let { put("reaction", it) }
        v.note?.let { put("note", it) }
        put("selfPaid", v.selfPaid)
        put("custom", v.custom)
        put("updatedAt", v.updatedAt)
        put("deleted", v.deleted)
    }

    /** 兼容旧调用：只返回日常记录。 */
    @Throws(SyncFormatException::class)
    fun decode(text: String): List<SyncRecord> = decodeSnapshot(text).records

    /**
     * 解析同步文件。
     * - v1（旧版）：没有 `vaccines`，按空列表处理；
     * - v2：必须同时包含 `records` 与 `vaccines` 数组；
     * - 其他版本或不完整/损坏的字段一律抛 [SyncFormatException]，由同步引擎中止上传。
     */
    @Throws(SyncFormatException::class)
    fun decodeSnapshot(text: String): SyncSnapshot {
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
        if (schema < SYNC_SCHEMA_VERSION_V1 || schema > SYNC_SCHEMA_VERSION) {
            throw SyncFormatException(
                "云端同步数据版本为 v$schema，当前应用仅支持 v1–v$SYNC_SCHEMA_VERSION；为避免覆盖较新数据已停止同步，请升级应用"
            )
        }
        val array = root.opt("records")
        if (array !is JSONArray) {
            throw SyncFormatException("云端同步文件缺少记录列表，已停止同步以保护数据")
        }
        val records = ArrayList<SyncRecord>(array.length())
        for (i in 0 until array.length()) {
            val o = array.opt(i)
            if (o !is JSONObject) throw SyncFormatException("云端同步文件第 ${i + 1} 条记录格式不正确")
            records.add(parseRecord(o, i))
        }
        val vaccines = ArrayList<VaccineRecord>()
        if (schema >= SYNC_SCHEMA_VERSION) {
            val vaccineArray = root.opt("vaccines")
            if (vaccineArray !is JSONArray) {
                throw SyncFormatException("云端同步文件缺少疫苗记录列表，已停止同步以保护数据")
            }
            for (i in 0 until vaccineArray.length()) {
                val o = vaccineArray.opt(i)
                if (o !is JSONObject) throw SyncFormatException("云端同步文件第 ${i + 1} 条疫苗记录格式不正确")
                vaccines.add(parseVaccine(o, i))
            }
        }
        // birthDate 是 1.0.1 新增的可选字段：缺失或非法时按 null 处理，不阻断旧文件同步。
        val birthDate = BirthDateRules.normalize(root.opt("birthDate") as? String)
        val birthDateUpdatedAt = if (birthDate == null) {
            0L
        } else {
            (root.opt("birthDateUpdatedAt") as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L
        }
        return SyncSnapshot(
            records = records,
            vaccines = vaccines,
            schemaVersion = schema,
            birthDate = birthDate,
            birthDateUpdatedAt = birthDateUpdatedAt
        )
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

    private fun parseVaccine(o: JSONObject, index: Int): VaccineRecord {
        val where = "第 ${index + 1} 条疫苗记录"
        try {
            val uid = o.opt("uid")
            if (uid !is String || uid.isBlank()) throw SyncFormatException("$where 缺少 uid")
            val doseKey = o.opt("doseKey")
            if (doseKey !is String || doseKey.isBlank()) throw SyncFormatException("$where 缺少剂次标识")
            val name = o.opt("name")
            if (name !is String || name.isBlank()) throw SyncFormatException("$where 缺少疫苗名称")
            val doseLabel = o.opt("doseLabel")
            if (doseLabel !is String) throw SyncFormatException("$where 缺少剂次名称")
            val dateEpochDay = o.opt("dateEpochDay")
            if (dateEpochDay !is Number) throw SyncFormatException("$where 缺少日期")
            val statusName = o.opt("status")
            if (statusName !is String) throw SyncFormatException("$where 缺少接种状态")
            val status = VaccineStatus.entries.firstOrNull { it.name == statusName }
                ?: throw SyncFormatException("$where 的接种状态无法识别：$statusName")
            return VaccineRecord(
                uid = uid,
                doseKey = doseKey,
                name = name,
                doseLabel = doseLabel,
                dateEpochDay = dateEpochDay.toLong(),
                status = status,
                place = o.nullableString("place", where),
                batchNo = o.nullableString("batchNo", where),
                reaction = o.nullableString("reaction", where),
                note = o.nullableString("note", where),
                selfPaid = o.booleanField("selfPaid", where),
                custom = o.booleanField("custom", where),
                updatedAt = o.nullableLong("updatedAt", where) ?: 0L,
                deleted = o.booleanField("deleted", where)
            )
        } catch (e: JSONException) {
            throw SyncFormatException("$where 无法解析：${e.message ?: "格式错误"}")
        }
    }

    private fun JSONObject.booleanField(key: String, where: String): Boolean {
        if (isAbsent(key)) return false
        val v = opt(key)
        if (v !is Boolean) throw SyncFormatException("$where 的 $key 字段格式不正确")
        return v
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

    /** 本机所有疫苗记录（含 tombstone）。默认空实现，便于只测试日常记录的旧替身继续使用。 */
    fun loadVaccinesForSync(): List<VaccineRecord> = emptyList()

    /** 把疫苗记录的合并结果写回本机（只插入或更新，绝不物理删除任何行）。 */
    fun applyMergedVaccinesForSync(vaccines: List<VaccineRecord>): Int = 0

    /** 本机当前的出生日期与修改时间（可选，默认无）。 */
    fun loadBirthDateForSync(): BirthDateValue = BirthDateValue()

    /** 把合并后的出生日期写回本机设置；有变化返回 1，否则返回 0。 */
    fun applyMergedBirthDateForSync(value: BirthDateValue): Int = 0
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

/**
 * 「清除本地/云端记录」的二次确认密码规则：恰好 4 位数字，默认 `0000`，可自行修改。
 * 仅用于防止误操作，不是账号凭据，也不参与同步。保存在本机 SharedPreferences 中。
 */
object CloudClearPasswordPolicy {
    const val DEFAULT = "0000"
    private val DIGITS_4 = Regex("^\\d{4}$")

    fun isValid(password: String): Boolean = DIGITS_4.matches(password)

    /** 已保存的密码非法或缺失时回退到默认值 `0000`。 */
    fun effective(saved: String?): String = if (saved != null && isValid(saved)) saved else DEFAULT

    /** 校验用户输入的确认密码是否与已保存的密码一致。 */
    fun matches(saved: String?, input: String): Boolean = effective(saved) == input
}
