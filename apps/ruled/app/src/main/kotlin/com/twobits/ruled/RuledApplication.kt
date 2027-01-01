package com.twobits.ruled

import com.twobits.appkit.app.KitApplication
import com.twobits.ruled.data.RuledRepository
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class RuledApplication : KitApplication() {
    @Inject lateinit var repository: RuledRepository

    override fun onMainProcessCreate() {
        // Notes that were being written when the app last closed get a Try again button instead of spinning forever.
        scope.launch { repository.markUnfinished() }
    }
}
