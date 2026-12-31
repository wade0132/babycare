package com.babycare.app

import com.babycare.app.data.CloudClearPasswordPolicy
import com.babycare.app.data.BirthDateRules
import com.babycare.app.data.BirthDateValue
import com.babycare.app.data.RecordType
import com.babycare.app.data.RemoteFile
import com.babycare.app.data.RemoteStore
import com.babycare.app.data.SyncCodec
import com.babycare.app.data.SyncErrorKind
import com.babycare.app.data.SyncException
import com.babycare.app.data.SyncFormatException
import com.babycare.app.data.SyncLocalStore
import com.babycare.app.data.SyncMerge
import com.babycare.app.data.SyncRecord
import com.babycare.app.data.SyncSnapshot
import com.babycare.app.data.VaccineMerge
import com.babycare.app.data.VaccineRecord
import com.babycare.app.data.VaccineStatus
import com.babycare.app.sync.SyncEngine
import com.babycare.app.sync.WebDavClient
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger

class SyncTest {

    // ------------------------------------------------------------------ 测试替身

    private fun rec(
        uid: String,
        updatedAt: Long,
        deleted: Boolean = false,
        type: RecordType = RecordType.FORMULA,
        startTime: Long = 1_000L,
        amountMl: Int? = 120,
        note: String? = null
    ) = SyncRecord(
        uid = uid,
        type = type,
        startTime = startTime,
        amountMl = amountMl,
        note = note,
        updatedAt = updatedAt,
        deleted = deleted
    )

    private fun vrec(
        uid: String,
        updatedAt: Long,
        deleted: Boolean = false,
        doseKey: String = "DTaP#1",
        name: String = "百白破疫苗",
        doseLabel: String = "第1剂",
        dateEpochDay: Long = 20_500L,
        status: VaccineStatus = VaccineStatus.DONE,
        placed: String? = "社区门诊",
        selfPaid: Boolean = false,
        custom: Boolean = false
    ) = VaccineRecord(
        uid = uid,
        doseKey = doseKey,
        name = name,
        doseLabel = doseLabel,
        dateEpochDay = dateEpochDay,
        status = status,
        place = placed,
        batchNo = null,
        reaction = null,
        note = null,
        selfPaid = selfPaid,
        custom = custom,
        updatedAt = updatedAt,
        deleted = deleted
    )

    private class MemoryLocalStore(
        initial: List<SyncRecord> = emptyList(),
        initialVaccines: List<VaccineRecord> = emptyList(),
        var birthDate: BirthDateValue = BirthDateValue()
    ) : SyncLocalStore {
        val rows = LinkedHashMap<String, SyncRecord>()
        val vaccineRows = LinkedHashMap<String, VaccineRecord>()

        init {
            initial.forEach { rows[it.uid] = it }
            initialVaccines.forEach { vaccineRows[it.uid] = it }
        }

        override fun loadAllForSync(): List<SyncRecord> = rows.values.toList()

        override fun applyMergedForSync(records: List<SyncRecord>): Int {
            var changed = 0
            for (r in records) {
                val old = rows[r.uid]
                if (old == null) {
                    rows[r.uid] = r
                    changed++
                } else {
                    val winner = SyncMerge.winner(old, r)
                    if (winner != old) {
                        rows[r.uid] = winner
                        changed++
                    }
                }
            }
            return changed
        }

        override fun loadVaccinesForSync(): List<VaccineRecord> = vaccineRows.values.toList()

        override fun applyMergedVaccinesForSync(vaccines: List<VaccineRecord>): Int {
            var changed = 0
            for (v in vaccines) {
                val old = vaccineRows[v.uid]
                if (old == null) {
                    vaccineRows[v.uid] = v
                    changed++
                } else {
                    val winner = VaccineMerge.winner(old, v)
                    if (winner != old) {
                        vaccineRows[v.uid] = winner
                        changed++
                    }
                }
            }
            return changed
        }

        override fun loadBirthDateForSync(): BirthDateValue = birthDate

        override fun applyMergedBirthDateForSync(value: BirthDateValue): Int {
            val winner = BirthDateRules.winner(birthDate, value)
            if (winner == birthDate) return 0
            birthDate = winner
            return 1
        }
    }

    private class FakeRemote(var content: ByteArray? = null, var etag: String? = null) : RemoteStore {
        var fetchFailure: SyncException? = null
        var uploadFailure: SyncException? = null
        var beforeUpload: (() -> Unit)? = null
        var fetchCount = 0
        val uploadContents = ArrayList<ByteArray>()

        override fun fetch(): RemoteFile? {
            fetchCount++
            fetchFailure?.let { throw it }
            val c = content ?: return null
            return RemoteFile(c, etag)
        }

        override fun upload(content: ByteArray, etag: String?, ifMissing: Boolean): String? {
            uploadContents.add(content)
            beforeUpload?.invoke()
            uploadFailure?.let { throw it }
            if (etag != null && etag != this.etag) {
                throw SyncException(SyncErrorKind.CONFLICT, "etag mismatch 412", true)
            }
            if (ifMissing && this.content != null) {
                throw SyncException(SyncErrorKind.CONFLICT, "already exists 412", true)
            }
            this.content = content
            this.etag = "etag-${uploadContents.size}"
            return this.etag
        }

        fun decoded(): List<SyncRecord> = SyncCodec.decode(String(content!!, Charsets.UTF_8))

        fun decodedSnapshot(): SyncSnapshot = SyncCodec.decodeSnapshot(String(content!!, Charsets.UTF_8))
    }

    // ------------------------------------------------------------------ 合并规则

    @Test
    fun merge_keepsUnionOfBothSides_andPicksNewestByUpdatedAt() {
        val local = listOf(rec("a", 100, amountMl = 100), rec("local-only", 100))
        val remote = listOf(rec("a", 200, amountMl = 150), rec("remote-only", 100))

        val merged = SyncMerge.merge(local, remote).associateBy { it.uid }

        assertEquals(setOf("a", "local-only", "remote-only"), merged.keys)
        assertEquals(150, merged.getValue("a").amountMl)
        assertEquals(200L, merged.getValue("a").updatedAt)
        // 交换两边的顺序、或把并集再合并一次，结果都完全相同（可交换、幂等、收敛）
        assertEquals(SyncMerge.merge(local, remote), SyncMerge.merge(remote, local))
        val once = SyncMerge.merge(local, remote)
        assertEquals(once, SyncMerge.merge(local, once))
        assertEquals(once, SyncMerge.merge(remote, once))
    }

    @Test
    fun merge_localNewerWinsOverOlderRemoteVersion() {
        val local = listOf(rec("a", 500, amountMl = 180, note = "本机新修改"))
        val remote = listOf(rec("a", 300, amountMl = 90, note = "云端旧值"))
        val winner = SyncMerge.merge(local, remote).single()
        assertEquals(180, winner.amountMl)
        assertEquals("本机新修改", winner.note)
    }

    @Test
    fun merge_newerTombstoneHidesRecordButRecordsRemainInUnion() {
        val local = listOf(rec("a", 100))
        val remote = listOf(rec("a", 300, deleted = true))
        val merged = SyncMerge.merge(local, remote).single()
        assertTrue(merged.deleted)
        assertEquals(300L, merged.updatedAt)
        // 并集仍然包含这条记录（只是被 tombstone 遮盖），不会被物理丢弃
        assertEquals(1, SyncMerge.merge(local, remote).size)
    }

    @Test
    fun merge_olderTombstoneDoesNotOverrideNewerEdit() {
        val local = listOf(rec("a", 500, amountMl = 160, deleted = false))
        val remote = listOf(rec("a", 400, deleted = true))
        val winner = SyncMerge.merge(local, remote).single()
        assertFalse(winner.deleted)
        assertEquals(160, winner.amountMl)
    }

    @Test
    fun merge_equalTimestamp_isDeterministicAndOrderIndependent() {
        val x = rec("same", 777, amountMl = 120, note = "甲")
        val y = rec("same", 777, amountMl = 150, note = "乙")
        val xy = SyncMerge.merge(listOf(x), listOf(y))
        val yx = SyncMerge.merge(listOf(y), listOf(x))
        assertEquals(xy, yx)
        val winner = xy.single()
        assertTrue(winner == x || winner == y)
        // 再次合并仍然稳定
        assertEquals(xy, SyncMerge.merge(listOf(winner), listOf(x, y)))

        // 同一时间戳下删除优先（确定性）
        val edit = rec("tie", 900, deleted = false)
        val tomb = rec("tie", 900, deleted = true)
        assertTrue(SyncMerge.merge(listOf(edit), listOf(tomb)).single().deleted)
        assertTrue(SyncMerge.merge(listOf(tomb), listOf(edit)).single().deleted)
    }

    @Test
    fun merge_duplicateUidWithinRemotePayload_isHandledDeterministically() {
        val local = emptyList<SyncRecord>()
        val remote = listOf(rec("d", 100, amountMl = 100), rec("d", 200, amountMl = 200))
        assertEquals(200, SyncMerge.merge(local, remote).single().amountMl)
    }

    // ------------------------------------------------------------------ JSON 编解码

    @Test
    fun codec_roundTripsAllFieldsUnicodeAndTombstones() {
        val records = listOf(
            SyncRecord(
                uid = "u1", type = RecordType.FORMULA, startTime = 1_700_000_000_000L,
                amountMl = 120, note = "备注 \"引号\"\n换行 & 表情 🍼", caregiver = "妈妈",
                weightKg = 6.35, heightCm = 62.5, updatedAt = 123L, deleted = false
            ),
            SyncRecord(
                uid = "u2", type = RecordType.SLEEP, startTime = 1_700_000_100_000L,
                endTime = 1_700_005_100_000L, note = null, updatedAt = 456L, deleted = true
            ),
            SyncRecord(
                uid = "u3", type = RecordType.BREAST, startTime = 3000L, durationMin = 15,
                subtype = "左侧", updatedAt = 789L
            ),
            SyncRecord(
                uid = "u4", type = RecordType.SOLID, startTime = 4000L, foodType = "米粉",
                foodName = "南瓜泥", updatedAt = 790L
            ),
            SyncRecord(
                uid = "u5", type = RecordType.DIAPER, startTime = 5000L, subtype = "小便",
                updatedAt = 791L
            ),
            SyncRecord(
                uid = "u6", type = RecordType.GROWTH, startTime = 6000L, weightKg = 8.0,
                heightCm = 70.5, updatedAt = 792L
            ),
            SyncRecord(
                uid = "u7", type = RecordType.NOTE, startTime = 7000L, note = "随记",
                updatedAt = 793L
            )
        )
        val encoded = SyncCodec.encode(records, now = 999L)
        val decoded = SyncCodec.decode(encoded)
        assertEquals(records.sortedBy { it.uid }, decoded)
    }

    @Test
    fun codec_preservesEmptyStringDistinctFromNull() {
        val r = SyncRecord(
            uid = "u-empty", type = RecordType.FORMULA, startTime = 1L, amountMl = 0,
            note = "", caregiver = null, updatedAt = 5L
        )
        val decoded = SyncCodec.decode(SyncCodec.encode(listOf(r))).single()
        assertEquals("", decoded.note)
        assertNull(decoded.caregiver)
        assertEquals(0, decoded.amountMl)
    }

    @Test
    fun codec_rejectsInvalidOrIncompatiblePayloads() {
        val badInputs = listOf(
            "",
            "not json",
            "[]",
            "{}",
            // 未来版本（v3）不支持，必须停止同步而不是覆盖
            """{"schemaVersion":3,"records":[],"vaccines":[]}""",
            // v2 缺少疫苗数组 / 格式不对
            """{"schemaVersion":2,"records":[]}""",
            """{"schemaVersion":2,"records":[],"vaccines":{}}""",
            """{"schemaVersion":2,"records":[],"vaccines":["oops"]}""",
            """{"schemaVersion":2,"records":[],"vaccines":[{"uid":"v","doseKey":"DTaP#1","name":"百白破","doseLabel":"第1剂","dateEpochDay":1}]}""",
            """{"schemaVersion":2,"records":[],"vaccines":[{"uid":"v","doseKey":"DTaP#1","name":"百白破","doseLabel":"第1剂","dateEpochDay":1,"status":"UNKNOWN"}]}""",
            """{"schemaVersion":2,"records":[],"vaccines":[{"uid":"v","doseKey":"DTaP#1","name":"百白破","doseLabel":"第1剂","dateEpochDay":"today","status":"DONE"}]}""",
            """{"schemaVersion":2,"records":[],"vaccines":[{"uid":"","doseKey":"DTaP#1","name":"百白破","doseLabel":"第1剂","dateEpochDay":1,"status":"DONE"}]}""",
            """{"schemaVersion":2,"records":[],"vaccines":[{"uid":"v","doseKey":"DTaP#1","name":"百白破","doseLabel":"第1剂","dateEpochDay":1,"status":"DONE","selfPaid":"yes"}]}""",
            """{"schemaVersion":"1","records":[]}""",
            """{"schemaVersion":1}""",
            """{"schemaVersion":1,"records":{}}""",
            """{"schemaVersion":1,"records":[{"uid":"a","type":"FORMULA"}]}""",
            """{"schemaVersion":1,"records":[{"uid":"","type":"FORMULA","startTime":1}]}""",
            """{"schemaVersion":1,"records":[{"uid":"a","type":"CRYING","startTime":1}]}""",
            """{"schemaVersion":1,"records":[{"uid":"a","type":"FORMULA","startTime":"yesterday"}]}""",
            """{"schemaVersion":1,"records":[{"uid":"a","type":"FORMULA","startTime":1,"updatedAt":"x"}]}""",
            """{"schemaVersion":1,"records":[{"uid":"a","type":"FORMULA","startTime":1,"deleted":"yes"}]}""",
            """{"schemaVersion":1,"records":[{"uid":"a","type":"FORMULA","startTime":1,"amountMl":"120"}]}""",
            """{"schemaVersion":1,"records":["oops"]}"""
        )
        for (input in badInputs) {
            try {
                SyncCodec.decode(input)
                fail("应当拒绝非法输入：$input")
            } catch (_: SyncFormatException) {
                // 预期
            }
        }
    }

    @Test
    fun codec_v2RoundTripsVaccinesAndRecords() {
        val records = listOf(rec("r1", 100))
        val vaccines = listOf(
            VaccineRecord(
                uid = "v1", doseKey = "DTaP#1", name = "百白破疫苗", doseLabel = "第1剂",
                dateEpochDay = 20_500L, status = VaccineStatus.DONE, place = "社区医院",
                batchNo = "B202601", reaction = "无", note = "备注 \"引号\"\n换行 💉",
                selfPaid = false, custom = false, updatedAt = 111L, deleted = false
            ),
            VaccineRecord(
                uid = "v2", doseKey = "custom:v2", name = "13价肺炎球菌疫苗", doseLabel = "第2剂",
                dateEpochDay = 20_520L, status = VaccineStatus.PLANNED, place = null,
                batchNo = null, reaction = "", note = null,
                selfPaid = true, custom = true, updatedAt = 222L, deleted = false
            ),
            vrec("v3", 333, deleted = true, placed = null)
        )
        val encoded = SyncCodec.encodeSnapshot(SyncSnapshot(records, vaccines), now = 999L)
        val json = JSONObject(encoded)
        assertEquals(2, json.getInt("schemaVersion"))
        assertEquals(1, json.getJSONArray("records").length())
        assertEquals(3, json.getJSONArray("vaccines").length())

        val decoded = SyncCodec.decodeSnapshot(encoded)
        assertEquals(2, decoded.schemaVersion)
        assertEquals(records, decoded.records)
        assertEquals(vaccines.sortedBy { it.uid }, decoded.vaccines)
        // 兼容旧 API：encode/decode 仍然可用，encode 会写出 v2 结构
        assertEquals(records, SyncCodec.decode(SyncCodec.encode(records)))
    }

    @Test
    fun codec_v1PayloadIsReadWithEmptyVaccines() {
        val v1 = """{"schemaVersion":1,"updatedAt":1,"records":[{"uid":"a","type":"FORMULA","startTime":1000,"amountMl":120,"updatedAt":100,"deleted":false}]}"""
        val snap = SyncCodec.decodeSnapshot(v1)
        assertEquals(1, snap.schemaVersion)
        assertEquals(listOf("a"), snap.records.map { it.uid })
        assertEquals(120, snap.records.single().amountMl)
        assertTrue(snap.vaccines.isEmpty())
        assertEquals(snap.records, SyncCodec.decode(v1))
    }

    @Test
    fun vaccineMerge_newestWins_tombstoneWinsTie_andIsOrderIndependent() {
        val a = vrec("v", 100, placed = "旧")
        val b = vrec("v", 200, placed = "新")
        assertEquals("新", VaccineMerge.merge(listOf(a), listOf(b)).single().place)
        assertEquals("新", VaccineMerge.merge(listOf(b), listOf(a)).single().place)

        val edit = vrec("t", 500, deleted = false)
        val dead = vrec("t", 500, deleted = true)
        assertTrue(VaccineMerge.merge(listOf(edit), listOf(dead)).single().deleted)
        assertTrue(VaccineMerge.merge(listOf(dead), listOf(edit)).single().deleted)

        val olderDead = vrec("x", 400, deleted = true)
        val newerEdit = vrec("x", 500, deleted = false, placed = "重新编辑")
        assertEquals("重新编辑", VaccineMerge.merge(listOf(newerEdit), listOf(olderDead)).single().place)
        assertFalse(VaccineMerge.merge(listOf(olderDead), listOf(newerEdit)).single().deleted)
    }

    // ------------------------------------------------------------------ 同步引擎

    @Test
    fun engine_remoteMissing_createsRemoteFromLocal() {
        val localStore = MemoryLocalStore(listOf(rec("a", 100)))
        val remote = FakeRemote()
        val result = SyncEngine(localStore, remote) { 5_000L }.run()

        assertTrue(result.uploaded)
        assertTrue(result.remoteExisted.not())
        assertEquals(1, result.uploadAttempts)
        assertEquals(0, result.localChanged)
        val remoteRecords = remote.decoded()
        assertEquals(listOf("a"), remoteRecords.map { it.uid })
        assertEquals(1, localStore.rows.size)
    }

    @Test
    fun engine_remoteNewer_pullsIntoLocalWithoutUpload() {
        val localStore = MemoryLocalStore(listOf(rec("a", 100, amountMl = 90)))
        val remote = FakeRemote(
            content = SyncCodec.encode(listOf(rec("a", 200, amountMl = 150), rec("b", 200))).toByteArray(),
            etag = "e1"
        )
        val result = SyncEngine(localStore, remote) { 5_000L }.run()

        assertFalse(result.uploaded)
        assertTrue(remote.uploadContents.isEmpty())
        assertEquals(2, result.localChanged) // 新增 b + 更新 a
        assertEquals(150, localStore.rows.getValue("a").amountMl)
        assertEquals(200L, localStore.rows.getValue("a").updatedAt)
        assertNotNull(localStore.rows["b"])
        assertEquals(2, result.activeRecordCount)
    }

    @Test
    fun engine_localNewerAndLocalOnlyRecords_uploadsUnionWithoutDroppingAnything() {
        val localStore = MemoryLocalStore(
            listOf(
                rec("shared", 500, amountMl = 180),
                rec("local-only", 600, amountMl = 60)
            )
        )
        val remote = FakeRemote(
            content = SyncCodec.encode(listOf(rec("shared", 300, amountMl = 90), rec("remote-only", 400))).toByteArray(),
            etag = "e1"
        )
        val result = SyncEngine(localStore, remote) { 5_000L }.run()

        assertTrue(result.uploaded)
        assertEquals(1, result.localChanged) // 仅新增 remote-only
        val merged = remote.decoded().associateBy { it.uid }
        assertEquals(setOf("shared", "local-only", "remote-only"), merged.keys)
        assertEquals(180, merged.getValue("shared").amountMl)
        assertEquals(500L, merged.getValue("shared").updatedAt)
        // 本机原有两条记录完全保留
        assertEquals(180, localStore.rows.getValue("shared").amountMl)
        assertNotNull(localStore.rows["local-only"])
        assertNotNull(localStore.rows["remote-only"])
    }

    @Test
    fun engine_remoteContentEqualsMergedUnion_skipsUpload() {
        val localStore = MemoryLocalStore(listOf(rec("a", 100), rec("b", 200, amountMl = 80)))
        val remote = FakeRemote(
            content = SyncCodec.encode(listOf(rec("b", 200, amountMl = 80), rec("a", 100))).toByteArray(),
            etag = "e1"
        )
        val result = SyncEngine(localStore, remote) { 5_000L }.run()

        assertFalse(result.uploaded)
        assertTrue(remote.uploadContents.isEmpty())
        assertEquals(0, result.localChanged)
    }

    @Test
    fun engine_emptyRemotePayload_neverDeletesLocalData() {
        val localStore = MemoryLocalStore(listOf(rec("a", 100), rec("b", 200)))
        val remote = FakeRemote(content = SyncCodec.encode(emptyList()).toByteArray(), etag = "e1")
        val result = SyncEngine(localStore, remote) { 5_000L }.run()

        assertTrue(result.uploaded)
        assertEquals(setOf("a", "b"), remote.decoded().map { it.uid }.toSet())
        assertEquals(setOf("a", "b"), localStore.rows.keys)
        assertEquals(2, result.activeRecordCount)
    }

    @Test
    fun engine_remoteMissingSomeLocalRecords_keepsAndReuploadsThem() {
        val localStore = MemoryLocalStore(listOf(rec("a", 100), rec("b", 200)))
        val remote = FakeRemote(content = SyncCodec.encode(listOf(rec("a", 100))).toByteArray(), etag = "e1")
        val result = SyncEngine(localStore, remote) { 5_000L }.run()

        assertTrue(result.uploaded)
        assertEquals(setOf("a", "b"), remote.decoded().map { it.uid }.toSet())
        assertEquals(setOf("a", "b"), localStore.rows.keys)
    }

    @Test
    fun engine_retriesOnConflictAndMergesConcurrentRemoteChanges() {
        val r0 = rec("r0", 100)
        val r1 = rec("r1", 300)
        val l1 = rec("l1", 400)
        val localStore = MemoryLocalStore(listOf(l1))
        val remote = FakeRemote(content = SyncCodec.encode(listOf(r0)).toByteArray(), etag = "e0")
        val hookCalls = AtomicInteger(0)
        remote.beforeUpload = {
            if (hookCalls.getAndIncrement() == 0) {
                // 模拟：本机拉取后、上传前，另一台设备抢先上传了 r1
                remote.content = SyncCodec.encode(listOf(r0, r1)).toByteArray()
                remote.etag = "e1"
            }
        }

        val result = SyncEngine(localStore, remote) { 5_000L }.run()

        assertTrue(result.uploaded)
        assertEquals(2, result.uploadAttempts)
        assertEquals(2, remote.fetchCount)
        assertEquals(2, remote.uploadContents.size)
        assertEquals(setOf("r0", "r1", "l1"), remote.decoded().map { it.uid }.toSet())
        assertEquals(setOf("r0", "r1", "l1"), localStore.rows.keys)
    }

    @Test
    fun engine_persistentConflict_failsRetryableAndKeepsLocalData() {
        val localStore = MemoryLocalStore(listOf(rec("a", 100)))
        val remote = FakeRemote(content = SyncCodec.encode(listOf(rec("b", 100))).toByteArray(), etag = "e0")
        // 每次上传前云端都被别的设备改掉，永远冲突
        remote.beforeUpload = { remote.etag = "e-${System.nanoTime()}" }

        try {
            SyncEngine(localStore, remote, maxConflictRetries = 2).run()
            fail("应当抛出冲突异常")
        } catch (e: SyncException) {
            assertEquals(SyncErrorKind.CONFLICT, e.kind)
            assertTrue(e.retryable)
        }
        assertEquals(3, remote.uploadContents.size)
        // 本机两边的有效记录都保留
        assertEquals(setOf("a", "b"), localStore.rows.keys)
    }

    @Test
    fun engine_corruptRemote_abortsWithoutUploadingOrTouchingData() {
        for (bad in listOf("not-json", """{"schemaVersion":99,"records":[]}""", "")) {
            val localStore = MemoryLocalStore(listOf(rec("a", 100)))
            val original = bad.toByteArray()
            val remote = FakeRemote(content = original.copyOf(), etag = "e1")

            try {
                SyncEngine(localStore, remote).run()
                fail("损坏的云端文件应中止同步：$bad")
            } catch (e: SyncException) {
                assertEquals(SyncErrorKind.FORMAT, e.kind)
                assertFalse(e.retryable)
            }
            assertTrue(remote.uploadContents.isEmpty())
            assertArrayEquals(original, remote.content)
            assertEquals(setOf("a"), localStore.rows.keys)
            assertEquals(rec("a", 100), localStore.rows.getValue("a"))
        }
    }

    @Test
    fun engine_networkFailureOnFetch_propagatesRetryableAndKeepsLocalData() {
        val localStore = MemoryLocalStore(listOf(rec("a", 100)))
        val remote = FakeRemote()
        remote.fetchFailure = SyncException(SyncErrorKind.NETWORK, "网络不可用", true)

        try {
            SyncEngine(localStore, remote).run()
            fail("断网应抛出网络异常")
        } catch (e: SyncException) {
            assertEquals(SyncErrorKind.NETWORK, e.kind)
            assertTrue(e.retryable)
        }
        assertTrue(remote.uploadContents.isEmpty())
        assertEquals(setOf("a"), localStore.rows.keys)
    }

    @Test
    fun engine_uploadFailure_keepsPulledLocalChangesForNextRetry() {
        val localStore = MemoryLocalStore(listOf(rec("a", 100)))
        val remote = FakeRemote(content = SyncCodec.encode(listOf(rec("b", 200))).toByteArray(), etag = "e1")
        remote.uploadFailure = SyncException(SyncErrorKind.NETWORK, "上传时断网", true)

        try {
            SyncEngine(localStore, remote).run()
            fail("上传失败应抛出异常")
        } catch (e: SyncException) {
            assertEquals(SyncErrorKind.NETWORK, e.kind)
            assertTrue(e.retryable)
        }
        // 已经拉取并合并的 b 保留在本机，a 也没有丢
        assertEquals(setOf("a", "b"), localStore.rows.keys)
        assertEquals(listOf("b"), remote.decoded().map { it.uid })
    }

    @Test
    fun engine_remoteTombstone_hidesLocalRecordButDoesNotPhysicallyDeleteRow() {
        val localStore = MemoryLocalStore(listOf(rec("a", 100)))
        val remote = FakeRemote(content = SyncCodec.encode(listOf(rec("a", 300, deleted = true))).toByteArray(), etag = "e1")

        val result = SyncEngine(localStore, remote) { 5_000L }.run()

        assertTrue(result.uploaded == false)
        assertEquals(0, result.activeRecordCount)
        assertEquals(1, result.totalRecordCount)
        assertEquals(1, localStore.rows.size)
        assertTrue(localStore.rows.getValue("a").deleted)
        assertTrue(remote.uploadContents.isEmpty())
    }

    @Test
    fun engine_newerLocalEditResurrectsRecordAfterOlderTombstone() {
        val localStore = MemoryLocalStore(listOf(rec("a", 500, deleted = false, amountMl = 90)))
        val remote = FakeRemote(content = SyncCodec.encode(listOf(rec("a", 400, deleted = true))).toByteArray(), etag = "e1")

        val result = SyncEngine(localStore, remote) { 5_000L }.run()

        assertTrue(result.uploaded)
        val remoteRecord = remote.decoded().single()
        assertFalse(remoteRecord.deleted)
        assertEquals(90, remoteRecord.amountMl)
        assertEquals(500L, remoteRecord.updatedAt)
        assertFalse(localStore.rows.getValue("a").deleted)
    }

    @Test
    fun engine_sameContentNewerTimestamp_propagatesTimestampWithoutUpload() {
        val localStore = MemoryLocalStore(listOf(rec("a", 100, amountMl = 120)))
        val remote = FakeRemote(content = SyncCodec.encode(listOf(rec("a", 200, amountMl = 120))).toByteArray(), etag = "e1")

        val result = SyncEngine(localStore, remote) { 5_000L }.run()

        assertFalse(result.uploaded)
        assertEquals(1, result.localChanged)
        assertEquals(200L, localStore.rows.getValue("a").updatedAt)
        assertTrue(remote.uploadContents.isEmpty())
    }

    @Test
    fun engine_secondSyncAfterRemoteOlderData_isIdempotent() {
        val localStore = MemoryLocalStore(listOf(rec("a", 500, amountMl = 180)))
        val remote = FakeRemote(content = SyncCodec.encode(listOf(rec("a", 300, amountMl = 90), rec("b", 400))).toByteArray(), etag = "e1")
        val engine = SyncEngine(localStore, remote) { 5_000L }

        val first = engine.run()
        val second = engine.run()

        assertTrue(first.uploaded)
        assertFalse(second.uploaded)
        assertTrue(remote.uploadContents.size == 1)
        assertEquals(180, remote.decoded().first { it.uid == "a" }.amountMl)
        assertEquals(setOf("a", "b"), localStore.rows.keys)
    }

    @Test
    fun twoDevicesSyncThroughSharedRemote_convergeWithoutLosingEitherSide() {
        // 设备 1 先上传，设备 2 离线新增后同步，设备 1 再同步，两边最终一致
        val remote = FakeRemote()
        val clock = longArrayOf(1_000L)
        val device1 = MemoryLocalStore(listOf(rec("a", 100, amountMl = 120)))
        val device2 = MemoryLocalStore(listOf(rec("b", 200, amountMl = 90)))

        SyncEngine(device1, remote) { clock[0] }.run()
        val r2 = SyncEngine(device2, remote) { clock[0] }.run()
        assertTrue(r2.uploaded)
        val r1Again = SyncEngine(device1, remote) { clock[0] }.run()
        assertFalse(r1Again.uploaded)

        assertEquals(setOf("a", "b"), device1.rows.keys)
        assertEquals(setOf("a", "b"), device2.rows.keys)
        assertEquals(setOf("a", "b"), remote.decoded().map { it.uid }.toSet())
    }

    @Test
    fun engine_syncsVaccinesBothWays_withNewestWinsAndTombstones() {
        val localStore = MemoryLocalStore(
            initial = listOf(rec("r1", 100)),
            initialVaccines = listOf(
                vrec("v-shared", 500, placed = "本机新门诊"),
                vrec("v-local-only", 100)
            )
        )
        val remoteSnap = SyncSnapshot(
            records = listOf(rec("r1", 100)),
            vaccines = listOf(
                vrec("v-shared", 300, placed = "云端旧门诊"),
                vrec("v-remote-only", 400, doseKey = "HepB#1", name = "乙肝疫苗", doseLabel = "第1剂"),
                vrec("v-remote-deleted", 400, deleted = true)
            )
        )
        val remote = FakeRemote(content = SyncCodec.encodeSnapshot(remoteSnap).toByteArray(), etag = "e1")
        val result = SyncEngine(localStore, remote) { 5_000L }.run()

        assertTrue(result.uploaded)
        // 本机新增了 remote-only 与 remote-deleted 两行；v-shared 本机更新，胜出
        assertEquals(2, result.localChanged)
        assertEquals(3, result.activeVaccineCount)
        assertEquals(4, result.totalVaccineCount)

        val mergedRemote = remote.decodedSnapshot()
        assertEquals(2, mergedRemote.schemaVersion)
        assertEquals(
            setOf("v-shared", "v-local-only", "v-remote-only", "v-remote-deleted"),
            mergedRemote.vaccines.map { it.uid }.toSet()
        )
        val shared = mergedRemote.vaccines.first { it.uid == "v-shared" }
        assertEquals("本机新门诊", shared.place)
        assertEquals(500L, shared.updatedAt)

        // 本机记录一行不丢（含 tombstone），且 id/内容正确
        assertEquals(setOf("r1"), localStore.rows.keys)
        assertEquals(
            setOf("v-shared", "v-local-only", "v-remote-only", "v-remote-deleted"),
            localStore.vaccineRows.keys
        )
        assertTrue(localStore.vaccineRows.getValue("v-remote-deleted").deleted)
        assertEquals("本机新门诊", localStore.vaccineRows.getValue("v-shared").place)
        assertEquals("乙肝疫苗", localStore.vaccineRows.getValue("v-remote-only").name)
    }

    @Test
    fun engine_secondSyncWithSameVaccines_isIdempotent() {
        val localStore = MemoryLocalStore(
            initial = listOf(rec("r1", 100)),
            initialVaccines = listOf(vrec("v1", 100))
        )
        val remote = FakeRemote()
        val engine = SyncEngine(localStore, remote) { 5_000L }

        val first = engine.run()
        val second = engine.run()

        assertTrue(first.uploaded)
        assertFalse(second.uploaded)
        assertEquals(1, remote.uploadContents.size)
        assertEquals(1, second.activeVaccineCount)
        assertEquals(1, second.totalVaccineCount)
        assertEquals(listOf("v1"), remote.decodedSnapshot().vaccines.map { it.uid })
    }

    @Test
    fun engine_v1Remote_isUpgradedToV2WithLocalAndRemoteVaccines() {
        val v1 = """{"schemaVersion":1,"updatedAt":1,"records":[{"uid":"a","type":"FORMULA","startTime":1000,"amountMl":120,"updatedAt":100,"deleted":false}]}"""
        val localStore = MemoryLocalStore(initialVaccines = listOf(vrec("v1", 200)))
        val remote = FakeRemote(content = v1.toByteArray(), etag = "e1")
        val engine = SyncEngine(localStore, remote) { 5_000L }

        val first = engine.run()
        assertTrue(first.uploaded)
        assertEquals(1, first.localChanged) // 拉取 v1 中的日常记录 a
        val uploaded = remote.decodedSnapshot()
        assertEquals(2, uploaded.schemaVersion)
        assertEquals(listOf("a"), uploaded.records.map { it.uid })
        assertEquals(listOf("v1"), uploaded.vaccines.map { it.uid })
        assertEquals(setOf("a"), localStore.rows.keys)
        assertEquals(setOf("v1"), localStore.vaccineRows.keys)

        // 升级为 v2 后再次同步不再重复上传
        val second = engine.run()
        assertFalse(second.uploaded)
        assertEquals(1, remote.uploadContents.size)
    }

    @Test
    fun engine_remoteTombstoneForVaccine_softDeletesLocallyWithoutRemovingRow() {
        val localStore = MemoryLocalStore(
            initialVaccines = listOf(vrec("v1", 100, deleted = false))
        )
        val remote = FakeRemote(
            content = SyncCodec.encodeSnapshot(
                SyncSnapshot(vaccines = listOf(vrec("v1", 300, deleted = true)))
            ).toByteArray(),
            etag = "e1"
        )
        val result = SyncEngine(localStore, remote) { 5_000L }.run()

        assertFalse(result.uploaded)
        assertEquals(0, result.activeVaccineCount)
        assertEquals(1, result.totalVaccineCount)
        assertEquals(1, localStore.vaccineRows.size)
        assertTrue(localStore.vaccineRows.getValue("v1").deleted)
        assertEquals(300L, localStore.vaccineRows.getValue("v1").updatedAt)
    }

    // ------------------------------------------------------------------ WebDAV 客户端

    /** 极简本地 HTTP/1.1 测试服务器（避免依赖 JDK 内置 HttpServer 模块）。 */
    private class TestHttpServer(private val handler: (TestRequest) -> TestResponse) : AutoCloseable {
        private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val port: Int get() = server.localPort

        private val thread = Thread {
            while (!server.isClosed) {
                val socket = try {
                    server.accept()
                } catch (_: Exception) {
                    break
                }
                socket.use { s ->
                    try {
                        handle(s)
                    } catch (_: Exception) {
                        // 测试连接异常直接结束该连接。
                    }
                }
            }
        }.apply {
            isDaemon = true
            start()
        }

        private fun handle(socket: Socket) {
            val input = BufferedInputStream(socket.getInputStream())
            val requestLine = readLine(input) ?: return
            val parts = requestLine.split(" ")
            val method = parts[0]
            val path = parts.getOrElse(1) { "/" }
            val headers = LinkedHashMap<String, String>()
            while (true) {
                val line = readLine(input) ?: return
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx > 0) headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
            }
            val length = headers["content-length"]?.toIntOrNull() ?: 0
            val body = ByteArray(length)
            var read = 0
            while (read < length) {
                val n = input.read(body, read, length - read)
                if (n < 0) break
                read += n
            }
            val response = handler(TestRequest(method, path, headers, body.copyOf(read)))
            val send = response.body ?: ByteArray(0)
            val reason = when (response.code) {
                200 -> "OK"
                201 -> "Created"
                204 -> "No Content"
                400 -> "Bad Request"
                401 -> "Unauthorized"
                403 -> "Forbidden"
                404 -> "Not Found"
                405 -> "Method Not Allowed"
                409 -> "Conflict"
                412 -> "Precondition Failed"
                423 -> "Locked"
                429 -> "Too Many Requests"
                500 -> "Internal Server Error"
                501 -> "Not Implemented"
                503 -> "Service Unavailable"
                507 -> "Insufficient Storage"
                else -> "Status"
            }
            val head = StringBuilder("HTTP/1.1 ${response.code} $reason\r\n")
            response.headers.forEach { (k, v) -> head.append("$k: $v\r\n") }
            head.append("Content-Length: ${send.size}\r\n")
            head.append("Connection: close\r\n\r\n")
            val out = socket.getOutputStream()
            out.write(head.toString().toByteArray(Charsets.ISO_8859_1))
            if (send.isNotEmpty()) out.write(send)
            out.flush()
        }

        private fun readLine(input: BufferedInputStream): String? {
            val buf = ByteArrayOutputStream()
            while (true) {
                val c = input.read()
                if (c < 0) return if (buf.size() == 0) null else buf.toString("ISO-8859-1")
                if (c == '\n'.code) {
                    val s = buf.toString("ISO-8859-1")
                    return if (s.endsWith("\r")) s.dropLast(1) else s
                }
                buf.write(c)
            }
        }

        override fun close() {
            try {
                server.close()
            } catch (_: Exception) {
            }
        }
    }

    private data class TestRequest(
        val method: String,
        val path: String,
        val headers: Map<String, String>,
        val body: ByteArray
    )

    private data class TestResponse(
        val code: Int,
        val body: ByteArray? = null,
        val headers: Map<String, String> = emptyMap()
    )

    private fun withServer(handler: (TestRequest) -> TestResponse, block: (baseUrl: String) -> Unit) {
        TestHttpServer(handler).use { server ->
            block("http://127.0.0.1:${server.port}/dav/")
        }
    }

    private fun String.bytes(): ByteArray = toByteArray(Charsets.UTF_8)

    @Test
    fun webDavClient_getReturnsContentAndEtag() {
        var seenAuth: String? = null
        var seenMethod: String? = null
        var seenPath: String? = null
        withServer({ req ->
            seenAuth = req.headers["authorization"]
            seenMethod = req.method
            seenPath = req.path
            TestResponse(200, "{\"ok\":true}".bytes(), mapOf("ETag" to "\"v1\""))
        }) { baseUrl ->
            val client = WebDavClient(baseUrl, "me@example.com", "app-password")
            val file = client.fetch()
            assertNotNull(file)
            assertEquals("{\"ok\":true}", String(file!!.content, Charsets.UTF_8))
            assertEquals("\"v1\"", file.etag)
            val expectedAuth = "Basic " + Base64.getEncoder()
                .encodeToString("me@example.com:app-password".toByteArray(Charsets.UTF_8))
            assertEquals(expectedAuth, seenAuth)
            assertEquals("GET", seenMethod)
            assertEquals("/dav/babycare/babycare-sync.json", seenPath)
            assertTrue(client.fileUrl.endsWith("/dav/babycare/babycare-sync.json"))
            assertEquals("http://127.0.0.1:${java.net.URI(baseUrl).port}/dav/babycare/", client.folderUrl)
        }
    }

    @Test
    fun webDavClient_get404MeansRemoteMissing() {
        withServer({ TestResponse(404) }) { baseUrl ->
            val client = WebDavClient(baseUrl, "u", "p")
            assertNull(client.fetch())
        }
    }

    @Test
    fun webDavClient_get409ForMissingParent_alsoMeansRemoteMissing() {
        // 坚果云：同步目录 babycare 还不存在时 GET 文件返回 409（AncestorsNotFound），不是错误也不是多设备冲突
        val xml = "<?xml version=\"1.0\"?><d:error xmlns:d=\"DAV:\" xmlns:s=\"http://sabredav.org/ns\">" +
            "<s:exception>Sabre\\DAV\\Exception\\Conflict</s:exception>" +
            "<s:message>babysync.json is not available, parent folder does not exist</s:message></d:error>"
        withServer({ req ->
            assertEquals("GET", req.method)
            TestResponse(409, xml.bytes())
        }) { baseUrl ->
            val client = WebDavClient(baseUrl, "u", "p")
            assertNull(client.fetch())
        }
    }

    @Test
    fun webDavClient_mkcol201CreatesFolderThenPutSucceeds() {
        var folderExists = false
        var mkcolCount = 0
        var putCount = 0
        withServer({ req ->
            when (req.method) {
                "MKCOL" -> {
                    mkcolCount++
                    if (folderExists) {
                        TestResponse(405)
                    } else {
                        folderExists = true
                        TestResponse(201)
                    }
                }
                "PUT" -> {
                    putCount++
                    if (!folderExists) {
                        // 父目录不存在时 WebDAV 规范要求 PUT 返回 409（坚果云真机行为）
                        TestResponse(409, "<d:error><s:message>AncestorsNotFound</s:message></d:error>".bytes())
                    } else {
                        TestResponse(201, null, mapOf("ETag" to "\"v9\""))
                    }
                }
                else -> TestResponse(500)
            }
        }) { baseUrl ->
            val client = WebDavClient(baseUrl, "u", "p")
            // 首次上传前 MKCOL 建成目录后一次 PUT 成功
            assertEquals("\"v9\"", client.upload("a".bytes(), etag = null, ifMissing = true))
            assertEquals(1, mkcolCount)
            assertEquals(1, putCount)
        }
    }

    @Test
    fun webDavClient_put409AfterCachedFolder_recreatesFolderAndRetriesOnce() {
        // 第一次 MKCOL 报告就绪（缓存），但实际 PUT 时目录不存在（被别的程序删了）→ 409 → 重新 MKCOL → 重试成功
        var mkcolCount = 0
        var putCount = 0
        var folderActuallyExists = false
        withServer({ req ->
            when (req.method) {
                "MKCOL" -> {
                    mkcolCount++
                    if (mkcolCount == 1) {
                        // 让首次缓存“就绪”，但服务器上其实没有建出来
                        TestResponse(201)
                    } else {
                        folderActuallyExists = true
                        TestResponse(201)
                    }
                }
                "PUT" -> {
                    putCount++
                    if (!folderActuallyExists) {
                        TestResponse(409, "<d:error><s:message>AncestorsNotFound</s:message></d:error>".bytes())
                    } else {
                        TestResponse(201, null, mapOf("ETag" to "\"v10\""))
                    }
                }
                else -> TestResponse(500)
            }
        }) { baseUrl ->
            val client = WebDavClient(baseUrl, "u", "p")
            assertEquals("\"v10\"", client.upload("a".bytes(), etag = null, ifMissing = true))
            assertEquals(2, mkcolCount)
            assertEquals(2, putCount)
        }
    }

    @Test
    fun webDavClient_mkcol409ForExistingFolder_confirmsWithPropfind() {
        // 部分坚果云版本对已存在目录重复 MKCOL 返回 409；通过 PROPFIND 确认后视为就绪，不误报冲突
        val methods = ArrayList<String>()
        withServer({ req ->
            methods.add(req.method)
            when (req.method) {
                "MKCOL" -> TestResponse(409, "<d:error><s:message>Conflict</s:message></d:error>".bytes())
                "PROPFIND" -> TestResponse(207, "<d:multistatus xmlns:d=\"DAV:\"/>".bytes())
                "PUT" -> TestResponse(201, null, mapOf("ETag" to "\"v11\""))
                else -> TestResponse(500)
            }
        }) { baseUrl ->
            val client = WebDavClient(baseUrl, "u", "p")
            assertEquals("\"v11\"", client.upload("a".bytes(), etag = null, ifMissing = true))
            assertEquals(listOf("MKCOL", "PROPFIND", "PUT"), methods)
        }
    }

    @Test
    fun webDavClient_persistent409_isFriendlyDirectoryErrorNotMultiDeviceConflict() {
        var mkcolCount = 0
        var putCount = 0
        withServer({ req ->
            when (req.method) {
                "MKCOL" -> {
                    mkcolCount++
                    TestResponse(409, "<d:error><s:message>Conflict</s:message></d:error>".bytes())
                }
                "PROPFIND" -> TestResponse(404)
                "PUT" -> {
                    putCount++
                    TestResponse(409, "<d:error><s:message>AncestorsNotFound</s:message></d:error>".bytes())
                }
                else -> TestResponse(500)
            }
        }) { baseUrl ->
            val client = WebDavClient(baseUrl, "u", "p")
            try {
                client.upload("a".bytes(), etag = null, ifMissing = true)
                fail("目录持续不存在、PUT 持续 409 时应失败")
            } catch (e: SyncException) {
                assertEquals(SyncErrorKind.SERVER, e.kind)
                assertTrue(e.retryable)
                assertTrue(e.userMessage.contains("HTTP 409"))
                assertTrue(e.userMessage.contains("目录"))
                assertFalse(e.userMessage.contains("其他设备"))
                assertFalse(e.userMessage.contains("<d:error"))
            }
            assertEquals(2, mkcolCount)
            assertEquals(2, putCount)
        }
    }

    @Test
    fun engine_firstSyncToEmptyNutstoreLikeServer_get409ThenMkcolThenUpload() {
        // 复现真机报告：单设备、坚果云空账号、云端没有 babycare 目录。
        // 第一次 GET 文件返回 409（父目录不存在），应视为云端为空 → MKCOL 建目录 → PUT 成功；第二次同步不再上传。
        var folderExists = false
        var stored: ByteArray? = null
        var etag = "\"e1\""
        val log = ArrayList<String>()
        withServer({ req ->
            log.add("${req.method} ${req.path}")
            when (req.method) {
                "GET" -> when {
                    !folderExists -> TestResponse(
                        409,
                        "<d:error><s:message>parent folder does not exist</s:message></d:error>".bytes()
                    )
                    stored == null -> TestResponse(404)
                    else -> TestResponse(200, stored, mapOf("ETag" to etag))
                }
                "MKCOL" -> if (folderExists) {
                    TestResponse(409, "<d:error><s:message>Conflict</s:message></d:error>".bytes())
                } else {
                    folderExists = true
                    TestResponse(201)
                }
                "PROPFIND" -> if (folderExists) TestResponse(207, "<d:multistatus/>".bytes()) else TestResponse(409)
                "PUT" -> if (!folderExists) {
                    TestResponse(409, "<d:error><s:message>AncestorsNotFound</s:message></d:error>".bytes())
                } else {
                    stored = req.body
                    etag = "\"e2\""
                    TestResponse(201, null, mapOf("ETag" to etag))
                }
                else -> TestResponse(500)
            }
        }) { baseUrl ->
            val localStore = MemoryLocalStore(
                initial = listOf(rec("r1", 100)),
                initialVaccines = listOf(vrec("v1", 100))
            )
            val client = WebDavClient(baseUrl, "676785603@qq.com", "app-password")
            val engine = SyncEngine(localStore, client) { 5_000L }

            val first = engine.run()
            assertTrue("首次同步应当建目录并上传成功", first.uploaded)
            assertTrue(folderExists)
            assertNotNull(stored)
            val uploaded = SyncCodec.decodeSnapshot(String(stored!!, Charsets.UTF_8))
            assertEquals(listOf("r1"), uploaded.records.map { it.uid })
            assertEquals(listOf("v1"), uploaded.vaccines.map { it.uid })

            val second = engine.run()
            assertFalse("第二次同步内容一致，不应重复上传", second.uploaded)
            assertEquals(1, log.count { it == "PUT /dav/babycare/babycare-sync.json" })
            assertEquals(1, log.count { it == "MKCOL /dav/babycare/" })
        }
    }

    @Test
    fun webDavClient_uploadCreatesFolderWithMkcol_andTreats405AsAlreadyExists() {
        val mkcolPaths = ArrayList<String>()
        val putPaths = ArrayList<String>()
        withServer({ req ->
            when (req.method) {
                "MKCOL" -> {
                    mkcolPaths.add(req.path)
                    TestResponse(405)
                }
                "PUT" -> {
                    putPaths.add(req.path)
                    TestResponse(201, null, mapOf("ETag" to "\"v1\""))
                }
                else -> TestResponse(500)
            }
        }) { baseUrl ->
            val client = WebDavClient(baseUrl, "u", "p")
            assertEquals("\"v1\"", client.upload("a".bytes(), etag = null, ifMissing = true))
            // 目录已就绪结果会缓存：第二次上传不再重复 MKCOL
            assertEquals("\"v1\"", client.upload("b".bytes(), etag = "\"v1\"", ifMissing = false))
            assertEquals(listOf("/dav/babycare/"), mkcolPaths)
            assertEquals(listOf("/dav/babycare/babycare-sync.json", "/dav/babycare/babycare-sync.json"), putPaths)
        }
    }

    @Test
    fun webDavClient_mkcol2xxMarksFolderReady() {
        val methods = ArrayList<String>()
        withServer({ req ->
            methods.add("${req.method} ${req.path}")
            when (req.method) {
                "MKCOL" -> TestResponse(201)
                "PUT" -> TestResponse(201, null, mapOf("ETag" to "\"v1\""))
                else -> TestResponse(500)
            }
        }) { baseUrl ->
            val client = WebDavClient(baseUrl, "u", "p")
            client.upload("a".bytes(), etag = null, ifMissing = true)
            assertEquals(
                listOf("MKCOL /dav/babycare/", "PUT /dav/babycare/babycare-sync.json"),
                methods
            )
        }
    }

    @Test
    fun webDavClient_put404_recreatesFolderAndRetriesOnce() {
        var mkcolCount = 0
        var putCount = 0
        withServer({ req ->
            when (req.method) {
                "MKCOL" -> {
                    mkcolCount++
                    TestResponse(201)
                }
                "PUT" -> {
                    putCount++
                    if (putCount == 1) {
                        TestResponse(404, "<d:error><s:message>not found</s:message></d:error>".bytes())
                    } else {
                        TestResponse(201, null, mapOf("ETag" to "\"v2\""))
                    }
                }
                else -> TestResponse(500)
            }
        }) { baseUrl ->
            val client = WebDavClient(baseUrl, "u", "p")
            val etag = client.upload("a".bytes(), etag = null, ifMissing = true)
            assertEquals("\"v2\"", etag)
            assertEquals(2, mkcolCount)
            assertEquals(2, putCount)
        }
    }

    @Test
    fun webDavClient_persistent404_isReportedAsFriendlyDirectoryError() {
        var mkcolCount = 0
        var putCount = 0
        withServer({ req ->
            when (req.method) {
                "MKCOL" -> {
                    mkcolCount++
                    TestResponse(201)
                }
                "PUT" -> {
                    putCount++
                    TestResponse(
                        404,
                        "<?xml version=\"1.0\"?><d:error xmlns:d=\"DAV:\" xmlns:s=\"http://sabredav.org/ns\"><s:exception>Sabre\\DAV\\Exception\\NotFound</s:exception><s:message>File with name babycare-sync.json could not be located</s:message></d:error>".bytes()
                    )
                }
                else -> TestResponse(500)
            }
        }) { baseUrl ->
            val client = WebDavClient(baseUrl, "u", "p")
            try {
                client.upload("a".bytes(), etag = null, ifMissing = true)
                fail("目录不存在且重试仍 404 时应失败")
            } catch (e: SyncException) {
                assertEquals(SyncErrorKind.SERVER, e.kind)
                assertTrue(e.retryable)
                assertTrue(e.userMessage.contains("HTTP 404"))
                assertTrue(e.userMessage.contains("目录"))
                assertFalse(e.userMessage.contains("<?xml"))
                assertFalse(e.userMessage.contains("<d:error"))
                assertFalse(e.userMessage.contains("s:exception"))
            }
            assertEquals(2, mkcolCount)
            assertEquals(2, putCount)
        }
    }

    @Test
    fun webDavClient_xmlErrorBody_isParsedIntoReadableMessage() {
        val xml = "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
            "<d:error xmlns:d=\"DAV:\" xmlns:s=\"http://sabredav.org/ns\">" +
            "<s:exception>Sabre\\DAV\\Exception\\BadRequest</s:exception>" +
            "<s:message>Invalid &lt;sync&gt; request &amp; retry later</s:message>" +
            "</d:error>"
        withServer({ TestResponse(400, xml.bytes()) }) { baseUrl ->
            val client = WebDavClient(baseUrl, "u", "p")
            try {
                client.fetch()
                fail("HTTP 400 应抛出异常")
            } catch (e: SyncException) {
                assertEquals(SyncErrorKind.SERVER, e.kind)
                assertTrue(e.userMessage.contains("HTTP 400"))
                assertTrue(e.userMessage.contains("Invalid <sync> request & retry later"))
                assertFalse(e.userMessage.contains("<d:error"))
                assertFalse(e.userMessage.contains("<?xml"))
            }
        }
    }

    @Test
    fun webDavClient_mkcol401_isAuthFailureWithoutLeakingXml() {
        withServer({ req ->
            if (req.method == "MKCOL") {
                TestResponse(401, "<d:error><s:message>Invalid credentials</s:message></d:error>".bytes())
            } else {
                TestResponse(201)
            }
        }) { baseUrl ->
            val client = WebDavClient(baseUrl, "u", "p")
            try {
                client.upload("a".bytes(), etag = null, ifMissing = true)
                fail("MKCOL 401 应抛出认证错误")
            } catch (e: SyncException) {
                assertEquals(SyncErrorKind.AUTH, e.kind)
                assertFalse(e.retryable)
                assertTrue(e.userMessage.contains("HTTP 401"))
                assertFalse(e.userMessage.contains("<"))
            }
        }
    }

    @Test
    fun webDavClient_putSendsConditionalHeadersAndReturnsNewEtag() {
        val seen = HashMap<String, String>()
        var body = ByteArray(0)
        var lastRequestMapping = ""
        withServer({ req ->
            seen["ifMatch"] = req.headers["if-match"] ?: ""
            seen["ifNoneMatch"] = req.headers["if-none-match"] ?: ""
            seen["contentType"] = req.headers["content-type"] ?: ""
            seen["method"] = req.method
            body = req.body
            lastRequestMapping = "${req.method}:${req.headers["if-match"] ?: "-"}:${req.headers["if-none-match"] ?: "-"}"
            TestResponse(201, null, mapOf("ETag" to "\"v2\""))
        }) { baseUrl ->
            val client = WebDavClient(baseUrl, "u", "p")

            val newEtag = client.upload("hello".bytes(), etag = "\"v1\"", ifMissing = false)
            assertEquals("\"v2\"", newEtag)
            assertEquals("PUT", seen["method"])
            assertEquals("\"v1\"", seen["ifMatch"])
            assertEquals("", seen["ifNoneMatch"])
            assertTrue(seen["contentType"]!!.startsWith("application/json"))
            assertArrayEquals("hello".bytes(), body)

            client.upload("created".bytes(), etag = null, ifMissing = true)
            assertEquals("PUT:-:*", lastRequestMapping)
        }
    }

    @Test
    fun webDavClient_putWithoutEtagAndNotMissing_isUnconditional() {
        var seen = ""
        withServer({ req ->
            seen = "${req.method}:${req.headers["if-match"] ?: "-"}:${req.headers["if-none-match"] ?: "-"}"
            TestResponse(204)
        }) { baseUrl ->
            val client = WebDavClient(baseUrl, "u", "p")
            assertNull(client.upload("x".bytes(), etag = null, ifMissing = false))
            assertEquals("PUT:-:-", seen)
        }
    }

    @Test
    fun webDavClient_weakEtagIsNotUsedForIfMatch() {
        var seen = ""
        withServer({ req ->
            seen = "${req.headers["if-match"] ?: "-"}:${req.headers["if-none-match"] ?: "-"}"
            req.body
            TestResponse(200, null, mapOf("ETag" to "W/\"v2\""))
        }) { baseUrl ->
            val client = WebDavClient(baseUrl, "u", "p")
            val etag = client.upload("x".bytes(), etag = "W/\"v1\"", ifMissing = false)
            assertEquals("W/\"v2\"", etag)
            assertEquals("-:-", seen)
        }
    }

    @Test
    fun webDavClient_fallsBackToUnconditionalPutWhenConditionalHeaderRejected() {
        val requests = ArrayList<String>()
        withServer({ req ->
            if (req.method == "MKCOL") {
                TestResponse(201)
            } else {
                val ifMatch = req.headers["if-match"]
                requests.add("${req.method}:${ifMatch ?: "-"}:${String(req.body, Charsets.UTF_8)}")
                if (ifMatch != null) {
                    TestResponse(400, "bad conditional header".bytes())
                } else {
                    TestResponse(201, null, mapOf("ETag" to "\"fallback\""))
                }
            }
        }) { baseUrl ->
            val client = WebDavClient(baseUrl, "u", "p")
            val etag = client.upload("payload".bytes(), etag = "\"v1\"", ifMissing = false)
            assertEquals("\"fallback\"", etag)
            assertEquals(listOf("PUT:\"v1\":payload", "PUT:-:payload"), requests)
        }
    }

    @Test
    fun webDavClient_mapsHttpErrorsToUserFacingKinds() {
        val cases = listOf(
            401 to SyncErrorKind.AUTH,
            403 to SyncErrorKind.AUTH,
            // 409 单独覆盖：GET 返回 409 表示父目录不存在（视为云端为空），PUT 持续 409 见 persistent409 测试
            412 to SyncErrorKind.CONFLICT,
            423 to SyncErrorKind.CONFLICT,
            429 to SyncErrorKind.RATE_LIMIT,
            500 to SyncErrorKind.SERVER,
            503 to SyncErrorKind.SERVER,
            507 to SyncErrorKind.STORAGE
        )
        for ((code, kind) in cases) {
            withServer({ TestResponse(code, "err".bytes()) }) { baseUrl ->
                val client = WebDavClient(baseUrl, "u", "p")
                try {
                    client.fetch()
                    fail("HTTP $code 应抛出异常")
                } catch (e: SyncException) {
                    assertEquals("HTTP $code", kind, e.kind)
                    assertTrue(e.userMessage.contains("HTTP $code"))
                    assertEquals(
                        "HTTP $code 的 retryable 不正确",
                        code == 409 || code == 412 || code == 423 || code == 429 || (code in 500..599 && code != 507),
                        e.retryable
                    )
                }
                // 写请求同样映射
                try {
                    client.upload("data".bytes(), etag = null, ifMissing = false)
                    fail("PUT HTTP $code 应抛出异常")
                } catch (e: SyncException) {
                    assertEquals(kind, e.kind)
                }
            }
        }
    }

    @Test
    fun webDavClient_connectionFailure_isRetryableNetworkError() {
        // 找一个当前没有监听的本地端口
        val port = ServerSocket(0).use { it.localPort }
        val client = WebDavClient(
            baseUrl = "http://127.0.0.1:$port/dav/",
            username = "u",
            password = "p",
            connectTimeoutMs = 2_000,
            readTimeoutMs = 2_000
        )
        try {
            client.fetch()
            fail("连接失败应抛出网络异常")
        } catch (e: SyncException) {
            assertEquals(SyncErrorKind.NETWORK, e.kind)
            assertTrue(e.retryable)
            assertTrue(e.userMessage.contains("本机"))
        }
    }

    // ------------------------------------------------------------------ 清除确认密码 / 四个手动操作

    @Test
    fun cloudClearPassword_defaultsTo0000AndAcceptsOnlyExactlyFourDigits() {
        assertEquals("0000", CloudClearPasswordPolicy.DEFAULT)
        assertEquals("0000", CloudClearPasswordPolicy.effective(null))
        assertEquals("0000", CloudClearPasswordPolicy.effective(""))
        assertEquals("0000", CloudClearPasswordPolicy.effective("12345"))
        assertEquals("0000", CloudClearPasswordPolicy.effective("12a4"))
        assertEquals("0000", CloudClearPasswordPolicy.effective(" 0000"))
        assertEquals("2580", CloudClearPasswordPolicy.effective("2580"))

        assertTrue(CloudClearPasswordPolicy.isValid("0000"))
        assertTrue(CloudClearPasswordPolicy.isValid("9876"))
        assertFalse(CloudClearPasswordPolicy.isValid("000"))
        assertFalse(CloudClearPasswordPolicy.isValid("00000"))
        assertFalse(CloudClearPasswordPolicy.isValid("00a0"))

        assertTrue(CloudClearPasswordPolicy.matches(null, "0000"))
        assertFalse(CloudClearPasswordPolicy.matches(null, "1234"))
        assertTrue(CloudClearPasswordPolicy.matches("2580", "2580"))
        assertFalse(CloudClearPasswordPolicy.matches("2580", "0000"))
        assertFalse(CloudClearPasswordPolicy.matches("bad", "bad"))
        assertTrue(CloudClearPasswordPolicy.matches("bad", "0000"))
    }

    @Test
    fun webDavClient_deleteFile_returnsTrueOn2xx_andFalseOn404Or409() {
        var seenMethod: String? = null
        var seenPath: String? = null
        var seenAuth: String? = null
        withServer({ req ->
            seenMethod = req.method
            seenPath = req.path
            seenAuth = req.headers["authorization"]
            TestResponse(204)
        }) { baseUrl ->
            val client = WebDavClient(baseUrl = baseUrl, username = "u", password = "p")
            assertTrue(client.deleteFile())
        }
        assertEquals("DELETE", seenMethod)
        assertEquals("/dav/babycare/babycare-sync.json", seenPath)
        assertEquals("Basic " + Base64.getEncoder().encodeToString("u:p".toByteArray()), seenAuth)

        withServer({ TestResponse(404) }) { baseUrl ->
            assertFalse(WebDavClient(baseUrl = baseUrl, username = "u", password = "p").deleteFile())
        }
        // 坚果云在父目录不存在时对文件请求返回 409（AncestorsNotFound）：云端本来就没有同步文件。
        withServer({ TestResponse(409) }) { baseUrl ->
            assertFalse(WebDavClient(baseUrl = baseUrl, username = "u", password = "p").deleteFile())
        }
    }

    @Test
    fun webDavClient_deleteFile_mapsErrorsAndNeverReportsFalseSuccess() {
        withServer({ TestResponse(401) }) { baseUrl ->
            try {
                WebDavClient(baseUrl = baseUrl, username = "u", password = "p").deleteFile()
                fail("401 应抛出认证错误")
            } catch (e: SyncException) {
                assertEquals(SyncErrorKind.AUTH, e.kind)
                assertFalse(e.retryable)
            }
        }
        withServer({ TestResponse(500) }) { baseUrl ->
            try {
                WebDavClient(baseUrl = baseUrl, username = "u", password = "p").deleteFile()
                fail("500 应抛出服务端错误")
            } catch (e: SyncException) {
                assertEquals(SyncErrorKind.SERVER, e.kind)
                assertTrue(e.retryable)
            }
        }
    }

    @Test
    fun engine_pullOnly_mergesRemoteIntoLocal_withoutUploadingOrDeletingLocalOnly() {
        val remote = FakeRemote(etag = "\"e\"")
        remote.content = SyncCodec.encodeSnapshot(
            SyncSnapshot(
                records = listOf(
                    rec("r-remote-new", updatedAt = 300),
                    rec("r-shared", updatedAt = 100, note = "云端旧值")
                ),
                vaccines = listOf(vrec("v-remote", updatedAt = 300, doseKey = "HepB#1", name = "乙肝疫苗"))
            ),
            now = 1_000L
        ).toByteArray(Charsets.UTF_8)
        val local = MemoryLocalStore(
            initial = listOf(
                rec("r-local-only", updatedAt = 50),
                rec("r-shared", updatedAt = 200, note = "本机新修改")
            ),
            initialVaccines = listOf(vrec("v-local-only", updatedAt = 50, doseKey = "custom:1", name = "五联疫苗"))
        )
        val engine = SyncEngine(local, remote) { 2_000L }

        val result = engine.pullOnly()

        assertFalse(result.uploaded)
        assertEquals(0, result.uploadAttempts)
        assertTrue("下载并合并绝不能上传", remote.uploadContents.isEmpty())
        assertEquals(1, remote.fetchCount)
        assertEquals(3, local.rows.size)
        assertEquals("本机新修改", local.rows.getValue("r-shared").note)
        assertEquals(200L, local.rows.getValue("r-shared").updatedAt)
        assertNotNull(local.rows["r-local-only"])
        assertNotNull(local.rows["r-remote-new"])
        assertEquals(2, local.vaccineRows.size)
        assertNotNull(local.vaccineRows["v-local-only"])
        assertNotNull(local.vaccineRows["v-remote"])
        assertEquals(3, result.activeRecordCount)
        assertEquals(2, result.activeVaccineCount)
        assertEquals(2, result.localChanged)
        assertTrue(result.remoteExisted)
    }

    @Test
    fun engine_pullOnly_missingRemote_isNoOpAndReportsRemoteMissing() {
        val remote = FakeRemote(content = null)
        val local = MemoryLocalStore(initial = listOf(rec("local", updatedAt = 10)))
        val result = SyncEngine(local, remote).pullOnly()

        assertFalse(result.remoteExisted)
        assertFalse(result.uploaded)
        assertEquals(0, result.localChanged)
        assertEquals(setOf("local"), local.rows.keys)
        assertTrue(remote.uploadContents.isEmpty())
    }

    @Test
    fun engine_pullOnly_restoresRecordsAfterLocalWasPhysicallyCleared() {
        val remote = FakeRemote()
        remote.content = SyncCodec.encodeSnapshot(
            SyncSnapshot(
                records = listOf(rec("r1", updatedAt = 100), rec("r2", updatedAt = 200)),
                vaccines = listOf(vrec("v1", updatedAt = 100), vrec("v2", updatedAt = 200))
            ),
            now = 1_000L
        ).toByteArray(Charsets.UTF_8)
        // 模拟「清除本地所有记录」：两张表都物理清空
        val local = MemoryLocalStore(
            initial = listOf(rec("r1", updatedAt = 100)),
            initialVaccines = listOf(vrec("v1", updatedAt = 100))
        )
        local.rows.clear()
        local.vaccineRows.clear()

        val result = SyncEngine(local, remote).pullOnly()

        assertEquals(2, local.rows.size)
        assertEquals(2, local.vaccineRows.size)
        assertEquals(2, result.activeRecordCount)
        assertEquals(2, result.activeVaccineCount)
        assertEquals(4, result.localChanged)
        assertTrue(remote.uploadContents.isEmpty())
    }

    @Test
    fun engine_pullOnly_corruptRemote_abortsWithoutTouchingLocal() {
        val remote = FakeRemote(content = "{not-json".toByteArray(Charsets.UTF_8))
        val local = MemoryLocalStore(initial = listOf(rec("local", updatedAt = 10)))
        try {
            SyncEngine(local, remote).pullOnly()
            fail("损坏的云端文件应抛格式异常")
        } catch (e: SyncException) {
            assertEquals(SyncErrorKind.FORMAT, e.kind)
        }
        assertEquals(setOf("local"), local.rows.keys)
        assertEquals(10L, local.rows.getValue("local").updatedAt)
        assertTrue(remote.uploadContents.isEmpty())
    }

    @Test
    fun engine_pullOnly_remoteTombstone_hidesLocalRecordButKeepsRow() {
        val remote = FakeRemote()
        remote.content = SyncCodec.encodeSnapshot(
            SyncSnapshot(records = listOf(rec("a", updatedAt = 300, deleted = true))),
            now = 1_000L
        ).toByteArray(Charsets.UTF_8)
        val local = MemoryLocalStore(initial = listOf(rec("a", updatedAt = 100)))
        val result = SyncEngine(local, remote).pullOnly()

        assertTrue(local.rows.getValue("a").deleted)
        assertEquals(0, result.activeRecordCount)
        assertEquals(1, result.totalRecordCount)
        assertEquals(1, result.localChanged)
        assertTrue(remote.uploadContents.isEmpty())
    }

    @Test
    fun webDav_endToEnd_clearCloudThenPullReportsMissing_thenUploadRestores() {
        var cloud: ByteArray? = SyncCodec.encodeSnapshot(
            SyncSnapshot(records = listOf(rec("r-cloud", updatedAt = 100))),
            now = 1_000L
        ).toByteArray(Charsets.UTF_8)
        var deleteCount = 0
        withServer({ req ->
            when (req.method) {
                "GET" -> if (cloud == null) TestResponse(404) else TestResponse(200, cloud!!, mapOf("ETag" to "\"v1\""))
                "DELETE" -> {
                    deleteCount++
                    if (cloud == null) TestResponse(404) else {
                        cloud = null
                        TestResponse(204)
                    }
                }
                "MKCOL" -> TestResponse(201)
                "PUT" -> {
                    cloud = req.body
                    TestResponse(201, null, mapOf("ETag" to "\"v${deleteCount + 2}\""))
                }
                else -> TestResponse(405)
            }
        }) { baseUrl ->
            val client = WebDavClient(baseUrl = baseUrl, username = "u", password = "p")
            val local = MemoryLocalStore(
                initial = listOf(rec("r-local", updatedAt = 200)),
                initialVaccines = listOf(vrec("v-local", updatedAt = 200))
            )

            // 1) 清除云端记录：只发 DELETE，不触碰本机
            assertTrue(client.deleteFile())
            assertEquals(1, deleteCount)
            assertEquals(setOf("r-local"), local.rows.keys)
            assertEquals(setOf("v-local"), local.vaccineRows.keys)

            // 2) 云端文件已删除：下载并合并报告云端不存在，不改动本机、不上传
            val pull = SyncEngine(local, client).pullOnly()
            assertFalse(pull.remoteExisted)
            assertFalse(pull.uploaded)
            assertEquals(setOf("r-local"), local.rows.keys)

            // 3) 上传本地记录到云端并合并：云端从空恢复为本机记录（含疫苗）
            val push = SyncEngine(local, client).run()
            assertTrue(push.uploaded)
            assertTrue(cloud != null)
            val uploaded = SyncCodec.decodeSnapshot(String(cloud!!, Charsets.UTF_8))
            assertEquals(setOf("r-local"), uploaded.records.map { it.uid }.toSet())
            assertEquals(setOf("v-local"), uploaded.vaccines.map { it.uid }.toSet())

            // 4) 再次清除云端：DELETE 再次生效
            assertTrue(client.deleteFile())
            assertNull(cloud)
        }
    }

    // ------------------------------------------------------------------ 出生日期同步（1.0.1）

    @Test
    fun birthDateRules_normalizeAndWinner() {
        assertEquals("2026-01-31", BirthDateRules.normalize(" 2026-01-31 "))
        assertNull(BirthDateRules.normalize("2026-02-30"))
        assertNull(BirthDateRules.normalize("2026/01/31"))
        assertNull(BirthDateRules.normalize(""))
        assertNull(BirthDateRules.normalize(null))

        // 只有一边有值：有效值胜出
        assertEquals(
            BirthDateValue("2026-03-01", 10),
            BirthDateRules.winner(BirthDateValue(null, 0), BirthDateValue("2026-03-01", 10))
        )
        assertEquals(
            BirthDateValue("2026-03-01", 10),
            BirthDateRules.winner(BirthDateValue("2026-03-01", 10), BirthDateValue(null, 99))
        )
        // 两边都有值：修改时间新者胜出
        assertEquals(
            BirthDateValue("2026-04-01", 200),
            BirthDateRules.winner(BirthDateValue("2026-03-01", 100), BirthDateValue("2026-04-01", 200))
        )
        // 时间相同：取字典序较大者，保证多端收敛
        assertEquals(
            BirthDateValue("2026-05-01", 5),
            BirthDateRules.winner(BirthDateValue("2026-03-01", 5), BirthDateValue("2026-05-01", 5))
        )
        assertEquals(
            BirthDateValue("2026-05-01", 5),
            BirthDateRules.winner(BirthDateValue("2026-05-01", 5), BirthDateValue("2026-03-01", 5))
        )
    }

    @Test
    fun codec_roundTripsBirthDate_andOldPayloadsWithoutItStillRead() {
        val snapshot = SyncSnapshot(
            records = listOf(rec("r1", updatedAt = 10)),
            vaccines = listOf(vrec("v1", updatedAt = 10)),
            birthDate = "2026-02-15",
            birthDateUpdatedAt = 123456L
        )
        val text = SyncCodec.encodeSnapshot(snapshot, now = 999L)
        val root = JSONObject(text)
        assertEquals("2026-02-15", root.getString("birthDate"))
        assertEquals(123456L, root.getLong("birthDateUpdatedAt"))
        val decoded = SyncCodec.decodeSnapshot(text)
        assertEquals("2026-02-15", decoded.birthDate)
        assertEquals(123456L, decoded.birthDateUpdatedAt)

        // 没有出生日期的旧文件（以及非法出生日期）仍可读取，不阻断同步
        val legacy = JSONObject(text).apply { remove("birthDate"); remove("birthDateUpdatedAt") }.toString()
        val legacySnapshot = SyncCodec.decodeSnapshot(legacy)
        assertNull(legacySnapshot.birthDate)
        assertEquals(0L, legacySnapshot.birthDateUpdatedAt)
        val invalid = JSONObject(text).put("birthDate", "2026-02-30").put("birthDateUpdatedAt", 5).toString()
        val invalidSnapshot = SyncCodec.decodeSnapshot(invalid)
        assertNull(invalidSnapshot.birthDate)
        assertEquals(0L, invalidSnapshot.birthDateUpdatedAt)
    }

    @Test
    fun engine_pullsRemoteBirthDateIntoLocal_andUploadsLocalBirthDate() {
        // 云端有更新的出生日期：写回本机，不上传
        val remoteFile = FakeRemote(
            content = SyncCodec.encodeSnapshot(
                SyncSnapshot(records = emptyList(), vaccines = emptyList(), birthDate = "2026-01-15", birthDateUpdatedAt = 500L),
                now = 500L
            ).toByteArray(Charsets.UTF_8),
            etag = "e1"
        )
        val local = MemoryLocalStore(birthDate = BirthDateValue(null, 0L))
        val pulled = SyncEngine(local, remoteFile).run()
        assertFalse(pulled.uploaded)
        assertTrue(pulled.birthDateChanged)
        assertEquals(BirthDateValue("2026-01-15", 500L), local.birthDate)

        // 本机有更新的出生日期：上传合并结果
        val remote2 = FakeRemote()
        val local2 = MemoryLocalStore(birthDate = BirthDateValue("2026-06-01", 700L))
        val pushed = SyncEngine(local2, remote2).run()
        assertTrue(pushed.uploaded)
        assertEquals(1, remote2.uploadContents.size)
        val uploaded = remote2.decodedSnapshot()
        assertEquals("2026-06-01", uploaded.birthDate)
        assertEquals(700L, uploaded.birthDateUpdatedAt)
    }

    @Test
    fun engine_secondSyncWithSameBirthDate_isIdempotent() {
        val remote = FakeRemote()
        val local = MemoryLocalStore(birthDate = BirthDateValue("2026-06-01", 700L))
        assertTrue(SyncEngine(local, remote).run().uploaded)
        val second = SyncEngine(local, remote).run()
        assertFalse(second.uploaded)
        assertFalse(second.birthDateChanged)
        assertEquals(1, remote.uploadContents.size)
    }

    @Test
    fun engine_pullOnly_updatesBirthDateWithoutUploading() {
        val remote = FakeRemote(
            content = SyncCodec.encodeSnapshot(
                SyncSnapshot(records = emptyList(), vaccines = emptyList(), birthDate = "2026-07-01", birthDateUpdatedAt = 900L),
                now = 900L
            ).toByteArray(Charsets.UTF_8),
            etag = "e9"
        )
        val local = MemoryLocalStore(birthDate = BirthDateValue("2026-01-01", 100L))
        val result = SyncEngine(local, remote).pullOnly()
        assertTrue(result.birthDateChanged)
        assertFalse(result.uploaded)
        assertEquals(0, remote.uploadContents.size)
        assertEquals(BirthDateValue("2026-07-01", 900L), local.birthDate)

        // 云端没有出生日期时，本机有效值保留，不被清空
        val remoteOld = FakeRemote(
            content = SyncCodec.encodeSnapshot(SyncSnapshot(records = emptyList(), vaccines = emptyList()), now = 1L)
                .toByteArray(Charsets.UTF_8),
            etag = "e0"
        )
        val local2 = MemoryLocalStore(birthDate = BirthDateValue("2026-01-01", 100L))
        val result2 = SyncEngine(local2, remoteOld).pullOnly()
        assertFalse(result2.birthDateChanged)
        assertEquals(BirthDateValue("2026-01-01", 100L), local2.birthDate)
    }
}
