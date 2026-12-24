package com.nlhaiuy.asplayer.core

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

/** 一条应用内短消息：文本 + 可选动作（重试等真动作）。 */
data class AppMessage(
    val text: String,
    val actionLabel: String? = null,
    val action: (() -> Unit)? = null,
)

/**
 * 应用内短消息的唯一通道：ViewModel/仓库只投递事件，AppRoot 单一收集者
 * 逐条喂给官方 SnackbarHostState（FIFO 队列，不覆盖丢失）。
 * 旧实现是三份 UiState.message 单槽 + AlertDialog：多条同时来互相覆盖，
 * 且低优先级错误也打断操作。通道缓冲：界面未组合时投递的消息不丢，
 * 组合后按序显示。
 */
object AppMessages {
    private val channel = Channel<AppMessage>(Channel.UNLIMITED)
    val events: Flow<AppMessage> = channel.receiveAsFlow()

    fun show(text: String) {
        if (text.isNotBlank()) channel.trySend(AppMessage(text))
    }

    fun show(text: String, actionLabel: String, action: () -> Unit) {
        if (text.isNotBlank()) channel.trySend(AppMessage(text, actionLabel, action))
    }
}
