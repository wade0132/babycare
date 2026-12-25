package com.babycare.app.ui

import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.babycare.app.data.BREAST_SIDES
import com.babycare.app.data.DIAPER_KINDS
import com.babycare.app.data.FOOD_TYPES
import com.babycare.app.data.Record
import com.babycare.app.data.RecordType
import com.babycare.app.data.TimeText
import java.time.LocalDate

private val QUICK_AMOUNTS = listOf(60, 90, 120, 150, 180)
private val QUICK_BREAST_MINUTES = listOf(5, 10, 15, 20, 30)
private val QUICK_SLEEP_MINUTES = listOf(30, 60, 90, 120)

private fun defaultStartTime(selectedDate: LocalDate): Long {
    val now = LocalDate.now()
    return if (selectedDate == now) {
        val current = System.currentTimeMillis()
        val (h, m) = Fmt.localTime(current)
        Fmt.combine(selectedDate, h, m)
    } else {
        val (h, m) = Fmt.localTime(System.currentTimeMillis())
        Fmt.combine(selectedDate, h, m)
    }
}

private fun openTimePicker(context: Context, initialMillis: Long, onPicked: (Int, Int) -> Unit) {
    val (hour, minute) = Fmt.localTime(initialMillis)
    TimePickerDialog(
        context,
        { _, h, m -> onPicked(h, m) },
        hour,
        minute,
        true
    ).show()
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddRecordSheet(
    initialType: RecordType,
    editing: Record?,
    selectedDate: LocalDate,
    defaultCaregiver: String,
    onDismiss: () -> Unit,
    onSave: (Record) -> Unit,
    onDelete: ((Long) -> Unit)? = null
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var type by remember { mutableStateOf(editing?.type ?: initialType) }
    var startTime by remember {
        mutableLongStateOf(editing?.startTime ?: defaultStartTime(selectedDate))
    }
    var endTime by remember {
        mutableLongStateOf(
            editing?.endTime ?: ((editing?.startTime ?: defaultStartTime(selectedDate)) + 30 * 60_000L)
        )
    }
    var amountText by remember { mutableStateOf(editing?.amountMl?.toString() ?: "") }
    var breastDuration by remember { mutableIntStateOf(editing?.durationMin ?: 15) }
    var breastSide by remember { mutableStateOf(editing?.subtype?.takeIf { it in BREAST_SIDES } ?: "双侧") }
    var foodType by remember { mutableStateOf(editing?.foodType?.takeIf { it.isNotBlank() } ?: FOOD_TYPES.first()) }
    var foodName by remember { mutableStateOf(editing?.foodName ?: "") }
    var diaperKind by remember { mutableStateOf(editing?.subtype?.takeIf { it in DIAPER_KINDS } ?: DIAPER_KINDS.first()) }
    var weightText by remember {
        mutableStateOf(editing?.weightKg?.let { Fmt.trimNumber(it) } ?: "")
    }
    var heightText by remember {
        mutableStateOf(editing?.heightCm?.let { Fmt.trimNumber(it) } ?: "")
    }
    var note by remember { mutableStateOf(editing?.note ?: "") }
    var caregiver by remember {
        mutableStateOf(editing?.caregiver?.takeIf { it.isNotBlank() } ?: defaultCaregiver)
    }
    var error by remember { mutableStateOf<String?>(null) }

    fun onStartPicked(hour: Int, minute: Int) {
        val date = Fmt.localDate(startTime)
        val picked = Fmt.combine(date, hour, minute)
        if (type == RecordType.SLEEP) {
            val duration = (endTime - startTime).coerceAtLeast(30 * 60_000L)
            startTime = picked
            if (editing == null) {
                endTime = picked + duration
            } else if (endTime <= picked) {
                endTime = picked + duration
            }
        } else {
            startTime = picked
        }
        error = null
    }

    fun onEndPicked(hour: Int, minute: Int) {
        val startDate = Fmt.localDate(startTime)
        var picked = Fmt.combine(startDate, hour, minute)
        if (picked <= startTime) picked += 24 * 60 * 60 * 1000L
        endTime = picked
        error = null
    }

    fun buildRecord(): Record {
        val base = Record(
            id = editing?.id ?: 0L,
            type = type,
            startTime = startTime,
            caregiver = caregiver.takeIf { it.isNotBlank() }
        )
        val cleanNote = note.trim().takeIf { it.isNotBlank() }
        return when (type) {
            RecordType.BREAST -> base.copy(
                durationMin = breastDuration,
                subtype = breastSide,
                note = cleanNote
            )

            RecordType.BOTTLE_BREAST, RecordType.FORMULA -> base.copy(
                amountMl = amountText.toIntOrNull() ?: 0,
                note = cleanNote
            )

            RecordType.SOLID -> base.copy(
                foodType = foodType,
                foodName = foodName.trim().takeIf { it.isNotBlank() },
                note = cleanNote
            )

            RecordType.SLEEP -> base.copy(
                endTime = endTime,
                note = cleanNote
            )

            RecordType.DIAPER -> base.copy(
                subtype = diaperKind,
                note = cleanNote
            )

            RecordType.BATH -> base.copy(note = cleanNote)

            RecordType.GROWTH -> base.copy(
                weightKg = weightText.toDoubleOrNull(),
                heightCm = heightText.toDoubleOrNull(),
                note = cleanNote
            )

            RecordType.NOTE -> base.copy(note = note.trim().takeIf { it.isNotBlank() })
        }
    }

    fun validate(): String? = when (type) {
        RecordType.BREAST -> if (breastDuration <= 0) "请选择亲喂时长" else null
        RecordType.BOTTLE_BREAST, RecordType.FORMULA ->
            if ((amountText.toIntOrNull() ?: 0) <= 0) "请填写奶量（ml）" else null
        RecordType.SLEEP -> if (endTime <= startTime) "醒来时间需要晚于入睡时间" else null
        RecordType.GROWTH -> {
            val weight = weightText.toDoubleOrNull()
            val height = heightText.toDoubleOrNull()
            when {
                weightText.isNotBlank() && (weight == null || !weight.isFinite()) -> "请填写正确的体重（kg）"
                heightText.isNotBlank() && (height == null || !height.isFinite()) -> "请填写正确的身高（cm）"
                weight == null && height == null -> "请至少填写体重或身高"
                else -> null
            }
        }
        RecordType.NOTE -> if (note.isBlank()) "请填写随记内容" else null
        else -> null
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.White,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (editing == null) "添加记录" else "编辑记录",
                    style = MaterialTheme.typography.titleLarge,
                    color = AppColors.TextPrimary
                )
                Spacer(Modifier.weight(1f))
                if (editing != null && onDelete != null && editing.id != 0L) {
                    TextButton(onClick = { onDelete(editing.id) }) {
                        Text("删除", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))

            FormLabel("记录类型")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                RecordType.entries.forEach { t ->
                    ChoiceChip(text = "${t.emoji} ${t.label}", selected = type == t) {
                        type = t
                        if (t == RecordType.SLEEP && endTime <= startTime) {
                            endTime = startTime + 30 * 60_000L
                        }
                        error = null
                    }
                }
            }
            Spacer(Modifier.height(12.dp))

            if (type == RecordType.SLEEP) {
                FormLabel("睡眠时间")
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TimeBox(
                        label = "入睡时间",
                        timeMillis = startTime,
                        modifier = Modifier.weight(1f),
                        onClick = { openTimePicker(context, startTime, ::onStartPicked) }
                    )
                    TimeBox(
                        label = "醒来时间",
                        timeMillis = endTime,
                        modifier = Modifier.weight(1f),
                        onClick = { openTimePicker(context, endTime, ::onEndPicked) }
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "共 ${TimeText.durationFromMinutes(((endTime - startTime) / 60_000L).coerceAtLeast(0))}",
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = AppColors.LavenderText
                )
                Spacer(Modifier.height(8.dp))
                QuickChips(
                    options = QUICK_SLEEP_MINUTES.map { it to sleepLabel(it) },
                    selected = QUICK_SLEEP_MINUTES.firstOrNull { (endTime - startTime) == it * 60_000L },
                    onSelect = { minutes ->
                        endTime = startTime + minutes * 60_000L
                        error = null
                    }
                )
            } else {
                FormLabel("时间")
                TimeBox(
                    label = "记录时间",
                    timeMillis = startTime,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { openTimePicker(context, startTime, ::onStartPicked) }
                )
            }

            Spacer(Modifier.height(14.dp))

            when (type) {
                RecordType.BREAST -> {
                    FormLabel("亲喂时长")
                    QuickChips(
                        options = QUICK_BREAST_MINUTES.map { it to "${it} 分钟" },
                        selected = breastDuration.takeIf { it in QUICK_BREAST_MINUTES },
                        onSelect = { breastDuration = it; error = null }
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Stepper(
                            value = "$breastDuration 分钟",
                            onMinus = { breastDuration = (breastDuration - 5).coerceAtLeast(5) },
                            onPlus = { breastDuration = (breastDuration + 5).coerceAtMost(120) }
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    FormLabel("亲喂侧别")
                    QuickChips(
                        options = BREAST_SIDES.map { it to it },
                        selected = breastSide,
                        onSelect = { breastSide = it }
                    )
                }

                RecordType.BOTTLE_BREAST, RecordType.FORMULA -> {
                    FormLabel("奶量（ml）")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StepButton(text = "−") {
                            val v = ((amountText.toIntOrNull() ?: 0) - 10).coerceAtLeast(0)
                            amountText = if (v == 0) "" else v.toString()
                            error = null
                        }
                        Spacer(Modifier.width(8.dp))
                        OutlinedTextField(
                            value = amountText,
                            onValueChange = { input ->
                                amountText = input.filter { it.isDigit() }.take(4)
                                error = null
                            },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            placeholder = { Text("奶量", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) },
                            suffix = { Text("ml") },
                            textStyle = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            ),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            shape = RoundedCornerShape(16.dp),
                            colors = fieldColors()
                        )
                        Spacer(Modifier.width(8.dp))
                        StepButton(text = "+") {
                            val v = ((amountText.toIntOrNull() ?: 0) + 10).coerceAtMost(500)
                            amountText = v.toString()
                            error = null
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    QuickChips(
                        options = QUICK_AMOUNTS.map { it to "$it" },
                        selected = amountText.toIntOrNull()?.takeIf { it in QUICK_AMOUNTS },
                        onSelect = { amountText = it.toString(); error = null },
                        suffix = "ml"
                    )
                }

                RecordType.SOLID -> {
                    FormLabel("辅食类型")
                    QuickChips(
                        options = FOOD_TYPES.map { it to it },
                        selected = foodType,
                        onSelect = { foodType = it }
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = foodName,
                        onValueChange = { foodName = it.take(30) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("食物名称（选填）") },
                        placeholder = { Text("例如：南瓜泥、苹果泥") },
                        shape = RoundedCornerShape(16.dp),
                        colors = fieldColors()
                    )
                }

                RecordType.DIAPER -> {
                    FormLabel("尿布情况")
                    QuickChips(
                        options = DIAPER_KINDS.map { it to it },
                        selected = diaperKind,
                        onSelect = { diaperKind = it }
                    )
                }

                RecordType.BATH -> {
                    Text(
                        text = "记录宝宝洗澡的时间，可以在下方补充备注。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = AppColors.TextSecondary
                    )
                }

                RecordType.GROWTH -> {
                    FormLabel("测量数据")
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = weightText,
                            onValueChange = { input ->
                                weightText = input.filter { it.isDigit() || it == '.' }.take(6)
                                error = null
                            },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            label = { Text("体重") },
                            suffix = { Text("kg") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            shape = RoundedCornerShape(16.dp),
                            colors = fieldColors()
                        )
                        OutlinedTextField(
                            value = heightText,
                            onValueChange = { input ->
                                heightText = input.filter { it.isDigit() || it == '.' }.take(6)
                                error = null
                            },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            label = { Text("身高") },
                            suffix = { Text("cm") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            shape = RoundedCornerShape(16.dp),
                            colors = fieldColors()
                        )
                    }
                }

                else -> Unit
            }

            Spacer(Modifier.height(14.dp))

            if (type != RecordType.NOTE) {
                FormLabel("备注")
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(150) },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("选填：宝宝的状态、特殊情况…") },
                    minLines = 2,
                    maxLines = 3,
                    shape = RoundedCornerShape(16.dp),
                    colors = fieldColors()
                )
            } else {
                FormLabel("随记内容")
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(200); error = null },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("记录宝宝今天的小事…") },
                    minLines = 3,
                    maxLines = 5,
                    shape = RoundedCornerShape(16.dp),
                    colors = fieldColors()
                )
            }

            Spacer(Modifier.height(14.dp))
            FormLabel("负责人")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                com.babycare.app.data.CAREGIVERS.forEach { who ->
                    ChoiceChip(text = who, selected = caregiver == who) { caregiver = who }
                }
            }

            error?.let { message ->
                Spacer(Modifier.height(10.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Spacer(Modifier.height(18.dp))
            Button(
                onClick = {
                    val problem = validate()
                    if (problem != null) {
                        error = problem
                    } else {
                        onSave(buildRecord())
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AppColors.Rose,
                    contentColor = Color.White
                )
            ) {
                Text(
                    text = if (editing == null) "保存记录" else "保存修改",
                    style = MaterialTheme.typography.titleMedium
                )
            }
        }
    }
}

private fun sleepLabel(minutes: Int): String = when (minutes) {
    30 -> "30分钟"
    60 -> "1小时"
    90 -> "1.5小时"
    120 -> "2小时"
    else -> TimeText.durationFromMinutes(minutes.toLong())
}

@Composable
private fun FormLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        color = AppColors.TextPrimary,
        modifier = Modifier.padding(bottom = 8.dp)
    )
}

@Composable
private fun ChoiceChip(text: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(text) },
        shape = RoundedCornerShape(50),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = Color(0xFFFAF4F0),
            labelColor = AppColors.TextSecondary,
            selectedContainerColor = AppColors.Rose,
            selectedLabelColor = Color.White
        )
    )
}

@Composable
private fun QuickChips(
    options: List<Pair<Int, String>>,
    selected: Int?,
    onSelect: (Int) -> Unit,
    suffix: String = ""
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        options.forEach { (value, label) ->
            ChoiceChip(text = "$label$suffix", selected = selected == value) { onSelect(value) }
        }
    }
}

@Composable
private fun QuickChips(
    options: List<Pair<String, String>>,
    selected: String?,
    onSelect: (String) -> Unit
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        options.forEach { (value, label) ->
            ChoiceChip(text = label, selected = selected == value) { onSelect(value) }
        }
    }
}

@Composable
private fun TimeBox(
    label: String,
    timeMillis: Long,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = Color(0xFFFAF4F0),
        border = BorderStroke(1.dp, AppColors.CardBorder),
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.TextSecondary
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = Fmt.time(timeMillis),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = AppColors.TextPrimary
                )
            }
            Text(text = "🕐", style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun StepButton(text: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = AppColors.RoseSoft,
        shadowElevation = 0.dp
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleLarge,
            color = AppColors.RoseDark,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
        )
    }
}

@Composable
private fun Stepper(
    value: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    suffix: String = ""
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(
            onClick = onMinus,
            shape = RoundedCornerShape(14.dp),
            color = AppColors.RoseSoft,
            shadowElevation = 0.dp
        ) {
            Text(
                text = "−",
                style = MaterialTheme.typography.titleLarge,
                color = AppColors.RoseDark,
                modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp)
            )
        }
        Text(
            text = if (suffix.isBlank()) value else "$value $suffix",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = AppColors.TextPrimary,
            modifier = Modifier.padding(horizontal = 12.dp)
        )
        Surface(
            onClick = onPlus,
            shape = RoundedCornerShape(14.dp),
            color = AppColors.RoseSoft,
            shadowElevation = 0.dp
        ) {
            Text(
                text = "+",
                style = MaterialTheme.typography.titleLarge,
                color = AppColors.RoseDark,
                modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp)
            )
        }
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = AppColors.Rose,
    unfocusedBorderColor = AppColors.CardBorder,
    focusedLabelColor = AppColors.Rose,
    cursorColor = AppColors.Rose,
    focusedContainerColor = Color.White,
    unfocusedContainerColor = Color.White
)
