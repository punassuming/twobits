# Ruled

Record a class, get notes that explain the homework. Ruled records lectures in short pieces, transcribes them with the student's own OpenAI key, writes notes with time marks, flashcards and quizzes, spaces reviews to finish before an exam, and gives step-by-step hints for a photographed page, with the answer kept back. For students aged 13 and up; no account.

## Build

```bash
cd apps/ruled
./gradlew ktlintFormat assembleDebug testDebugUnitTest lintDebug ktlintCheck detekt sharedUnitTest
```

AI key setup, photos and the theme come from `shared/items`, shared with Given and Hoardr.
