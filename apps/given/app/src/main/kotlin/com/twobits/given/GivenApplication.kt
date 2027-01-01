package com.twobits.given

import com.twobits.appkit.app.KitApplication
import dagger.hilt.android.HiltAndroidApp

/** The kit's start-up (debug log, device line); Given has nothing of its own to start. */
@HiltAndroidApp
class GivenApplication : KitApplication()
