package com.twobits.appkit

import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

/**
 * The AI jobs running right now, for the shared progress footer the app frame shows above the
 * bottom bar: what is happening, for how long, and a Cancel that stops the job's coroutine.
 */
@Singleton
class KitTasks
    @Inject
    constructor() {
        data class Running(
            val id: Long,
            val label: String,
            val startedAtMs: Long,
            val cancel: () -> Unit,
        )

        private val ids = AtomicLong()
        private val mutable = MutableStateFlow<List<Running>>(emptyList())
        val running: StateFlow<List<Running>> = mutable.asStateFlow()

        /**
         * Runs [block] shown in the footer as [label]. Cancel there cancels the calling coroutine, so
         * the caller's own `finally` resets its screen as for any other cancellation.
         */
        suspend fun <T> track(
            label: String,
            block: suspend () -> T,
        ): T {
            val job = coroutineContext[Job]
            val id = ids.incrementAndGet()
            // Cancel takes the row away at once, rather than after the job has wound down.
            val task =
                Running(id, label, System.currentTimeMillis()) {
                    mutable.update { list -> list.filterNot { it.id == id } }
                    job?.cancel()
                }
            mutable.update { it + task }
            try {
                return block()
            } finally {
                mutable.update { list -> list.filterNot { it.id == id } }
            }
        }
    }
