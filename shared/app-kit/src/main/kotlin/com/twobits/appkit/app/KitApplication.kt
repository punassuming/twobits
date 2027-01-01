package com.twobits.appkit.app

import android.app.Application
import com.twobits.common.ProcessInfo
import com.twobits.debuglog.BreadcrumbStore
import com.twobits.debuglog.DebugLogEntry
import com.twobits.debuglog.DebugLogEntryType
import com.twobits.debuglog.DebugLogStore
import com.twobits.localai.DeviceDiagnostics
import com.twobits.localai.LocalInferenceMemoryGuard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * The start-up every app on the kit shares: the debug log's crash handler and a device line once
 * per launch, so an on-device AI crash in the log can be traced to the phone. An app extends this
 * and adds `@HiltAndroidApp`; [onMainProcessCreate] is for its own start-up work.
 */
open class KitApplication : Application() {
    @Inject lateinit var debugLogStore: DebugLogStore

    @Inject lateinit var breadcrumbStore: BreadcrumbStore

    protected val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        // Only the main process logs; a helper process would add a second crash handler.
        if (!ProcessInfo.isMainProcess(this)) return
        debugLogStore.install()
        breadcrumbStore.record("app:onCreate")
        scope.launch {
            debugLogStore.record(
                DebugLogEntry(
                    timestampMs = System.currentTimeMillis(),
                    type = DebugLogEntryType.AI_CALL,
                    op = "app-launch",
                    endpoint = "device-info",
                    requestSummary = DeviceDiagnostics.summary(LocalInferenceMemoryGuard.snapshot(this@KitApplication)?.totalMb),
                    success = true,
                ),
            )
        }
        onMainProcessCreate()
    }

    /** The app's own start-up work, in the main process only. */
    protected open fun onMainProcessCreate() {}
}
