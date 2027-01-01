package com.twobits.hoardr

import com.twobits.appkit.app.KitApplication
import dagger.hilt.android.HiltAndroidApp

/** The kit's start-up (debug log, device line); Hoardr has nothing of its own to start. */
@HiltAndroidApp
class HoardrApplication : KitApplication()
