package com.openless.app

/** Allowlisted diagnostics: never log provider bodies, dictated text, URLs or credentials. */
object CaptureFailureNotice {
    fun category(error: Throwable, fallback: String): String = when {
        error is LinkageError -> "NativeBindingUnavailable"
        error.message == "strict captured accessibility insertion unavailable" -> "InsertionUnavailable"
        error.message == "captured insertion target changed, rejected or outcome unconfirmed" -> "InsertionTargetChanged"
        error.message?.contains("Sherpa model is not downloaded") == true -> "ModelNotDownloaded"
        error.message?.startsWith("Omni provider failed:") == true -> "ProviderFailed"
        else -> fallback
    }
    fun message(reason: String): String = when (reason) {
        "InsertionUnavailable" -> "无法输出识别结果，请检查无障碍服务；录音保留在历史记录中"
        "InsertionTargetChanged" -> "输入框已变化，未写入其他位置；识别结果可在历史记录中查看"
        "ModelNotDownloaded" -> "本地语音模型尚未下载，请在 OpenLess 中下载模型或选择云端识别"
        "ProviderFailed" -> "语音模型请求失败，请检查网络、模型和 API 配置；录音保留在历史记录中"
        "PermissionDenied", "PERMISSION_MISSING" -> "请在 OpenLess 中授予麦克风权限后重试"
        "NativeBindingUnavailable" -> "语音库尚未就绪，请重新打开 OpenLess"
        else -> "语音输入失败，请在 OpenLess 历史记录中查看并重试"
    }
}
