package com.twobits.ruled

import android.app.Application
import com.twobits.ruled.data.RuledRepository
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class RuledApplication : Application() {
    @Inject lateinit var repository: RuledRepository

    override fun onCreate() {
        super.onCreate()
        // Notes that were being written when the app last closed get a Try again button instead of spinning forever.
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { repository.markUnfinished() }
    }
}
