package com.openless.app

import java.io.InputStream
import java.util.concurrent.CancellationException
import java.util.concurrent.Executor

/** One process-wide operation, independent of Activity lifetimes. All I/O runs on [executor]. */
internal class WanxiangModelDownload(
    private val store: WanxiangModelStore,
    private val executor: Executor,
    private val connect: () -> InputStream,
    private val disconnect: () -> Unit,
    private val apply: (() -> Unit) -> Unit,
) {
    enum class Phase { CHECKING, ABSENT, DOWNLOADING, INSTALLING, INSTALLED, DELETING, CANCELLED, FAILED }
    data class State(val phase: Phase, val bytes: Long = 0, val installed: Boolean = false, val error: String? = null,
        val removable: Boolean = installed)
    @Volatile var state = State(Phase.CHECKING)
        private set
    @Volatile private var cancelled = false
    init {
        executor.execute {
            try {
                store.temporary.delete() // Recover from process death, never resume unverified bytes.
                state = if (store.valid()) State(Phase.INSTALLED, store.expectedSize, true)
                    else State(Phase.ABSENT, removable = store.model.exists())
            } catch (error: Exception) { state = State(Phase.FAILED, error = error.message) }
        }
    }
    @Synchronized fun download() {
        if (state.phase !in setOf(Phase.ABSENT, Phase.CANCELLED, Phase.FAILED)) return
        cancelled = false
        val previous = state.installed
        state = State(Phase.DOWNLOADING, installed = previous)
        executor.execute {
            try {
                if (cancelled) throw CancellationException()
                store.download(connect(), { cancelled }, { bytes -> state = State(Phase.DOWNLOADING, bytes, previous) }) { commit ->
                    synchronized(this) {
                        if (cancelled) throw CancellationException()
                        state = State(Phase.INSTALLING, store.expectedSize, previous)
                    }
                    apply(commit)
                }
                state = State(Phase.INSTALLED, store.expectedSize, true)
            } catch (error: Exception) {
                state = State(if (cancelled || error is CancellationException) Phase.CANCELLED else Phase.FAILED,
                    installed = store.valid(), error = error.message, removable = store.model.exists())
            } finally { disconnect() }
        }
    }
    @Synchronized fun cancel() {
        if (state.phase != Phase.DOWNLOADING) return
        cancelled = true
        disconnect()
    }
    @Synchronized fun delete() {
        if (!state.removable || state.phase !in setOf(Phase.INSTALLED, Phase.FAILED, Phase.ABSENT, Phase.CANCELLED)) return
        state = State(Phase.DELETING, installed = true)
        executor.execute {
            try { apply { store.delete() }; state = State(Phase.ABSENT) }
            catch (error: Exception) { state = State(Phase.FAILED, installed = store.valid(), error = error.message, removable = store.model.exists()) }
        }
    }
}
