package com.twobits.given.ui.year

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.twobits.given.data.CashGift
import com.twobits.given.data.GivenRepository
import com.twobits.given.domain.YearReport
import com.twobits.given.domain.yearReport
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

data class YearState(
    val year: Int = LocalDate.now().year,
    val report: YearReport = yearReport(LocalDate.now().year, emptyList()),
    val cash: List<CashGift> = emptyList(),
)

@HiltViewModel
class YearViewModel
    @Inject
    constructor(
        private val repository: GivenRepository,
    ) : ViewModel() {
        private val year = MutableStateFlow(LocalDate.now().year)

        @OptIn(ExperimentalCoroutinesApi::class)
        val state: StateFlow<YearState> =
            year
                .flatMapLatest { y -> repository.observeYear(y).map { gifts -> YearState(y, yearReport(y, gifts.dropOffs, gifts.cash), gifts.cash) } }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MS), YearState())

        fun previousYear() {
            year.value -= 1
        }

        fun nextYear() {
            if (year.value < LocalDate.now().year) year.value += 1
        }

        fun newDropOff(onCreated: (Long) -> Unit) {
            viewModelScope.launch { onCreated(repository.newDropOff()) }
        }

        fun addCashGift(
            charity: String,
            amount: Double,
        ) {
            viewModelScope.launch { repository.addCashGift(CashGift(charity = charity.trim(), epochDay = LocalDate.now().toEpochDay(), amount = amount)) }
        }

        private companion object {
            const val STOP_MS = 5_000L
        }
    }
