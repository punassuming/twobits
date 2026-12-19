package com.twobits.localai

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * At most one native model resident per process, across *every* engine — LiteRT-LM and Whisper
 * alike.
 *
 * Overlapping local work is a documented, intended pattern for these apps (Shelf Snap fans out
 * listing refinement per platform while a vision analysis can still be running; Scrybe follows a
 * transcription with diarization and insights), and each of them would otherwise load its own
 * multi-gigabyte copy at the same time. The second caller waits for the first to close instead.
 *
 * Deliberately one gate shared by both engine types rather than one per engine: the failure it
 * exists to prevent is total resident bytes, and a Whisper model plus a LiteRT-LM model at once
 * is the same low-memory kill as two LiteRT-LM models at once.
 *
 * Not reentrant. Acquiring this while already holding it deadlocks, so no call path may load one
 * model inside another's [withGate] block. The bounded wait below turns a violation — or a leaked
 * release — into a reportable exception instead of a silent permanent hang.
 *
 * A waiter gives up only when the holder has sat on the gate *doing nothing* for
 * [WAIT_TIMEOUT_MS]. Time the holder spends loading a model or generating ([busy]) does not
 * count: a 3 GB model can take minutes to load on a phone's GPU, and the job queued behind it
 * used to fail with "held the model for over 3 minutes" while the first job was still making
 * progress. [MAX_WAIT_MS] still caps the whole wait, for a native call that never returns.
 */
object LocalInferenceGate {
    private val gate = Mutex()

    /** Milliseconds on a monotonic clock. Replaced by tests with the test scheduler's clock. */
    @Volatile
    internal var clock: () -> Long = { System.nanoTime() / NANOS_PER_MS }

    private val activeCount = AtomicInteger(0)
    private val lastActivityAtMs = AtomicLong(0L)

    /**
     * Something that keeps a model loaded after its last user let go of the gate (the resident
     * LiteRT-LM engine). Closed, while the gate is held, whenever a caller that cannot share it
     * takes the gate — a Whisper or embedding load, or a different text model.
     */
    @Volatile
    private var resident: (() -> Unit)? = null

    /**
     * How long the holder may keep the gate while doing nothing before a waiter gives up. This
     * exists to convert a *leaked* gate from a permanent silent hang into a reportable failure,
     * not to police ordinary contention, so it never counts the holder's own loading or
     * generating time.
     */
    const val WAIT_TIMEOUT_MS = 180_000L

    /**
     * The longest anyone waits, however busy the holder looks: a native call can hang too. Long,
     * because an on-device transcription of a long recording holds the gate, working, for many
     * minutes.
     */
    const val MAX_WAIT_MS = 60 * 60_000L

    /** How often a waiter looks at the holder. */
    internal const val CHECK_INTERVAL_MS = 5_000L

    private const val NANOS_PER_MS = 1_000_000L

    /**
     * Takes the gate, or throws [LocalEngineBusyException]. The caller owns the release from here
     * and must pair every success with [release] — prefer [withGate], which cannot forget.
     *
     * [keepResident] is for [LiteRtLmEngine.acquire] alone, which decides itself whether the
     * model left loaded by the previous job is the one it needs. Every other caller loads a
     * model of its own, so the resident one is closed first.
     */
    suspend fun acquire(keepResident: Boolean = false) {
        val waitStartedAt = clock()
        coroutineScope {
            val watchdog =
                launch {
                    while (true) {
                        delay(CHECK_INTERVAL_MS)
                        val now = clock()
                        val holderIdleMs = if (activeCount.get() > 0) 0L else now - lastActivityAtMs.get()
                        val waitedMs = now - waitStartedAt
                        if (holderIdleMs >= WAIT_TIMEOUT_MS || waitedMs >= MAX_WAIT_MS) {
                            throw LocalEngineBusyException(minOf(waitedMs, holderIdleMs))
                        }
                    }
                }
            // Mutex.lock gives the lock back by itself if this coroutine is cancelled after it
            // was granted, so the watchdog's failure can never leak the gate.
            try {
                gate.lock()
            } finally {
                watchdog.cancel()
            }
        }
        lastActivityAtMs.set(clock())
        if (!keepResident) {
            runCatching { closeResident() }.onFailure {
                release()
                throw it
            }
        }
    }

    /** Takes the gate only if it is free right now. Pair a true result with [release]. */
    fun tryAcquire(): Boolean {
        val taken = gate.tryLock()
        if (taken) lastActivityAtMs.set(clock())
        return taken
    }

    fun release() {
        lastActivityAtMs.set(clock())
        gate.unlock()
    }

    /**
     * Marks the holder as working for the length of [block] — loading or generating — so a waiter
     * keeps waiting however long it takes. Call only while holding the gate.
     */
    suspend fun <T> busy(block: suspend () -> T): T {
        activeCount.incrementAndGet()
        lastActivityAtMs.set(clock())
        return try {
            block()
        } finally {
            lastActivityAtMs.set(clock())
            activeCount.decrementAndGet()
        }
    }

    /** Non-suspending form of [busy], for a blocking native call. */
    fun <T> busyBlocking(block: () -> T): T {
        activeCount.incrementAndGet()
        lastActivityAtMs.set(clock())
        return try {
            block()
        } finally {
            lastActivityAtMs.set(clock())
            activeCount.decrementAndGet()
        }
    }

    /** Counts as progress for a holder that reports it as it goes (a generation's chunks). */
    fun touch() = lastActivityAtMs.set(clock())

    /**
     * For a load-use-close caller. [LiteRtLmEngine.acquire] cannot use this — it hands the engine
     * back to its caller and so must release from [LiteRtLmEngine.close] instead. The whole block
     * counts as work, since such a caller loads and runs its model inside it.
     */
    suspend fun <T> withGate(block: suspend () -> T): T {
        acquire()
        return try {
            busy(block)
        } finally {
            release()
        }
    }

    /** Registers the closer for a model kept loaded between jobs. Call only while holding the gate. */
    internal fun setResident(closer: (() -> Unit)?) {
        resident = closer
    }

    /** Closes the model kept loaded between jobs, if any. Call only while holding the gate. */
    internal fun closeResident() {
        val closer = resident ?: return
        resident = null
        closer()
    }

    internal fun hasResident(): Boolean = resident != null
}

/**
 * Only one model is resident per process, so a local call waits for the one ahead of it. Reaching
 * this means the one ahead stopped making progress (or never let go), so a leaked engine is the
 * likelier explanation than a slow one — the message is written for the person who sees it in an
 * error banner.
 */
class LocalEngineBusyException(
    stalledMs: Long,
) : RuntimeException(
        "Another on-device task stopped making progress and kept the model for over " +
            "${(stalledMs / 60_000).coerceAtLeast(1)} minutes. Reopen the app and try again.",
    )
