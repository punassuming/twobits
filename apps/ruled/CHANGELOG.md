# Changelog

## Unreleased

### Features

### Improvements

### Fixes

**API keys** — keys stay in step across your TwoBits apps:
* a key saved here is copied to your other TwoBits apps
* removing a key here removes it from them too
* leaving the screen straight after still removes it everywhere

* Shared: debug builds no longer print any service's API key in network logs

## 0.2.0 (2027-01-02)

### Features

### Improvements

**Bottom bar** — Courses, Review and Settings, like the other TwoBits apps:
* the bar shows on those three screens and hides on course, lecture, recording and other pushed screens
* Review takes every course's due cards; a course's own review still opens from the course
* coming back to Review picks up cards that came due since you last looked

**Look** — Ruled now matches the rest of the family:
* the family font, rounded corners and top bar on every screen
* lime-tinted surfaces in dark and light, as in the Ruled design
* settings in the family order, with transcribing, who Ruled is for and Appearance in their own cards
* Review's empty screen and delete confirmations use the family layout

### Fixes


## 0.1.2 (2027-01-02)

### Features

### Improvements

### Fixes

**Release files** — named by chip type:
* every APK's file name now says its chip type
* updaters like Obtainium then pick the file your phone runs



## 0.1.1 (2027-01-02)

### Features

### Improvements

**Smaller download** — a phone gets only its own engine:
* the APK is now built for phones with 64-bit Arm chips, which is nearly every phone in use, instead of one file that carried the AI and speech engines for four chip types
* older 32-bit phones, Chromebooks and emulators have their own APK beside it on the release page

### Fixes




## 0.1.0 (2027-01-01)

### Features

**Course plan from your syllabus** — photograph the schedule:
* every class gets a dated slot, with its topic, and exams, due dates and readings are listed
* the photo is taken with your camera app, so Ruled never asks for camera access
* a recording made on a class day files itself under that lecture
* check the plan before it's saved, tap a line to fix its date, and add it to any calendar
* the next exam spaces your flashcard reviews

**Transcribe on this phone** — no key, and the audio never leaves:
* download a speech model in Settings: Whisper Tiny, Base, Small or Medium, or NVIDIA's Parakeet
* the same models and method as Scrybe, with voice detection so silence isn't turned into words
* classes are heard in the phone's language on a multilingual model

**Crop a page** — tap a homework page's photo to crop it, and the page is read again from the new frame

**AI your way** — Pro, your own key, or the phone:
* Ruled Pro transcribes classes and writes notes within a monthly allowance, with no key to set up
* or your own key: OpenAI for transcribing, and OpenAI, Anthropic or Google for notes, quizzes and help
* or the phone: a free model for notes and help, and a speech model for transcribing
* AI settings pick where each job runs

**Settings** — Pro, AI settings, light or dark, What's New, and a debug log; a first-run tour

### Improvements

* an interrupted transcription picks up where it stopped: each five-minute piece's text is kept as it finishes

### Fixes

* moving an exam's date in the course plan also moves when flashcard reviews are spaced to





## 0.0.1 (2027-01-01)

### Features

**Ruled** — record a class, get notes that explain the homework:
* record a whole lecture with the screen off, in short pieces that are transcribed with your own OpenAI key
* notes are written with time marks, plus flashcards and a quiz, using the AI you pick in Settings

**Flashcard review** — spaced so you finish in time:
* Again, Hard, Good and Easy each show when the card comes back
* set an exam date and reviews are spaced to finish two days before it

**Page help** — photograph a worksheet or textbook page:
* hints that build one at a time, with the full answer kept back until you've tried
* shows which lecture covered it

**Ask a course** — answers from your own notes, transcripts and page photos, with where each came from:
* turn an answer into five flashcards, or ask for it more simply

### Improvements

### Fixes
