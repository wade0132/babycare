package com.babycare.app.data

/**
 * 一条育儿记录。
 *
 * - 喂养类（[RecordType.BREAST]、[RecordType.BOTTLE_BREAST]、[RecordType.FORMULA]、[RecordType.SOLID]）
 *   使用 [startTime]、[amountMl]（奶量）、[durationMin]（亲喂时长）、[subtype]（亲喂侧别）、
 *   [foodType] / [foodName]（辅食类型与名称）。
 * - 睡眠使用 [startTime]（入睡）与 [endTime]（醒来）。
 * - 其他类型按需使用 [subtype]、[weightKg]、[heightCm]、[note]。
 */
data class Record(
    val id: Long = 0L,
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
    /** 跨设备稳定 ID（UUID），由仓库层在首次入库时生成，不随编辑变化。 */
    val uid: String = "",
    /** 记录最后一次修改时间（毫秒时间戳），用于多端合并时「较新者胜出」。 */
    val updatedAt: Long = 0L,
    /** 软删除标记：删除只打标记并参与同步，合并时不会物理删除本机任何行。 */
    val deleted: Boolean = false
)

enum class RecordType(
    val label: String,
    val emoji: String,
    val isFeeding: Boolean = false,
    val isMilk: Boolean = false,
    val isMilkAmountKnown: Boolean = false
) {
    BREAST("母乳亲喂", "🤱", isFeeding = true, isMilk = true),
    BOTTLE_BREAST("母乳瓶喂", "🍼", isFeeding = true, isMilk = true, isMilkAmountKnown = true),
    FORMULA("配方奶", "🍼", isFeeding = true, isMilk = true, isMilkAmountKnown = true),
    SOLID("辅食", "🥣", isFeeding = true),
    SLEEP("睡眠", "🌙"),
    DIAPER("尿布", "🧷"),
    BATH("洗澡", "🛁"),
    GROWTH("测量", "📏"),
    NOTE("随记", "📝");

    companion object {
        val feedingTypes: List<RecordType> = listOf(BREAST, BOTTLE_BREAST, FORMULA, SOLID)

        fun fromName(name: String): RecordType =
            entries.firstOrNull { it.name == name } ?: NOTE

        /** 严格解析（同步数据用）：未知类型返回 null，避免把未来版本的新类型误当作随记。 */
        fun fromNameOrNull(name: String): RecordType? =
            entries.firstOrNull { it.name == name }
    }
}

val FOOD_TYPES: List<String> = listOf("米粉", "蔬菜", "水果", "肉泥", "蛋黄", "粥", "面条", "其他")
val BREAST_SIDES: List<String> = listOf("左侧", "右侧", "双侧")
val DIAPER_KINDS: List<String> = listOf("小便", "大便", "混合")
val CAREGIVERS: List<String> = listOf("妈妈", "爸爸", "奶奶", "爷爷", "外婆", "外公")

/** 睡眠时长（分钟，四舍五入）。 */
fun Record.sleepMinutes(): Int {
    val end = endTime ?: return 0
    return (((end - startTime).coerceAtLeast(0L)) / 60000.0).toInt()
}

val Record.isFeeding: Boolean get() = type.isFeeding
val Record.isMilk: Boolean get() = type.isMilk
val Record.isMilkAmountKnown: Boolean get() = type.isMilkAmountKnown
