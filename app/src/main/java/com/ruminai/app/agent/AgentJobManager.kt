package com.ruminai.app.agent

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

/**
 * Owns the single foreground agent task.
 *
 * A monotonically increasing task generation prevents a cancelled task's finally
 * block from changing the state of a newer task. Work launched here must be
 * cooperative (suspending or periodically checking cancellation); blocking
 * network calls must also be cancelled at their transport layer.
 */
object AgentJobManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val generation = AtomicLong(0L)

    @Volatile
    private var currentExecutionJob: Job? = null

    private val _isExecuting = MutableStateFlow(false)
    val isExecuting: StateFlow<Boolean> = _isExecuting

    @Synchronized
    fun startNewTask(
        taskName: String,
        actionBlock: suspend () -> Unit
    ): Job {
        // Invalidate the old task before starting the replacement.
        generation.incrementAndGet()
        currentExecutionJob?.cancel(
            CancellationException("Superseded by new agent task: $taskName")
        )
        currentExecutionJob = null

        val taskGeneration = generation.get()
        _isExecuting.value = true

        // LAZY ensures currentExecutionJob is assigned before the coroutine runs.
        val newJob = scope.launch(start = CoroutineStart.LAZY) {
            val thisTaskJob = currentCoroutineContext()[Job]
            try {
                currentCoroutineContext().ensureActive()
                actionBlock()
                currentCoroutineContext().ensureActive()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                // Keep the manager alive; callers should report task errors themselves.
                error.printStackTrace()
            } finally {
                withContext(NonCancellable + Dispatchers.Default) {
                    synchronized(this@AgentJobManager) {
                        if (generation.get() == taskGeneration &&
                            currentExecutionJob === thisTaskJob
                        ) {
                            currentExecutionJob = null
                            _isExecuting.value = false
                        }
                    }
                }
            }
        }

        currentExecutionJob = newJob
        newJob.start()
        return newJob
    }

    @Synchronized
    fun stopCurrentTask() {
        // Invalidate before cancel so the old finally block cannot clear new state.
        generation.incrementAndGet()
        currentExecutionJob?.cancel(
            CancellationException("User manually stopped Rumin execution.")
        )
        currentExecutionJob = null
        _isExecuting.value = false
    }

    @Synchronized
    fun isTaskAlive(): Boolean =
        currentExecutionJob?.isActive == true
}
