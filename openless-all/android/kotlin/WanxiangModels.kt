package com.openless.app

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

internal object WanxiangModels {
    fun store(context: Context) = WanxiangModelStore(File(context.filesDir, "wanxiang-model-v1"))
    @Volatile private var controller: WanxiangModelDownload? = null
    @Synchronized fun get(context: Context): WanxiangModelDownload {
        controller?.let { return it }
        val app = context.applicationContext
        val store = store(app)
        var connection: HttpURLConnection? = null
        val connectionLock = Any()
        return WanxiangModelDownload(store, Executors.newSingleThreadExecutor(), {
            val current = URL(WanxiangModelStore.URL).openConnection() as HttpURLConnection
            synchronized(connectionLock) { connection = current }
            current.connectTimeout = 15000
            current.readTimeout = 15000
            current.setRequestProperty("Accept-Encoding", "identity")
            check(current.responseCode == 200) { "HTTP ${current.responseCode}" }
            check(current.url.protocol == "https") { "Insecure model redirect" }
            val length = current.contentLengthLong
            check(length == -1L || length == WanxiangModelStore.SIZE) { "Unexpected model size" }
            current.inputStream
        }, {
            synchronized(connectionLock) { connection?.disconnect(); connection = null }
        }, { mutation -> OpenLessRime.changeWanxiangModel(app, mutation) }).also { controller = it }
    }
}
