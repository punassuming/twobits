package dev.scrybe.service.recording

import android.Manifest
import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.twobits.debuglog.BreadcrumbStore
import com.twobits.debuglog.DebugLogStore
import dagger.hilt.android.AndroidEntryPoint
import dev.scrybe.core.audio.AudioRecorder
import dev.scrybe.core.audio.RealtimeAudioSource
import dev.scrybe.core.audio.RecordedAudio
import dev.scrybe.core.audio.RecordingConfig
import dev.scrybe.core.common.WaveformCodec
import dev.scrybe.core.database.CustomRecordingTypeDao
import dev.scrybe.core.database.RecordingSessionDao
import dev.scrybe.core.database.RecordingSessionEntity
import dev.scrybe.core.datastore.AppPreferencesDataStore
import dev.scrybe.core.model.ProviderType
import dev.scrybe.core.model.RecordingMode
import dev.scrybe.core.model.SessionStatus
import dev.scrybe.core.transcription.SessionTranscriptionCoordinator
import dev.scrybe.core.transcription.realtime.OpenAiRealtimeTranscriptionProvider
import dev.scrybe.core.transcription.realtime.RealtimeTranscriptSession
import dev.scrybe.core.transcription.realtime.TranscriptEvent
import dev.scrybe.core.transforms.SessionTransformCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import javax.inject.Inject

@AndroidEntryPoint
class RecordingForegroundService : Service() {
    @Inject lateinit var audioRecorder: AudioRecorder

    @Inject lateinit var realtimeAudioSource: RealtimeAudioSource

    @Inject lateinit var realtimeTranscriptionProvider: OpenAiRealtimeTranscriptionProvider

    @Inject lateinit var recordingSessionDao: RecordingSessionDao

    @Inject lateinit var notificationFactory: RecordingNotificationFactory

    @Inject lateinit var sessionTranscriptionCoordinator: SessionTranscriptionCoordinator

    @Inject lateinit var sessionTransformCoordinator: SessionTransformCoordinator

    @Inject lateinit var recordingSessionEvents: RecordingSessionEvents

    @Inject lateinit var preferencesDataStore: AppPreferencesDataStore

    @Inject lateinit var locationProvider: LocationProvider

    @Inject lateinit var customRecordingTypeDao: CustomRecordingTypeDao

    @Inject lateinit var debugLogStore: DebugLogStore

    @Inject lateinit var breadcrumbStore: BreadcrumbStore

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val streamingScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Guards cleanupAfterRecordingCommand() against tearing the whole service down — cancelling
    // serviceScope, which every command's coroutine runs on — while a DIFFERENT command's work is
    // still genuinely in flight. Without this, a second command reaching cleanupAfterRecordingCommand()
    // (a duplicate/stale ACTION_STOP — e.g. from the recording notification's own Stop button,
    // which stays live and tappable independent of the in-app UI's disabled state until
    // updateTranscribingNotification() replaces it partway into runAutoTranscription() — or
    // handleCancel() for a newly-started recording while an earlier one is still transcribing)
    // would call stopSelf() and cancel a still-running handleStop()'s auto-transcription out from
    // under it, surfacing as a bare "Job was cancelled" a few seconds after it started. Only ever
    // mutated from onStartCommand()'s call chain and serviceScope's own coroutines, all of which
    // run on Dispatchers.Main — safe as a plain Int with no synchronization.
    private var activeCommandCount = 0

    // Keeps the CPU running while a stopped recording is transcribed and analyzed. A foreground
    // service alone keeps the app from being killed but not the phone from sleeping, and a
    // model load or generation paused by sleep looked like a hang (a 90 s deadline reported
    // with the last output 392 s earlier). Reference-counted: one acquire per handleStop().
    private var processingWakeLock: PowerManager.WakeLock? = null

    // True while the microphone is recording, so onTimeout() knows whether the service must stay
    // in the foreground for the microphone or can stop being a foreground service.
    @Volatile
    private var micActive = false
    private var lastNotifiedSecond: Long = -1L
    private var telemetryJob: Job? = null
    private var locationDeferred: Deferred<Triple<Double, Double, String?>?>? = null
    private var pendingMode: String = RecordingMode.JOURNAL.name
    private var pendingCustomTypeId: String? = null
    private var pendingSkipTransform: Boolean = false

    // Realtime streaming is best-effort and keyed by a client-generated correlation id, since the
    // real (DB) session id doesn't exist until persistRecording() runs in handleStop().
    // lastRealtimeTranscript/realtimeStreamDropped/realtimeCapturePaused are written from the
    // streamingScope (IO) collector below and read from serviceScope (Main) in
    // closeRealtimeStreamingIfActive() / the pcmFrames-forwarding loop — @Volatile so a write on
    // one dispatcher's thread is guaranteed visible to a read on the other's.
    private var streamingJob: Job? = null
    private var activeRealtimeSession: RealtimeTranscriptSession? = null

    @Volatile
    private var lastRealtimeTranscript: String? = null

    // Set once a Failed event fires; forces closeRealtimeStreamingIfActive() to discard any
    // cached text rather than ship a transcript truncated at the point of the drop, regardless of
    // what session.close() itself returns.
    @Volatile
    private var realtimeStreamDropped: Boolean = false

    // Gates the pcmFrames -> WS forwarding loop while the file recording is paused, so audio
    // spoken during a pause (which the saved file omits) can never end up in the realtime
    // transcript that handleStop() would otherwise accept as the final result.
    @Volatile
    private var realtimeCapturePaused: Boolean = false

    override fun onCreate() {
        super.onCreate()
        breadcrumbStore.record("svc:RecordingForegroundService.onCreate")
        notificationFactory.createChannel(this)
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        breadcrumbStore.record("svc:RecordingForegroundService.onStartCommand:${intent?.action}")
        pendingMode =
            intent?.getStringExtra(RecordingServiceActions.EXTRA_RECORDING_MODE)
                ?: RecordingMode.JOURNAL.name
        if (intent?.action == RecordingServiceActions.ACTION_START) {
            pendingCustomTypeId = intent.getStringExtra(RecordingServiceActions.EXTRA_CUSTOM_TYPE_ID)
        }
        if (intent?.action == RecordingServiceActions.ACTION_STOP) {
            pendingSkipTransform = intent.getBooleanExtra(RecordingServiceActions.EXTRA_SKIP_TRANSFORM, false)
        }
        when (intent?.action) {
            RecordingServiceActions.ACTION_START -> handleStart()
            RecordingServiceActions.ACTION_STOP -> handleStop()
            RecordingServiceActions.ACTION_CANCEL -> handleCancel()
            RecordingServiceActions.ACTION_PAUSE -> handlePause()
            RecordingServiceActions.ACTION_RESUME -> handleResume()
        }
        return START_STICKY
    }

    private fun handleStart() {
        locationDeferred = null
        startForeground(
            RecordingNotificationFactory.NOTIFICATION_ID,
            notificationFactory.buildNotification(this),
        )
        serviceScope.launch { playRecordingFeedback() }
        locationDeferred =
            serviceScope.async {
                if (preferencesDataStore.locationRecordingEnabled.first()) {
                    locationProvider.captureCoarseLocationWithLabel()
                } else {
                    null
                }
            }
        telemetryJob?.cancel()
        telemetryJob =
            serviceScope.launch {
                audioRecorder.telemetry.collectLatest { telemetry ->
                    val elapsedSecond = telemetry.elapsedMs / 1000
                    if (elapsedSecond == lastNotifiedSecond) return@collectLatest
                    lastNotifiedSecond = elapsedSecond
                    if (hasNotificationPermission()) {
                        updateRecordingNotification(
                            elapsedMs = telemetry.elapsedMs,
                            amplitudeRatio = telemetry.amplitudeRatio,
                        )
                    }
                }
            }
        serviceScope.launch {
            retainService()
            val config =
                RecordingConfig(
                    outputDir = filesDir.resolve("recordings").absolutePath,
                    audioFormat = preferencesDataStore.audioFormat.first(),
                    sampleRateHz = preferencesDataStore.sampleRateHz.first(),
                    encodingBitRate = preferencesDataStore.encodingBitRate.first(),
                    channelCount = preferencesDataStore.channelCount.first(),
                )
            audioRecorder
                .startRecording(config)
                .onSuccess {
                    micActive = true
                    // Balances retainService() above without stopping the service — recording is
                    // now active and must keep the service running regardless of what else, if
                    // anything, is also in flight.
                    releaseService()
                    // Only opened once the authoritative file recording already has the mic —
                    // starting both captures concurrently (as this used to) risks some OEM audio
                    // stacks muting whichever client opens the mic second. Racing them meant the
                    // *file* itself — which every transcription path depends on, including a
                    // manual Local retry long after streaming's outcome stopped mattering —
                    // could silently end up silent or degraded depending on device timing.
                    startRealtimeStreamingIfEligible()
                }.onFailure { error ->
                    android.util.Log.e(TAG, "Failed to start recording", error)
                    recordingSessionEvents.onRecordingError(error.message ?: "Failed to start recording")
                    cleanupAfterRecordingCommand()
                }
        }
    }

    /**
     * Opens a best-effort realtime transcription stream alongside the file recording, gated on
     * the same auto-transcribe preference and skipped entirely for the Local provider (no
     * streaming implementation exists for Local). Any failure along this path — mic-capture
     * unavailable, connection failure, mid-recording drop — is reported via
     * [RecordingSessionEvents.onLiveStreamEvent] and never touches the file/batch-transcription
     * path, which keeps working exactly as before regardless of streaming's outcome.
     */
    private fun startRealtimeStreamingIfEligible() {
        val correlationId = UUID.randomUUID().toString()
        lastRealtimeTranscript = null
        realtimeStreamDropped = false
        realtimeCapturePaused = false
        streamingJob?.cancel()
        streamingJob =
            streamingScope.launch {
                if (!preferencesDataStore.autoTranscribe.first() ||
                    preferencesDataStore.transcriptionProvider.first() == ProviderType.LOCAL.name
                ) {
                    recordingSessionEvents.onLiveStreamEvent(
                        LiveStreamEvent.Unavailable(correlationId, "not eligible for this AI source"),
                    )
                    return@launch
                }

                recordingSessionEvents.onLiveStreamEvent(LiveStreamEvent.Connecting(correlationId))

                realtimeAudioSource.start().onFailure {
                    recordingSessionEvents.onLiveStreamEvent(
                        LiveStreamEvent.Unavailable(correlationId, it.message ?: "microphone unavailable"),
                    )
                    return@launch
                }

                val session =
                    realtimeTranscriptionProvider.open().getOrElse {
                        realtimeAudioSource.stop()
                        recordingSessionEvents.onLiveStreamEvent(
                            LiveStreamEvent.Unavailable(correlationId, it.message ?: "connect failed"),
                        )
                        return@launch
                    }
                activeRealtimeSession = session

                launch {
                    realtimeAudioSource.pcmFrames.collect { frame ->
                        // Skip frames captured while the recording is paused — the saved file
                        // omits this audio too, so forwarding it here would let paused-period
                        // speech reach the transcript even though it was never actually recorded.
                        if (!realtimeCapturePaused) {
                            session.appendAudio(frame)
                        }
                    }
                }
                session.events.collect { event ->
                    when (event) {
                        is TranscriptEvent.Delta -> {
                            lastRealtimeTranscript = event.textSoFar
                            recordingSessionEvents.onLiveStreamEvent(LiveStreamEvent.Delta(correlationId, event.textSoFar))
                        }

                        is TranscriptEvent.Completed -> {
                            lastRealtimeTranscript = event.finalText
                        }

                        is TranscriptEvent.Failed -> {
                            // A dropped/failed stream must never be accepted as final — marking it
                            // dropped forces closeRealtimeStreamingIfActive() to discard any cached
                            // text and return null so handleStop() falls back to the full post-stop
                            // batch transcription instead, matching the "will transcribe after you
                            // stop" UI copy shown for the DROPPED state.
                            realtimeStreamDropped = true
                            lastRealtimeTranscript = null
                            recordingSessionEvents.onLiveStreamEvent(LiveStreamEvent.Dropped(correlationId))
                        }
                    }
                }
            }
    }

    /**
     * Stops streaming (if it was ever started) and returns the best-effort final transcript, or
     * null if streaming never produced usable text — including when it was dropped mid-recording,
     * in which case any cached text is deliberately discarded rather than treated as final.
     */
    private suspend fun closeRealtimeStreamingIfActive(): String? {
        streamingJob?.cancel()
        streamingJob = null
        val session = activeRealtimeSession
        activeRealtimeSession = null
        realtimeAudioSource.stop()
        val closedText = session?.close()?.getOrNull()
        if (realtimeStreamDropped) return null
        return closedText ?: lastRealtimeTranscript
    }

    private fun handleStop() {
        micActive = false
        serviceScope.launch {
            retainService()
            acquireProcessingWakeLock()
            // Cleanup (tears down the foreground notification/service) must run exactly once no
            // matter how this coroutine ends — including via cancellation. Auto-transcription
            // below now runs inline on this same coroutine (see runAutoTranscription's doc) rather
            // than a detached scope, so an in-app Cancel of a local/cloud transcription cancels
            // this whole coroutine, not just the transcription part — without this `finally`, that
            // would skip cleanup entirely and leave the service and its notification stuck.
            try {
                // Swaps the notification's still-tappable "Stop" action out immediately, before
                // any of the save/transcribe work below even starts — otherwise that action stays
                // live on the OS notification, independent of the in-app Stop button's own
                // disabled state, for as long as it takes this coroutine to reach
                // runAutoTranscription()'s own updateTranscribingNotification() call. A second
                // ACTION_STOP landing from that stale button during this window used to reach
                // cleanupAfterRecordingCommand() and destroy the service — and its serviceScope —
                // out from under this coroutine's still-in-flight transcription; retainService()
                // above already prevents that outright now, but this closes off the most likely
                // way such a duplicate command would actually arrive in the first place.
                if (preferencesDataStore.autoTranscribe.first()) {
                    updateTranscribingNotification()
                }
                val streamedText = closeRealtimeStreamingIfActive()
                playRecordingFeedback()
                audioRecorder
                    .stopRecording()
                    .onSuccess { recordedAudio ->
                        runCatching {
                            withContext(Dispatchers.IO) { persistRecording(recordedAudio) }
                        }.onSuccess { sessionId ->
                            recordingSessionEvents.onSessionCompleted(sessionId)
                            runAutoTranscription(sessionId, recordedAudio, streamedText)
                        }.onFailure { error ->
                            android.util.Log.e(TAG, "Failed to save recording", error)
                            debugLogStore.record(error)
                            recordingSessionEvents.onRecordingError(error.message ?: "Failed to save recording")
                            runCatching { File(recordedAudio.filePath).takeIf { it.exists() }?.delete() }
                        }
                    }.onFailure { error ->
                        android.util.Log.e(TAG, "Failed to stop recording", error)
                        recordingSessionEvents.onRecordingError(error.message ?: "Failed to stop recording")
                    }
            } finally {
                releaseProcessingWakeLock()
                cleanupAfterRecordingCommand()
            }
        }
    }

    /**
     * Runs auto-transcription (and, on success, the auto-transform follow-up) sequentially on the
     * caller's own coroutine — deliberately NOT launched into a separate detached scope, unlike
     * before. The previous fire-and-forget `transcriptionScope.launch { }` let this work outlive
     * the recording notification and the service's own foreground status (both torn down by
     * `cleanupAfterRecordingCommand()` immediately after the launch, regardless of whether
     * transcription had even started), so a hung or slow transcription kept running invisibly,
     * unprotected, in the background after the app was closed. Running it inline here means
     * `handleStop()`'s `finally` naturally waits for this to finish before tearing anything down,
     * and the notification (see [updateTranscribingNotification]) stays accurate for as long as
     * this function is actually running.
     */
    private suspend fun runAutoTranscription(
        sessionId: String,
        recordedAudio: RecordedAudio,
        streamedText: String?,
    ) {
        if (!preferencesDataStore.autoTranscribe.first()) {
            return
        }
        if (recordedAudio.durationMs < MIN_AUTO_TRANSCRIBE_DURATION_MS) {
            recordingSessionEvents.onRecordingError(SHORT_AUTO_TRANSCRIBE_MESSAGE)
            return
        }
        updateTranscribingNotification()
        val transcriptionResult =
            if (!streamedText.isNullOrBlank()) {
                sessionTranscriptionCoordinator
                    .acceptRealtimeTranscript(sessionId, streamedText)
                    .map { true }
            } else {
                sessionTranscriptionCoordinator
                    .autoTranscribeIfEnabled(sessionId)
            }
        transcriptionResult.onFailure {
            android.util.Log.e(TAG, "Auto-transcription failed for session $sessionId", it)
            debugLogStore.record(it)
            recordingSessionEvents.onRecordingError(
                it.message ?: "Auto-transcription failed",
            )
        }
        if (transcriptionResult.isSuccess && !pendingSkipTransform) {
            val customTypeId = pendingCustomTypeId
            if (customTypeId != null) {
                val defaultProfileId =
                    customRecordingTypeDao.getById(customTypeId)?.defaultProfileId
                if (defaultProfileId != null) {
                    sessionTransformCoordinator
                        .transformLatestRawTranscript(sessionId, defaultProfileId)
                        .onFailure {
                            android.util.Log.w(TAG, "Auto-transform failed for session $sessionId", it)
                        }
                }
            }
        }
        if (transcriptionResult.isSuccess) awaitAnalysis(sessionId)
    }

    /**
     * Holds the service in the foreground until the speaker and insight jobs that followed the
     * transcription are done. They used to outlive the service, so an on-device model ran with
     * the app treated as idle in the background: paused when the phone slept, and the first
     * thing the low-memory killer closed.
     */
    private suspend fun awaitAnalysis(sessionId: String) {
        // A new recording started meanwhile owns the notification; leave it alone.
        if (!micActive) updateAnalyzingNotification()
        sessionTranscriptionCoordinator.awaitFollowUps(sessionId)
    }

    private fun acquireProcessingWakeLock() {
        val lock =
            processingWakeLock ?: getSystemService(PowerManager::class.java)
                ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)
                ?.also { processingWakeLock = it }
        lock?.acquire(PROCESSING_WAKE_LOCK_TIMEOUT_MS)
    }

    private fun releaseProcessingWakeLock() {
        // A timed-out acquire has already been dropped, and releasing it again would throw.
        processingWakeLock?.takeIf { it.isHeld }?.let { lock -> runCatching { lock.release() } }
    }

    /**
     * Android 15 gives a mediaProcessing foreground service a daily time allowance and calls this
     * when it runs out; the service then has a few seconds to give up that type or the app
     * crashes (ForegroundServiceDidNotStopInTimeException, seen in the Debug log). While the
     * microphone is recording, the service stays in the foreground as a microphone service only.
     * Otherwise it stops being a foreground service; the work in progress carries on.
     */
    override fun onTimeout(
        startId: Int,
        fgsType: Int,
    ) {
        breadcrumbStore.record("svc:RecordingForegroundService.onTimeout:$fgsType")
        val keptForMic =
            micActive &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                runCatching {
                    startForeground(
                        RecordingNotificationFactory.NOTIFICATION_ID,
                        notificationFactory.buildNotification(this),
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
                    )
                }.isSuccess
        if (!keptForMic) stopForeground(STOP_FOREGROUND_DETACH)
    }

    private fun handleCancel() {
        micActive = false
        retainService()
        audioRecorder.cancelRecording()
        serviceScope.launch { closeRealtimeStreamingIfActive() }
        cleanupAfterRecordingCommand()
    }

    private fun handlePause() {
        realtimeCapturePaused = true
        serviceScope.launch { audioRecorder.pauseRecording() }
    }

    private fun handleResume() {
        realtimeCapturePaused = false
        serviceScope.launch { audioRecorder.resumeRecording() }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        breadcrumbStore.record("svc:RecordingForegroundService.onDestroy")
        serviceScope.cancel()
        streamingScope.cancel()
        realtimeAudioSource.stop()
        telemetryJob?.cancel()
        lastNotifiedSecond = -1L
        super.onDestroy()
    }

    /**
     * Call at the start of any unit of work that must stop [cleanupAfterRecordingCommand]
     * elsewhere from tearing the service down while this one is still genuinely in flight. Must
     * be paired with exactly one call to [releaseService] or [cleanupAfterRecordingCommand] on
     * every exit path (success, failure, and cancellation via a `finally` — a plain, non-suspend
     * function call in a `finally` still runs even when the coroutine itself was cancelled).
     */
    private fun retainService() {
        activeCommandCount++
    }

    /**
     * Balances [retainService] without deciding whether to stop the service — for a path (a
     * successful recording start) that must keep the service running regardless of what else, if
     * anything, is also in flight.
     */
    private fun releaseService() {
        activeCommandCount = (activeCommandCount - 1).coerceAtLeast(0)
    }

    private fun cleanupAfterRecordingCommand() {
        releaseService()
        telemetryJob?.cancel()
        telemetryJob = null
        lastNotifiedSecond = -1L
        // Another recording command — most often an earlier handleStop()'s still-running
        // auto-transcription — genuinely isn't done yet. Stopping the service now would cancel
        // serviceScope out from under it; whichever command finishes last is the one that
        // actually tears the service down.
        if (activeCommandCount > 0) return
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private suspend fun persistRecording(recordedAudio: RecordedAudio): String {
        val audioFile = File(recordedAudio.filePath)
        require(audioFile.exists()) { "Recording file was not found after saving" }
        val actualFileSize = audioFile.length()
        if (recordedAudio.fileSizeBytes != actualFileSize) {
            android.util.Log.w(
                TAG,
                "Recorded file size mismatch for ${audioFile.name}: recorder=${recordedAudio.fileSizeBytes}, disk=$actualFileSize",
            )
        }
        if (actualFileSize <= 0L) {
            runCatching { audioFile.delete() }
            error("Recording did not save correctly. Please try again.")
        }

        recordingSessionDao.getSessionByAudioFilePath(audioFile.absolutePath)?.let { existing ->
            return existing.id
        }

        val finishedAt = System.currentTimeMillis()
        val createdAt = finishedAt - recordedAudio.durationMs
        val title = "Recording ${TITLE_FORMAT.format(Date(createdAt))}"
        val sessionId = UUID.randomUUID().toString()

        val location = runCatching { locationDeferred?.await() }.getOrNull()
        // The custom type can be deleted from Settings while this recording is still running, so
        // re-resolve it now: a stale id would leave a CUSTOM session pointing at a deleted type.
        val customTypeId = pendingCustomTypeId?.takeIf { customRecordingTypeDao.getById(it) != null }
        val mode =
            if (pendingCustomTypeId != null && customTypeId == null) {
                RecordingMode.JOURNAL.name
            } else {
                pendingMode
            }
        recordingSessionDao.insertSession(
            RecordingSessionEntity(
                id = sessionId,
                title = title,
                tags = "",
                audioFilePath = audioFile.absolutePath,
                durationMs = recordedAudio.durationMs,
                fileSizeBytes = actualFileSize,
                audioFormat = recordedAudio.audioFormat.name,
                sampleRateHz = recordedAudio.sampleRateHz,
                encodingBitRate = recordedAudio.encodingBitRate,
                channelCount = recordedAudio.channelCount,
                waveformSamples = WaveformCodec.encode(recordedAudio.waveformSamples),
                status = SessionStatus.RECORDED.name,
                isArchived = false,
                estimatedTranscriptionCostUsd = null,
                locationLat = location?.first,
                locationLng = location?.second,
                locationLabel = location?.third,
                mode = mode,
                customTypeId = customTypeId,
                createdAt = createdAt,
                updatedAt = finishedAt,
            ),
        )
        return sessionId
    }

    private fun hasNotificationPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    private fun updateRecordingNotification(
        elapsedMs: Long,
        amplitudeRatio: Float,
    ) {
        NotificationManagerCompat
            .from(this)
            .notify(
                RecordingNotificationFactory.NOTIFICATION_ID,
                notificationFactory.buildNotification(
                    context = this,
                    elapsedMs = elapsedMs,
                    amplitudeRatio = amplitudeRatio,
                ),
            )
    }

    // Same notification id as the recording-phase one — this replaces it rather than posting a
    // second notification, keeping the foreground status (and the user-visible status text)
    // continuous across the recording-to-transcribing handoff instead of a gap where nothing is
    // shown at all.
    @SuppressLint("MissingPermission")
    private fun updateAnalyzingNotification() {
        if (!hasNotificationPermission()) return
        NotificationManagerCompat
            .from(this)
            .notify(
                RecordingNotificationFactory.NOTIFICATION_ID,
                notificationFactory.buildAnalyzingNotification(this),
            )
    }

    @SuppressLint("MissingPermission")
    private fun updateTranscribingNotification() {
        if (!hasNotificationPermission()) return
        NotificationManagerCompat
            .from(this)
            .notify(
                RecordingNotificationFactory.NOTIFICATION_ID,
                notificationFactory.buildTranscribingNotification(this),
            )
    }

    @Suppress("DEPRECATION")
    private suspend fun playRecordingFeedback() {
        val shouldVibrate = preferencesDataStore.recordingVibrateOnStartStop.first()
        val shouldSound = preferencesDataStore.recordingSoundOnStartStop.first()

        if (shouldVibrate) {
            val vibrator =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val vibratorManager = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                    vibratorManager.defaultVibrator
                } else {
                    getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                }
            vibrator.vibrate(VibrationEffect.createOneShot(100, VibrationEffect.DEFAULT_AMPLITUDE))
        }

        if (shouldSound) {
            runCatching {
                val toneGenerator = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 50)
                toneGenerator.startTone(ToneGenerator.TONE_PROP_BEEP, 150)
            }
        }
    }

    private companion object {
        const val TAG = "RecordingService"
        const val MIN_AUTO_TRANSCRIBE_DURATION_MS = 1_000L
        const val SHORT_AUTO_TRANSCRIBE_MESSAGE =
            "Recording was saved, but it was too short to auto-transcribe reliably."
        val TITLE_FORMAT = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        const val WAKE_LOCK_TAG = "Scrybe:processing"

        // A safety net only: released as soon as processing ends. Long enough for an on-device
        // transcription of a long recording plus speakers and insights.
        const val PROCESSING_WAKE_LOCK_TIMEOUT_MS = 2 * 60 * 60 * 1_000L
    }
}
