package com.nlhaiuy.asplayer.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.nlhaiuy.asplayer.core.UiText

/** UiText 解析：Compose 里走 stringResource，非 Compose 走 Context.getString。 */
@Composable
internal fun UiText.text(): String = when (this) {
    is UiText.Raw -> text
    is UiText.Res -> stringResource(id, *args.map { it ?: "" }.toTypedArray())
    is UiText.Join -> buildString { parts.forEach { append(it.text()) } }
}

internal fun android.content.res.Resources.text(value: UiText): String = when (value) {
    is UiText.Raw -> value.text
    is UiText.Res -> getString(value.id, *value.args.map { it ?: "" }.toTypedArray())
    is UiText.Join -> buildString { value.parts.forEach { append(text(it)) } }
}

internal fun Context.text(value: UiText): String = when (value) {
    is UiText.Raw -> value.text
    is UiText.Res -> getString(value.id, *value.args.map { it ?: "" }.toTypedArray())
    is UiText.Join -> value.parts.joinToString("") { text(it) }
}

/** OnlineKinds.labelRes 为 null 表示未知类型，显示空。 */
@Composable
internal fun kindLabel(kind: String): String {
    val res = com.nlhaiuy.asplayer.core.OnlineKinds.labelRes(kind)
    return if (res == null) "" else stringResource(res)
}
