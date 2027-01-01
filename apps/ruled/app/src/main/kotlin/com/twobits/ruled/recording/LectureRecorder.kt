package com.twobits.ruled.recording

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import com.twobits.ruled.domain.SEGMENT_MS
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** What the recorder is doing. */
data class RecorderState(
    val lectureId: Long? = null,
    val elapsedMs: Long = 0,
    val paused: Boolean = false,
) {
    val recording: Boolean get() = lectureId != null
}

/**
 * Records a class as a run of short pieces (each [SEGMENT_MS] of recorded time), small enough to send for
 * transcription and lined up so piece n starts at n × [SEGMENT_MS] in the transcript. Paused time isn't counted.
 */
@Singleton
class LectureRecorder
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        private val _state = MutableStateFlow(RecorderState())
        val state: StateFlow<RecorderState> = _state.asStateFlow()

        private var recorder: MediaRecorder? = null
        private var folder: File? = null
        private var segmentIndex = 0
        private var segmentMs = 0L
        private var ticker: Job? = null

        fun start(
            lectureId: Long,
            into: File,
        ) {
            if (_state.value.recording) return
            into.mkdirs()
            folder = into
            segmentIndex = 0
            segmentMs = 0
            openSegment()
            _state.value = RecorderState(lectureId = lectureId)
            ticker =
                scope.launch {
                    while (isActive) {
                        delay(TICK_MS)
                        if (_state.value.paused) continue
                        segmentMs += TICK_MS
                        _state.value = _state.value.copy(elapsedMs = _state.value.elapsedMs + TICK_MS)
                        if (segmentMs >= SEGMENT_MS) {
                            closeSegment()
                            segmentIndex++
                            segmentMs = 0
                            openSegment()
                        }
                    }
                }
        }

        fun pause() {
            if (!_state.value.recording || _state.value.paused) return
            runCatching { recorder?.pause() }
            _state.value = _state.value.copy(paused = true)
        }

        fun resume() {
            if (!_state.value.paused) return
            runCatching { recorder?.resume() }
            _state.value = _state.value.copy(paused = false)
        }

        /** Stops and returns the recorded length; the pieces are in the folder given to [start]. */
        fun stop(): Long {
            ticker?.cancel()
            closeSegment()
            val elapsed = _state.value.elapsedMs
            _state.value = RecorderState()
            return elapsed
        }

        private fun openSegment() {
            val file = File(folder, segmentName(segmentIndex))
            val next = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else legacyRecorder()
            next.setAudioSource(MediaRecorder.AudioSource.MIC)
            next.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            next.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            next.setAudioChannels(1)
            next.setAudioSamplingRate(SAMPLE_RATE)
            next.setAudioEncodingBitRate(BIT_RATE)
            next.setOutputFile(file.absolutePath)
            next.prepare()
            next.start()
            recorder = next
        }

        private fun closeSegment() {
            recorder?.let { runCatching { it.stop() } }
            recorder?.release()
            recorder = null
        }

        @Suppress("DEPRECATION")
        private fun legacyRecorder() = MediaRecorder()

        companion object {
            private const val TICK_MS = 1_000L
            private const val SAMPLE_RATE = 16_000
            private const val BIT_RATE = 32_000

            fun segmentName(index: Int) = "piece_%03d.m4a".format(index)

            /** The recorded pieces in [folder], in order. */
            fun segments(folder: File): List<File> =
                folder
                    .listFiles { file -> file.name.startsWith("piece_") && file.length() > 0 }
                    .orEmpty()
                    .sortedBy { it.name }
        }
    }
