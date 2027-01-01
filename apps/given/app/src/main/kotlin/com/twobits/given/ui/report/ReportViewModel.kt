package com.twobits.given.ui.report

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.twobits.given.data.GivenRepository
import com.twobits.given.data.YearGifts
import com.twobits.given.domain.YearReport
import com.twobits.given.domain.reportCsv
import com.twobits.given.domain.writeReportPdf
import com.twobits.given.domain.yearReport
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

@HiltViewModel
class ReportViewModel
    @Inject
    constructor(
        private val repository: GivenRepository,
    ) : ViewModel() {
        private val mutableReport = MutableStateFlow<YearReport?>(null)
        val report: StateFlow<YearReport?> = mutableReport.asStateFlow()
        private var gifts = YearGifts()

        fun load(year: Int) {
            viewModelScope.launch {
                repository.observeYear(year).collect {
                    gifts = it
                    mutableReport.value = yearReport(year, it.dropOffs, it.cash)
                }
            }
        }

        /** Writes the report to the app's cache for sharing; [pdf] false writes the CSV. */
        fun export(
            context: Context,
            pdf: Boolean,
            onReady: (File) -> Unit,
        ) {
            val report = mutableReport.value ?: return
            viewModelScope.launch {
                val file =
                    withContext(Dispatchers.IO) {
                        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
                        if (pdf) {
                            File(dir, "given-${report.year}-donations.pdf").also { f -> f.outputStream().use { writeReportPdf(report, it) } }
                        } else {
                            File(dir, "given-${report.year}-donations.csv").also { it.writeText(reportCsv(gifts.dropOffs)) }
                        }
                    }
                onReady(file)
            }
        }
    }
