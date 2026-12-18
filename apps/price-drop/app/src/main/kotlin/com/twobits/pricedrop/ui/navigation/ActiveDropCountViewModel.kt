package com.twobits.pricedrop.ui.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.twobits.pricedrop.data.repository.DropsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** The count of drops not yet dismissed, for the badge on the bottom bar's Drops tab. */
@HiltViewModel
class ActiveDropCountViewModel
    @Inject
    constructor(
        dropsRepo: DropsRepository,
    ) : ViewModel() {
        val count: StateFlow<Int> =
            dropsRepo
                .observeActiveCount()
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)
    }
