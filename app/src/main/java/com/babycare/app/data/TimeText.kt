package com.babycare.app.data

object TimeText {
    /** 把分钟数格式化为「2小时47分」「45分钟」「1天3小时」等。 */
    fun durationFromMinutes(totalMinutes: Long): String {
        val m = totalMinutes.coerceAtLeast(0L)
        val days = m / (24 * 60)
        val hours = (m % (24 * 60)) / 60
        val minutes = m % 60
        return when {
            days > 0 -> if (hours > 0) "${days}天${hours}小时" else "${days}天"
            hours > 0 -> if (minutes > 0) "${hours}小时${minutes}分" else "${hours}小时"
            else -> "${minutes}分钟"
        }
    }

    /** 提醒间隔的简短写法，如 180 →「3小时」，150 →「2小时30分」。 */
    fun intervalLabel(intervalMinutes: Int): String = durationFromMinutes(intervalMinutes.toLong())

    /** 带正负号的变化，如「+3分」「-240 ml」。 */
    fun signed(value: Int, unit: String): String = when {
        value > 0 -> "+$value $unit"
        value < 0 -> "$value $unit"
        else -> "持平"
    }
}
