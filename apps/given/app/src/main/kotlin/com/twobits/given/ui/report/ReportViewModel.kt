package com.twobits.given.ui.report

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.twobits.given.data.GivenRepository
import com.twobits.given.data.YearGifts
import com.twobits.given.domain.YearReport
import com.twobits.given.domain.reportCsv
import com.twobits.given.domain.writeReportPdf
import com.twobits.given.domain.yearReport
import com.twobits.given.ui.year.YearChoice
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
        choice: YearChoice,
    ) : ViewModel() {
        /** The year picked on the Year tab, for the Report tab. */
        val chosenYear: StateFlow<Int> = choice.year
        private var loading: Job? = null

        private val mutableReport = MutableStateFlow<YearReport?>(null)
        val report: StateFlow<YearReport?> = mutableReport.asStateFlow()
        private var gifts = YearGifts()

        fun load(year: Int) {
            loading?.cancel()
            loading =
                viewModelScope.launch {
                    repository.observeYear(year).collect {
                        gifts = it
                        mutableReport.value = yearReport(year, it.dropOffs, it.cash)
                    }
                }
        }

        /** A saved photo decoded down to [longSidePx] on its long side, so a year of photos fits in the PDF. */
        private fun pagePhoto(
            path: String,
            longSidePx: Int,
        ): Bitmap? {
            if (!File(path).isFile) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            val longSide = maxOf(bounds.outWidth, bounds.outHeight)
            if (longSide <= 0) return null
            var sample = 1
            while (longSide / (sample * 2) >= longSidePx) sample *= 2
            val decoded = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
            val scale = longSidePx.toFloat() / maxOf(decoded.width, decoded.height)
            if (scale >= 1f) return decoded
            val scaled = Bitmap.createScaledBitmap(decoded, (decoded.width * scale).toInt().coerceAtLeast(1), (decoded.height * scale).toInt().coerceAtLeast(1), true)
            if (scaled !== decoded) decoded.recycle()
            return scaled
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
                            File(dir, "given-${report.year}-donations.pdf").also { f -> f.outputStream().use { writeReportPdf(report, it, dropOffs = gifts.dropOffs, photo = ::pagePhoto) } }
                        } else {
                            File(dir, "given-${report.year}-donations.csv").also { it.writeText(reportCsv(gifts.dropOffs)) }
                        }
                    }
                onReady(file)
            }
        }
    }
