package com.shelfsnap.app

import android.app.Application
import com.twobits.common.ProcessInfo
import com.twobits.debuglog.BreadcrumbStore
import com.twobits.debuglog.DebugLogEntry
import com.twobits.debuglog.DebugLogEntryType
import com.twobits.debuglog.DebugLogStore
import com.twobits.localai.DeviceDiagnostics
import com.twobits.localai.LocalInferenceMemoryGuard
import com.twobits.securestore.SharedCredentialSync
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class ShelfSnapApplication : Application() {
    @Inject lateinit var debugLogStore: DebugLogStore

    @Inject lateinit var breadcrumbStore: BreadcrumbStore

    // Lazy: built only in the main process, not in the :inference one.
    @Inject lateinit var credentialSync: dagger.Lazy<SharedCredentialSync>

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        // Every process an app declares gets its own Application instance and its own
        // onCreate(), so everything below would run again in the :inference process: a second
        // crash handler, a second launch entry appended to the same log file, and — for Scrybe —
        // a startup sweep that would correct rows the main process is actively using. None of it
        // belongs anywhere but here.
        if (!ProcessInfo.isMainProcess(this)) return
        debugLogStore.install()
        breadcrumbStore.record("app:onCreate")
        // Keys saved in another TwoBits app before this one was installed.
        appScope.launch { credentialSync.get().pullMissingOnce() }
        // A device fingerprint once per launch — on-device inference crashes are heavily
        // device/chipset dependent, so a crash entry with no idea which device it happened on is
        // far harder to reproduce or triage than one timestamped next to this. Written off the
        // main thread: every DebugLogStore write re-reads, re-parses and rewrites the whole log
        // file, and install() above has already done that twice before this point.
        appScope.launch {
            debugLogStore.record(
                DebugLogEntry(
                    timestampMs = System.currentTimeMillis(),
                    type = DebugLogEntryType.AI_CALL,
                    op = "app-launch",
                    endpoint = "device-info",
                    requestSummary = DeviceDiagnostics.summary(LocalInferenceMemoryGuard.snapshot(this@ShelfSnapApplication)?.totalMb),
                    success = true,
                ),
            )
        }
    }
}
