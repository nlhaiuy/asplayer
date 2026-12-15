package com.nlhaiuy.asplayer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

// 移植自 Sona LyricsSyncOffsetDialog.kt（GPL-3.0），见 THIRD_PARTY_NOTICES.md

/** 滑杆两侧各到多远，以及步长。 */
private const val SLIDER_LIMIT_MS = 1000
private const val SLIDER_STEP_MS = 25

/** 手动输入两侧各到多远：一分钟。 */
private const val CUSTOM_LIMIT_MS = 60_000
private val CustomMaxLength = 1 + CUSTOM_LIMIT_MS.toString().length

/** 歌词相对声音的偏移：滑杆 ±1 秒、25ms 一步，或自定义输入毫秒数（±60 秒）。正值为歌词提前。 */
@Composable
internal fun LyricsSyncOffsetDialog(offsetMs: Int, onDismiss: () -> Unit, onConfirm: (Int) -> Unit) {
    var isCustom by rememberSaveable { mutableStateOf(!offsetMs.isSliderOffset()) }
    var sliderOffset by rememberSaveable { mutableIntStateOf(offsetMs.toFloat().toSliderOffset()) }
    val typedOffset = rememberTextFieldState(offsetMs.toString())
    val customOffset = typedOffset.text.toString().toIntOrNull()?.takeIf { it in -CUSTOM_LIMIT_MS..CUSTOM_LIMIT_MS }
    val offset = if (isCustom) customOffset else sliderOffset

    fun useCustom(custom: Boolean) {
        if (custom == isCustom) return
        if (custom) {
            typedOffset.setTextAndPlaceCursorAtEnd(sliderOffset.toString())
        } else {
            customOffset?.let { sliderOffset = it.toFloat().toSliderOffset() }
        }
        isCustom = custom
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Sync, null) },
        title = { Text("歌词偏移") },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    offset?.let(::formatLyricsSyncOffset) ?: "–",
                    Modifier.padding(bottom = 16.dp),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Column(Modifier.fillMaxWidth().selectableGroup()) {
                    OffsetOption("滑杆", selected = !isCustom) { useCustom(false) }
                    Slider(
                        value = sliderOffset.toFloat(),
                        onValueChange = { sliderOffset = it.toSliderOffset() },
                        valueRange = -SLIDER_LIMIT_MS.toFloat()..SLIDER_LIMIT_MS.toFloat(),
                        steps = 2 * SLIDER_LIMIT_MS / SLIDER_STEP_MS - 1,
                        enabled = !isCustom,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OffsetOption("自定义", selected = isCustom) { useCustom(true) }
                }
                OutlinedTextField(
                    state = typedOffset,
                    inputTransformation = OffsetInput,
                    enabled = isCustom,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    isError = isCustom && customOffset == null,
                    label = { Text("毫秒") },
                    suffix = { Text("ms") },
                    supportingText = { Text("-$CUSTOM_LIMIT_MS 到 $CUSTOM_LIMIT_MS ms") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    onKeyboardAction = { customOffset?.let(onConfirm) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = {
                    sliderOffset = 0
                    typedOffset.setTextAndPlaceCursorAtEnd("0")
                }) { Text("重置") }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        },
        confirmButton = {
            TextButton(onClick = { offset?.let(onConfirm) }, enabled = offset != null) { Text("确定") }
        },
    )
}

@Composable
private fun OffsetOption(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
    }
}

/** 菜单与对话框里的偏移写法："+250 ms"、"-75 ms"、"0 ms"。 */
internal fun formatLyricsSyncOffset(offsetMs: Int): String = if (offsetMs > 0) "+$offsetMs ms" else "$offsetMs ms"

private fun Int.isSliderOffset(): Boolean = this in -SLIDER_LIMIT_MS..SLIDER_LIMIT_MS && this % SLIDER_STEP_MS == 0

private fun Float.toSliderOffset(): Int =
    (coerceIn(-SLIDER_LIMIT_MS.toFloat(), SLIDER_LIMIT_MS.toFloat()) / SLIDER_STEP_MS).roundToInt() * SLIDER_STEP_MS

/** 只能输入数字和开头的正负号。 */
private val OffsetInput = InputTransformation {
    val typed = asCharSequence().toString()
    val kept = typed
        .filterIndexed { index, char -> char.isDigit() || index == 0 && (char == '-' || char == '+') }
        .take(CustomMaxLength)
    if (kept != typed) replace(0, length, kept)
}
