package com.openless.app

import android.content.SharedPreferences

internal object ImeToolbarConfig {
    const val MAX_VISIBLE = 8
    val tools = linkedMapOf("voice" to "语音转文字", "kaomoji" to "表情", "resize" to "键盘大小与位置", "modes" to "键盘选择", "customize" to "定制工具栏", "clipboard" to "剪切板", "handwriting" to "手写找字", "translation" to "翻译", "traditional" to "繁体输入", "polish" to "润色", "floating" to "悬浮键盘", "onehand" to "单手模式")
    val labels = linkedMapOf("voice" to "语音转文字", "polish" to "润色", "translation" to "翻译", "settings" to "键盘设置", "kaomoji" to "表情", "numbers" to "数字键盘", "language" to "中 / 英", "clipboard" to "剪切板", "modes" to "键盘选择", "floating" to "悬浮键盘", "onehand" to "单手模式", "handwriting" to "手写找字", "traditional" to "繁体输入", "system" to "系统输入法")
    fun order(prefs:SharedPreferences):List<String> {
        val stored=prefs.getString("ime_toolbar_order","voice,polish,translation,settings,kaomoji,numbers,language,clipboard,modes,floating,onehand,handwriting,traditional,system").orEmpty().split(',')
        return (stored.filter{labels.containsKey(it)}+labels.keys).distinct()
    }
    fun visible(prefs:SharedPreferences):List<String> {
        val hidden=prefs.getString("ime_toolbar_hidden","kaomoji,numbers,language,clipboard,modes,floating,onehand,handwriting,traditional,system").orEmpty().split(',').toSet()
        return order(prefs).filter{it !in hidden}.take(MAX_VISIBLE)
    }
}
