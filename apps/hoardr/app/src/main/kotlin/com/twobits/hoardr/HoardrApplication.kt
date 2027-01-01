package com.twobits.hoardr

import android.app.Application
import com.twobits.common.ProcessInfo
import com.twobits.debuglog.BreadcrumbStore
import com.twobits.debuglog.DebugLogEntry
import com.twobits.debuglog.DebugLogEntryType
import com.twobits.debuglog.DebugLogStore
import com.twobits.localai.DeviceDiagnostics
import com.twobits.localai.LocalInferenceMemoryGuard
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class HoardrApplication : Application() {
    @Inject lateinit var debugLogStore: DebugLogStore

    @Inject lateinit var breadcrumbStore: BreadcrumbStore

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        // Only the main process logs; a helper process would add a second crash handler.
        if (!ProcessInfo.isMainProcess(this)) return
        debugLogStore.install()
        breadcrumbStore.record("app:onCreate")
        // The device, once per launch, so an on-device AI crash in the log can be traced to the phone.
        scope.launch {
            debugLogStore.record(
                DebugLogEntry(
                    timestampMs = System.currentTimeMillis(),
                    type = DebugLogEntryType.AI_CALL,
                    op = "app-launch",
                    endpoint = "device-info",
                    requestSummary = DeviceDiagnostics.summary(LocalInferenceMemoryGuard.snapshot(this@HoardrApplication)?.totalMb),
                    success = true,
                ),
            )
        }
    }
}
