package com.twobits.ruled.pro

import com.twobits.appkit.AiJob
import com.twobits.appkit.AppProfile
import com.twobits.appkit.ProCopy
import com.twobits.core.pro.AppPlan
import com.twobits.core.pro.ManagedFeaturePolicy
import com.twobits.core.pro.ProPricing
import com.twobits.core.pro.UsageCounterPolicy

/** Ruled's AI jobs, by the operation names the TwoBits worker uses (`ruled.<op>`). */
object RuledJobs {
    const val TRANSCRIBE = "transcribe"
    const val NOTES = "notes"
    const val QUIZ = "quiz"
    const val CARDS = "cards"
    const val ASK = "ask"
    const val PAGE_HELP = "page-help"
    const val COURSE_PLAN = "course-plan"

    val all =
        listOf(
            AiJob(TRANSCRIBE, "Transcribe classes", "Turns each five-minute piece of a recording into text: with Pro, an OpenAI key, or a speech model on this phone."),
            AiJob(NOTES, "Write notes", "Writes a lecture's notes and flashcards from its transcript."),
            AiJob(QUIZ, "Make quizzes", "Writes practice questions from a lecture's notes."),
            AiJob(CARDS, "Make flashcards", "Turns a passage you pick into flashcards."),
            AiJob(ASK, "Ask your course", "Answers questions from your lectures' notes, with the lecture it came from."),
            AiJob(PAGE_HELP, "Help with a page", "Reads a photographed problem and gives hints, with the answer kept back.", usesImages = true),
            AiJob(COURSE_PLAN, "Read a syllabus", "Reads your syllabus photo into class dates, exams and due dates.", usesImages = true),
        )
}

/**
 * Client-side mirror of Ruled's managed-Pro limits. Kept in step with the worker's USAGE_LIMITS for
 * `ruled.*`; the worker remains the source of truth. Prices are placeholders until the Play listing.
 */
object RuledPlan {
    const val PIECES = 300
    const val NOTES = 40
    const val QUIZZES = 100
    const val ASKS = 150
    const val PAGES = 100
    const val PLANS = 20

    private fun feature(
        op: String,
        label: String,
        limit: Int,
        unit: String,
        model: String = "gpt-6-luna",
    ) = ManagedFeaturePolicy(opKey = "ruled.$op", label = label, usageCounter = UsageCounterPolicy(limit, unit), defaultManagedModel = model)

    val plan =
        AppPlan(
            appId = "ruled",
            proEntitlementId = "ruled_pro",
            monthlySpendCapUsd = 3.00,
            pricing =
                ProPricing(
                    monthlyPrice = "\$4.99",
                    annualPerMonthPrice = "\$3.99",
                    annualTotalPrice = "\$47.88",
                    annualSavingsPercent = 20,
                ),
            features =
                listOf(
                    feature(RuledJobs.TRANSCRIBE, "Transcription", PIECES, "five-minute pieces", "gpt-transcribe"),
                    feature(RuledJobs.NOTES, "Lecture notes", NOTES, "lectures"),
                    feature(RuledJobs.QUIZ, "Quizzes", QUIZZES, "quizzes"),
                    feature(RuledJobs.CARDS, "Flashcard sets", QUIZZES, "sets"),
                    feature(RuledJobs.ASK, "Questions", ASKS, "questions"),
                    feature(RuledJobs.PAGE_HELP, "Page help", PAGES, "pages", "gpt-6.1-terra"),
                    feature(RuledJobs.COURSE_PLAN, "Syllabus reads", PLANS, "syllabi", "gpt-6.1-terra"),
                ),
        )

    val profile =
        AppProfile(
            appId = "ruled",
            appName = "Ruled",
            plan = plan,
            jobs = RuledJobs.all,
            proCopy =
                ProCopy(
                    tryItFeatures = listOf("Record every class", "Flashcards spaced to your exam", "Your own key or on-device AI for notes"),
                    proFeatures =
                        listOf(
                            "AI with no key to set up",
                            "About ${PIECES * 5 / 60} hours of class transcribed a month",
                            "$NOTES lectures written up, $QUIZZES quizzes, $ASKS questions",
                            "$PAGES page helps and $PLANS syllabus reads",
                        ),
                    whyPro =
                        listOf(
                            "Works the moment you install: no accounts or API keys.",
                            "A fraction of what homework-help apps charge.",
                            "Recordings and notes stay on your phone. Only what a job needs is sent to the AI: audio pieces, a transcript, a photo or your question.",
                        ),
                    infraNote = "Powered by the TwoBits shared API, with managed OpenAI. Separate from the other TwoBits apps' Pro.",
                    spendCapNote = "Pro has a monthly usage cap. When it's reached, Pro AI pauses until next month; your key or the on-device model still work.",
                ),
            onboarding =
                listOf(
                    "Record the class, not notes" to "Tap Record when class starts. Ruled keeps going with the screen off, and writes the notes after.",
                    "Your syllabus, planned" to "Photograph the syllabus and Ruled lays out every class, exam and due date, and files each recording under its lecture.",
                    "Study what's next" to "Flashcards and quizzes come from your lectures, spaced to finish before your exam.",
                    "Pick your AI" to "Use Ruled Pro, your own key (OpenAI to transcribe; OpenAI, Anthropic or Google for notes), or free models on this phone.",
                ),
            crashCause = "on-device AI",
        )
}
