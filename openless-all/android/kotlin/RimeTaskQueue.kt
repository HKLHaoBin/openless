package com.openless.app

import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** Input (including editor delivery and ack) and session-closing maintenance share one queue. */
internal object RimeTaskQueue {
    @Volatile private var workerThread: Thread? = null
    private val pendingTasks = AtomicInteger(0)

    val executor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "openless-rime").apply {
            isDaemon = true
            workerThread = this
        }
    }

    /**
     * Queues a task without changing its scheduling or exception behavior. The
     * wrapper only records bounded timing metadata when Issue #1527 diagnostics
     * are enabled.
     */
    fun execute(operation: String, operationId: String? = null, task: () -> Unit) {
        enqueue(operation, operationId, task, suppressFailure = false) {}
    }

    fun executeBestEffort(
        operation: String,
        operationId: String? = null,
        onFailure: (Throwable) -> Unit,
        task: () -> Unit,
    ) {
        enqueue(operation, operationId, task, suppressFailure = true, onFailure = onFailure)
    }

    private fun enqueue(
        operation: String,
        operationId: String?,
        task: () -> Unit,
        suppressFailure: Boolean,
        onFailure: (Throwable) -> Unit,
    ) {
        fun runTask(): Boolean {
            return try {
                task()
                false
            } catch (error: Throwable) {
                if (!suppressFailure) throw error
                runCatching { onFailure(error) }
                true
            }
        }

        if (!OpenLessIssue1527Diagnostics.isEnabled()) {
            executor.execute(Runnable { runTask() })
            return
        }
        val observation = OpenLessIssue1527Diagnostics.withEnabled {
            val queuedAt = OpenLessIssue1527Diagnostics.nowNanos()
            val queueDepth = pendingTasks.incrementAndGet()
            queuedAt to queueDepth
        }
        if (observation == null) {
            executor.execute(Runnable { runTask() })
            return
        }
        val (queuedAt, queueDepth) = observation
        try {
            executor.execute {
            val startedAt = OpenLessIssue1527Diagnostics.nowNanos()
            var outcome = "completed"
            try {
                if (runTask()) outcome = "failed"
            } catch (error: Throwable) {
                outcome = "failed"
                throw error
            } finally {
                pendingTasks.decrementAndGet()
                record(
                    operation = operation,
                    operationId = operationId,
                    queuedAt = queuedAt,
                    startedAt = startedAt,
                    queueDepth = queueDepth,
                    outcome = outcome,
                    nested = false,
                )
            }
            }
        } catch (error: Throwable) {
            pendingTasks.decrementAndGet()
            throw error
        }
    }

    /** Maintenance callers are off the main thread; nested calls on this queue run directly. */
    fun <T> run(task: () -> T): T = run("maintenance", null, task)

    fun <T> run(operation: String, operationId: String? = null, task: () -> T): T {
        val diagnosticsEnabled = OpenLessIssue1527Diagnostics.isEnabled()
        if (Thread.currentThread() === workerThread) {
            val startedAt = if (diagnosticsEnabled) {
                OpenLessIssue1527Diagnostics.withEnabled { OpenLessIssue1527Diagnostics.nowNanos() }
            } else null
            if (startedAt == null) return task()
            var outcome = "completed"
            try {
                return task()
            } catch (error: Throwable) {
                outcome = "failed"
                throw error
            } finally {
                record(
                    operation = operation,
                    operationId = operationId,
                    queuedAt = startedAt,
                    startedAt = startedAt,
                    queueDepth = 0,
                    outcome = outcome,
                    nested = true,
                )
            }
        }

        val observation = if (diagnosticsEnabled) {
            OpenLessIssue1527Diagnostics.withEnabled {
                val queuedAt = OpenLessIssue1527Diagnostics.nowNanos()
                val queueDepth = pendingTasks.incrementAndGet()
                queuedAt to queueDepth
            }
        } else null
        if (observation == null) {
            return try {
                executor.submit(Callable { task() }).get()
            } catch (error: InterruptedException) {
                Thread.currentThread().interrupt()
                throw error
            } catch (error: ExecutionException) {
                throw error.cause ?: error
            }
        }
        val (queuedAt, queueDepth) = observation
        return try {
            executor.submit(Callable {
                val startedAt = OpenLessIssue1527Diagnostics.nowNanos()
                var outcome = "completed"
                try {
                    return@Callable task()
                } catch (error: Throwable) {
                    outcome = "failed"
                    throw error
                } finally {
                    pendingTasks.decrementAndGet()
                    record(
                        operation = operation,
                        operationId = operationId,
                        queuedAt = queuedAt,
                        startedAt = startedAt,
                        queueDepth = queueDepth,
                        outcome = outcome,
                        nested = false,
                    )
                }
            }).get()
        } catch (error: InterruptedException) {
            Thread.currentThread().interrupt()
            throw error
        } catch (error: ExecutionException) {
            throw error.cause ?: error
        } catch (error: Throwable) {
            pendingTasks.decrementAndGet()
            throw error
        }
    }

    private fun record(
        operation: String,
        operationId: String?,
        queuedAt: Long,
        startedAt: Long,
        queueDepth: Int,
        outcome: String,
        nested: Boolean,
    ) {
        OpenLessIssue1527Diagnostics.withEnabled {
            val hypothesisIds = when {
                operation.contains("dictionary") || operation.contains("redeploy") -> listOf("H2")
                operation.contains("backspace") || operation.contains("input") -> listOf("H1", "H2", "H3")
                operation.contains("english") || operation.contains("candidate") -> listOf("H1", "H4")
                else -> listOf("H1", "H2")
            }
            OpenLessIssue1527Diagnostics.emit(
                operationId = operationId,
                probeId = "P2",
                hypothesisIds = hypothesisIds,
                event = "rime_queue_task",
                outcome = outcome,
                safe = mapOf(
                    "operation" to operation,
                    "queue_wait_ms" to ((startedAt - queuedAt).coerceAtLeast(0L) / 1_000_000L),
                    "run_ms" to OpenLessIssue1527Diagnostics.elapsedMs(startedAt),
                    "queue_depth" to queueDepth.coerceIn(0, 64),
                    "nested" to nested,
                ),
            )
        }
    }
}
