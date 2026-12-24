package com.nlhaiuy.asplayer.core

import androidx.annotation.StringRes

/**
 * 纯逻辑层产生的用户可见文案：要么是动态原文（文件夹名、站点返回名），
 * 要么是字符串资源 id（+参数），由 UI/持有 Context 的调用方解析。
 * 纯逻辑层不持有 Context，也不写死文案。
 */
sealed interface UiText {
    data class Raw(val text: String) : UiText
    data class Res(@StringRes val id: Int, val args: List<Any?> = emptyList()) : UiText
    data class Join(val parts: List<UiText>) : UiText
}
