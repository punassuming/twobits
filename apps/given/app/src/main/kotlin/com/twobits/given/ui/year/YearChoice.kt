package com.twobits.given.ui.year

import kotlinx.coroutines.flow.MutableStateFlow
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/** The year picked on the Year tab, which the Report tab follows, so last year's report is one tap away at tax time. */
@Singleton
class YearChoice
    @Inject
    constructor() {
        val year = MutableStateFlow(LocalDate.now().year)
    }
