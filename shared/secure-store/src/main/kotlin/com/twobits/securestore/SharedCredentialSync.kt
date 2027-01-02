package com.twobits.securestore

import android.content.Context
import android.util.Log
import com.twobits.securestore.ipc.SharedCredentialClient
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "SharedCredentialSync"
private const val DONE_FILE = "twobits_shared_credentials_pulled"

/**
 * Fills in keys saved in a sibling TwoBits app before this one was installed.
 *
 * Saving or clearing a key goes out to every sibling at once ([SharedCredentialClient.mirror] and
 * [SharedCredentialClient.clear]). [pullMissingOnce] covers the one gap that leaves: an app
 * installed after a key was saved elsewhere, which then has the key without a visit to its
 * settings.
 */
@Singleton
class SharedCredentialSync
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val bridge: CredentialBridge,
        private val siblings: SharedCredentialClient,
    ) {
        /** Once per install: copies each key this app keeps but doesn't have from a sibling. */
        suspend fun pullMissingOnce() {
            // Kept where backups don't reach: restored keys are excluded from backup, so a
            // restored "done" mark would stop the pull on exactly the device that needs it.
            val done = File(context.noBackupFilesDir, DONE_FILE)
            if (done.exists()) return
            pullMissing(bridge, siblings::readThrough) { id, e ->
                Log.w(TAG, "Couldn't copy the ${id.wireId} key from a sibling app", e)
            }
            runCatching { done.createNewFile() }
        }

        companion object {
            /** Fills each kept key that's blank in [bridge] from [readSibling]; testable without Android. */
            suspend fun pullMissing(
                bridge: CredentialBridge,
                readSibling: suspend (SharedCredentialId) -> String?,
                onError: (SharedCredentialId, Exception) -> Unit = { _, _ -> },
            ) {
                bridge.keptIds.forEach { id ->
                    // One key that can't be read or saved (a storage or Keystore error) must
                    // not stop the others, or crash the app at start.
                    try {
                        if (bridge.get(id).isNullOrBlank()) {
                            readSibling(id)?.takeIf { it.isNotBlank() }?.let { bridge.set(id, it) }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (
                        @Suppress("TooGenericExceptionCaught") e: Exception,
                    ) {
                        onError(id, e)
                    }
                }
            }
        }
    }
