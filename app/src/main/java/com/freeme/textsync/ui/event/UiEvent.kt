package com.freeme.textsync.ui.event

/**
 * UI 层一次性事件（Snackbar、Toast 等）。
 * 使用 sealed class 可扩展更多事件类型。
 */
sealed class UiEvent {
    /** 展示 Snackbar 消息 */
    data class ShowSnackbar(val message: String) : UiEvent()
}
