package com.twobits.securestore

import android.content.Context
import com.twobits.securestore.ipc.SharedCredentialClient
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

private const val PREFS = "twobits_shared_credentials"
private const val KEY_PULLED = "pulled_after_install"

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
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (prefs.getBoolean(KEY_PULLED, false)) return
            pullMissing(bridge, siblings::readThrough)
            prefs.edit().putBoolean(KEY_PULLED, true).apply()
        }

        companion object {
            /** Fills each kept key that's blank in [bridge] from [readSibling]; testable without Android. */
            suspend fun pullMissing(
                bridge: CredentialBridge,
                readSibling: suspend (SharedCredentialId) -> String?,
            ) {
                bridge.keptIds.forEach { id ->
                    if (bridge.get(id).isNullOrBlank()) {
                        readSibling(id)?.takeIf { it.isNotBlank() }?.let { bridge.set(id, it) }
                    }
                }
            }
        }
    }
