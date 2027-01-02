# Changelog

## Unreleased

### Features

### Improvements

### Fixes

**API keys** — keys stay in step across your TwoBits apps:
* removing a key here removes it from your other TwoBits apps
* leaving the screen straight after still removes it everywhere
* keys saved in another TwoBits app arrive on first start

* Shared: debug builds no longer print any service's API key in network logs

## 1.59.0 (2027-01-02)

### Features

### Improvements

* Shared: theme set up through the one TwoBits theme (no visual change)

### Fixes


## 1.58.2 (2027-01-02)

### Features

### Improvements

### Fixes

**Release files** — named by chip type:
* every APK's file name now says its chip type
* updaters like Obtainium then pick the file your phone runs



## 1.58.1 (2027-01-02)

### Features

### Improvements

**Release files** — one per chip type:
* the release page now has the 32-bit phone and x86_64 APKs beside the phone APK

### Fixes




## 1.58.0 (2027-01-01)

### Features

### Improvements

* Under the hood: the sherpa-onnx library is downloaded to a temporary name first, so a cut-off download is never used; nothing changes here
* Under the hood: the shared app kit leaves listings priced in other currencies out of the newer apps' values; nothing changes here
* Under the hood: the shared AI client can send extra request headers, which the newer apps use for Pro; nothing changes here
* Under the hood: the shared item reader can also value things known only by name, for barcode scans; nothing changes here
* Under the hood: fixes in the shared app kit that the newer apps use; nothing changes here
* Under the hood: on-device transcription (the Whisper and Parakeet engine, audio decoding, voice detection and model install) moved to a shared module that Ruled also uses; nothing changes here

### Fixes





## 1.57.0 (2027-01-01)

### Features

### Improvements

* saved AI keys are now shared with the new TwoBits apps Given, Hoardr and Ruled too, and the shared code gains an item module for them; Scrybe is otherwise unchanged

**Speakers** — told apart by voice for every recording:
* the voice step runs on the phone, whatever does the transcript
* before, it ran only with AI set to Local

**Transcript** — split between speakers by word timing:
* each word goes to whoever was speaking then
* falls back to splitting by position without word times

* the shared research list, page reader and link cleaning used by PriceDrop and Shelf Snap changed; Scrybe is unchanged
* the shared research list can show used finds in a group of their own, for PriceDrop; Scrybe is unchanged

### Fixes

* the split between speakers picks up again after a stretch the transcript left out






## 1.56.4 (2026-12-30)

### Features

### Improvements

* the shared research engine gains a step for reading pages before the AI judges; Scrybe is unchanged

### Fixes







## 1.56.3 (2026-12-30)

### Features

### Improvements

**Ask steps in Debug Log** — Ask sees only its own tools, and logs each step:
* no longer offered a price tool meant for shopping research
* each model turn and tool call is logged, without your words

### Fixes








## 1.56.2 (2026-12-30)

### Features

### Improvements

* the research browser shared with PriceDrop and Shelf Snap reads the price a page shows; Scrybe doesn't use that browser, so nothing changes here

### Fixes









## 1.56.1 (2026-12-30)

### Features

### Improvements

* builds and releases fetch libraries from Google's mirror of Maven Central first, so its download limits stop failing them

### Fixes










## 1.56.0 (2026-12-29)

### Features

### Improvements

* shared settings rows can carry an on/off switch on the row itself; Scrybe doesn't use it yet

### Fixes

**AI agent** — when a tool's service fails twice in a run:
* The AI is told which tools still work
* The run finishes after two turns of refused calls

* the shared page reader ends a read once the price shows and survives its browser being shut down; nothing in this app uses it











## 1.55.8 (2026-12-28)

### Features

**Speakers** — on-device transcripts now tell speakers apart by their voices, not by guessing from the words:
* two small voice models (about 33 MB) download the first time speakers are separated on the phone
* each speaker's turns follow when they actually spoke in the recording
* stray few-second voices are folded into the closest speaker, so one person isn't split into many

**People** — Scrybe learns people's voices:
* naming a speaker teaches Scrybe that person's voice, kept on your phone
* later recordings link speakers who sound like someone you've named, marked "matched by voice" until you confirm or change it
* Re-identify on People goes back over every recording with the new voice matching

**People tab** — People now has its own tab in the bottom bar, between Tasks and Profiles

**Ask** — follow-up questions now build on the conversation, and Ask can add tasks when you ask it to:
* each question goes with the last few questions and answers, so "who owns that?" knows what "that" is
* New conversation, at the top, starts over without the earlier questions
* ask it to add or note to-dos and it adds them as tasks to the recording they came from, listed under the answer
* it won't add a task that's already open on that recording, even when it asks to add the same one twice at once, or more than 5 in one answer

**Search by meaning** — recordings are now embedded ahead of time, so searches and Ask don't wait for it:
* new and changed recordings are embedded a few seconds after they're transcribed, and the rest catch up when the app starts
* AI configuration › Search by meaning shows how many recordings are embedded, with an Embed all now button and progress
* with your own key or Pro, new transcripts go to the embedding model as they're made, even if you never search
* saving your key or starting Pro starts embedding right away, without restarting the app

### Improvements

**Recording page** — more room for the title and less clutter:
* the title shows more of itself, because Favorite moved into the More menu and the top bar keeps three buttons
* tags show once, in the Tags card, instead of also under the title
* Analyze shows one sparkle, and the empty AI notes text points to Analyze

**Transcripts** — easier to read, with the stored text unchanged:
* sentences are grouped into paragraphs instead of one line each
* "uh", "um" and words said twice in a row are left out (units like "10 mm" or "5 Ah" stay), and repeated short replies like "Okay. Okay." show once, in any language

**Screen slides** — switching tabs slides left or right by where the tab sits on the bar, and screens you open slide in from the right and back out the same way

**Search by meaning** — searching recordings now says when search by meaning isn't set up, with a Set up button that opens AI configuration's Models tab

* build tools: Android Gradle plugin 9.5.1 → 9.5.3, a patch update with no change in the app

### Fixes

**Light mode** — session cards and other cards use darker text, so titles and details are easier to read

**Ask** — with the keyboard open, the question box now sits right above the keyboard instead of halfway up the screen, and the conversation fills the rest

**Tasks banner** — tapping "open tasks across your sessions" on the recordings list now opens Tasks












## 1.55.7 (2026-12-26)

### Features

### Improvements

**Shared code** — a research browser module was added to the code the apps share and can now use the default browser profile; Scrybe doesn't use it and nothing changes here

### Fixes













## 1.55.6 (2026-12-26)

### Features

**Ask your recordings** — ask a question and get an answer from your own transcripts and tasks:
* Tap the speech-bubble button at the top of the Capture screen, type a question, and Ask searches and reads your recordings before it answers
* Every claim in the answer is numbered and links to the recording it came from, with the date and roughly where in the recording
* Questions about when something was recorded link straight to those recordings, even ones with no transcript yet
* "How I checked" lists each search and read, the steps taken and the cost
* Runs on Scrybe Pro or with your own OpenAI key; your question and what Ask looks at (passages, recording titles, people's names, tasks) go to OpenAI
* Finds passages with search by meaning when it's set up, and by their words when it isn't

### Improvements

### Fixes














## 1.55.5 (2026-12-25)

### Features

### Improvements

### Fixes

* Shared: agent evidence can point a record at a link resolved after it was recorded (not used by Scrybe yet)















## 1.55.4 (2026-12-23)

### Features

### Improvements

### Fixes

* Shared: agent module shows the model every dollar amount in a result's text (not used by Scrybe yet)
* Shared: agent module counts a result judged a second time once in its step list (not used by Scrybe yet)
* Shared: agent module lets a tool skip a call without it counting as a failure or using a slot (not used by Scrybe yet)
















## 1.55.3 (2026-12-20)

### Features

### Improvements

### Fixes

* Shared: agent module reports token totals and each call (not used by Scrybe yet)

















## 1.55.2 (2026-12-19)

### Features

### Improvements

### Fixes

**On-device analysis** — speakers, sentiment and topics finish after a recording:
* the app stays active until they are done, even with the screen off
* the model loads once and serves all three jobs
* a job no longer fails while the one before it is still loading

**AI configuration** — model prices sit under the model name, so names no longer break

* Clearer messages when the phone is short of memory or was asleep mid-job
* Recording no longer crashes when Android's daily media-processing time runs out


















## 1.55.1 (2026-12-19)

### Features

### Improvements

### Fixes

* Shared: agent module keeps listing checks sent with the final answer (not used by Scrybe yet)



















## 1.55.0 (2026-12-19)

### Features

### Improvements

* Shared: new agent module for tool-using AI research (not used by Scrybe yet)

### Fixes




















## 1.54.4 (2026-12-18)

### Features

**Bottom bar** — Capture, Tasks, Profiles and Settings are now one tap away at the bottom of the screen:
* The Tasks inbox is reachable again; before this, nothing in the app opened it
* The record button stays where it was, and the bar hides while a recording is on screen
* The Settings gear is gone from Capture's top bar, since Settings is on the bar

### Improvements

* AI settings > Models shows where each downloaded on-device text model runs (GPU or CPU), why it fell back to the CPU, and how long the last load took; **Check** loads the model and times a short reply, **Try GPU again** clears a remembered GPU failure, and the Debug Log's engine-loaded entries now name the backend and load time

### Fixes

**Transcription** — recordings over 20 minutes now transcribe in full:
* Cloud transcription cuts long recordings into pieces of up to 5 minutes, with a short overlap so no word is lost at a cut, and joins the text without repeating the overlap
* Speaker labels work on recordings of any length, with times that line up across the whole recording
* On-device transcription reads a few minutes at a time, so long recordings no longer run out of memory
* Progress shows the piece or minute being worked on, and a cut-off answer from the cloud is noted in the debug log
* Live transcription now says so if the connection closes early, instead of keeping a partial transcript as if it were whole

* OGG recordings can be split for cloud transcription on Android 10 and later; other formats that can't be split get a clear message
* New unit tests push an hour of synthetic audio through the on-device path and check cut plans and transcript joins





















## 1.54.3 (2026-12-18)

### Features

### Improvements

**Pro screen** — prices now come from Google Play, in your currency:
* Plans show the price Google Play will charge
* Yearly plans show the total first, then the monthly figure
* A line under Upgrade says the plan renews until you cancel
* Terms of use and Privacy policy links at the bottom

**Settings** — new Terms of use and Licences rows under About:
* Terms of use covers subscriptions, renewals, refunds and AI results
* Licences lists the on-device models and open-source software

* Targets Android 16 (API 36); CI and the dev container install platform 36 and build-tools 36.0.0
* Robolectric screen tests keep rendering at API 35, because Robolectric needs JDK 21 for API 36 and CI runs JDK 17

### Fixes

* Removed the calendar permission, which Scrybe asked Android for but never used






















## 1.54.2 (2026-12-18)

### Features

* Search by meaning in the cloud: AI settings has a new "Search by meaning" choice of Pro, your own key (OpenAI text-embedding-3-small or -large, or Google's Gemini Embedding 2) or the on-device model, which stays the default; the cloud choices send recording titles, tags and transcript text to be compared, and vectors are kept on the phone so each recording is only sent again when it changes

### Improvements

### Fixes























## 1.54.1 (2026-12-17)

### Features

* New on-device models from Liquid AI: LFM 2.5 1.2B, and LFM 2.5 1.6B Vision, under the LFM Open License
* New on-device speech model: Parakeet v3 by NVIDIA (CC-BY-4.0), fast and accurate in 25 European languages, picking the language by itself
* Search by meaning, on the phone: after downloading EmbeddingGemma 2 Text (~165 MB, Apache 2.0) under AI settings > Models, searching also shows recordings that are about what you typed under "Related by meaning", even when the words differ or the recording is in another language; nothing leaves the phone, and deleting the model deletes everything it stored
* Bring your own Anthropic or Google Gemini key for text AI (titles, tags, transforms, insights, search), with a model picker per vendor in AI settings; transcription and speaker labels stay on OpenAI or on-device

### Improvements

* On-device AI tries the phone's GPU first and falls back to the CPU; a model whose GPU load fails or crashes stays on the CPU from then on
* On-device transcription listens for speech first (Silero voice detection) and only transcribes the parts where someone speaks, so silence, hiss and music no longer turn into made-up text and words are no longer cut between windows; the small detection model downloads with a speech model, and transcription works as before until it's there
* Transform and profile model lists drop the retired GPT-5, GPT-5 mini, GPT-5 nano, GPT-5.1 and GPT-4.1 models and add GPT-6 Luna, GPT-6.1 Terra and GPT-6.2 Sol; a saved choice of a removed model moves to GPT-6 Luna
* Transcription defaults to OpenAI's GPT Transcribe; Whisper 1 and the GPT-4o transcribe models are marked as retiring on 26 Feb 2027, and the Whisper Large option (which OpenAI never offered) is gone

### Fixes

* On-device transcription no longer assumes English: multilingual Whisper models (Tiny, Medium) follow the Spoken languages setting, and detect the language when it names more than one
* AI titles, tags, search, tasks, clustering and speaker labels work again: OpenAI shut down gpt-5-mini on 11 Dec, so they now use GPT-6 Luna
























## 1.54.0 (2026-12-15)

### Features

* New on-device models: Qwen 3.5 0.8B, and Qwen 3.5 2B Vision

### Improvements

* Tests for on-device model downloads, Whisper archive install and model file detection
* An opt-in check that the on-device model checksums still match what Hugging Face publishes
* On-device AI now runs on LiteRT-LM 0.20.1 with thinking turned off, so Qwen 3 replies come about 2.5x faster

### Fixes

* Importing or downloading a Whisper model now refuses an archive that tries to write outside the model folder
* A Whisper archive renamed by the browser, such as "base.en (1).tar.bz2", is recognised again when imported
* Gemma 4 E2B and E4B download again: Hugging Face replaced both files on 14 Dec, and the new ones failed the checksum and would not load
* Qwen 3 1.7B answers the prompt again instead of ignoring it
* Qwen 3 0.6B moves to a newer file that works on the new runtime and no longer shows its thinking in the reply
* Importing a model file by hand now checks it against that model's known checksum for every on-device model, not only Gemma

























## 1.53.18 (2026-12-15)

### Features

### Improvements

* Screen tests that open each main screen on a computer (no phone or emulator) and save a screenshot of it
* Failing unit tests now print their full error in the build log

### Fixes

* Builds no longer now and then produce an app or test run with some screens missing their setup (screens crashed with NoSuchMethodException); a build where this happens now stops with a clear error instead


























## 1.53.17 (2026-11-15)

### Features

**Library** — clearer empty and filtered states:
* When a filter hides every session, a "Show all sessions" button clears it

### Improvements

**Shared building blocks** — one look and behavior across TwoBits apps:
* Confirmation dialogs, undo snackbars and loading states now come from one shared design
* Settings switches respond to taps anywhere on the row and read as one control in TalkBack
* Error cards can offer a Retry action
* The tablet content-width cap now actually limits wide screens
* Removed unused shared loading overlay, Pro gate and subscription banner components
* The Pro screen is now one shared screen across all three apps
* The shared AI source selector can now offer an Off choice

**Consistency** — Scrybe now uses the shared TwoBits screens:
* Every delete asks with the same confirmation dialog
* Settings and profile switches toggle when you tap anywhere on the row
* "Copied" messages appear as snackbars instead of toasts
* File manager and Tasks use the standard top bar and back arrow
* Format and other pickers show a radio button for the current choice
* The Capture search field has a labelled clear button and a keyboard Search key

* Build tooling updated: Kotlin 2.4.21, Android Gradle Plugin 9.5.1, KSP 2.3.13, Gradle 9.8.2

### Fixes



























## 1.53.16 (2026-11-02)

### Features

### Improvements

**Pro pricing** — one consistent price everywhere:
* Scrybe Pro now costs $3.99/mo, or $2.99/mo billed annually
* Settings and the Pro screen now always show the same price

**Local model delete** — no more accidental multi-GB deletes:
* Deleting a downloaded model now asks first and shows the space it frees
* Delete buttons are larger and easier to tap

### Fixes

**Safer actions** — fewer accidental losses:
* Deleting a profile now asks first
* Built-in profiles can no longer be deleted
* The onboarding API key field is masked, with a show/hide toggle

**Accessibility** — easier with TalkBack and better contrast:
* The waveform and speaker timeline can be adjusted as sliders
* The speaker badge is labelled and easier to tap
* Avatar initials are dark on light colors for readable contrast
* Session status colors: green means done, in-progress is blue, partial uses the warning tone

**Pro screen** — removed a placeholder renewal date:
* No longer shows "renews Jul 15, 2026"
* Points you to Google Play to manage billing and renewal




























## 1.53.15 (2026-10-14)

### Features

### Improvements

**Spacing & shapes** — matches the design-system mockups:
* Section and card padding tightened
* Corner radii now use the shared shape scale everywhere

**Navigation** — one consistent motion everywhere:
* Removed Capture/Profiles/Settings' one-off fade transitions
* Every screen now shares the same push/pop slide

**Colors** — palette reconciled with the mockups:
* Secondary moves from teal to green, matching Shelf Snap and PriceDrop
* Several surface/outline/container shades retuned
* A few status badges moved off green to a neutral tint

**AI configuration** — flatter cards, clearer key state:
* Credentials dock and section cards are now flat, not elevated
* "No key" chip shown when BYOK has no saved key

**Debug log** — clearer empty state, consistent copy:
* Empty state shows an icon with a separate title and subtitle
* Crash dialog buttons read "View debug log" / "Close"
* Share and Clear now respect the active filter chip instead of always acting on every entry

* Shared `CollapsibleProviderRow` (used by AI configuration's provider rows) gained an optional slot for content below the key fields — no change for Scrybe, which doesn't use it yet.
* The shared progress-footer component gained a multi-task mode for apps with more than one kind of background task — no visible change for Scrybe, which only ever shows one.

### Fixes





























## 1.53.14 (2026-10-10)

### Features

### Improvements

### Fixes

* Removed a dead, unused shared `ProviderType` enum from `shared/api-keys` — no behavior change.
* Documented why Scrybe's own `ProviderType` stays separate from the shared `ExecutionMode` type now used by the other two apps — no behavior change.

**On-device models** — added a per-row Import button to the Whisper and LLM model lists:
* Matches Shelf Snap and PriceDrop's Settings screens
* Reuses the same auto-detecting file picker as the existing top-level import card

* The shared on-device model list now has a way to mark a model as import-only (no download URL) — currently unused by any shipping model, but needed before a future model that only supports manual import can be added safely.
* Fixed the shared on-device model list's Retry button for a failed import-only model, which called the (nonexistent) download path instead of re-opening the file picker — not yet reachable since no shipping model is import-only.
* Bumped the Gradle wrapper from 9.7.1 to 9.8.0 (Dependabot).
* Bumped `androidx.test.uiautomator:uiautomator` from 2.3.0 to 2.4.0 (Dependabot).






























## 1.53.13 (2026-10-09)

### Features

### Improvements

### Fixes

* Re-wired CI to build through the shared reusable workflow again, fixing the permissions gap that made the first attempt fail instantly; collapses ~80 duplicated lines back into one shared definition.































## 1.53.12 (2026-09-27)

### Features

### Improvements

### Fixes

* Fixed the release build, which broke silently after the Android Gradle Plugin 9 upgrade — it built split APKs and the App Bundle in one pass, and AGP 9 now refuses to shrink resources for both at once.
































## 1.53.11 (2026-09-27)

### Features

### Improvements

### Fixes

* Updated Gradle build tooling and plugin versions (Android Gradle Plugin, Kotlin, Kotlin Compose plugin, ktlint, detekt, Hilt, KSP, Gradle wrapper) via automated dependency updates.
* Aligned the shared version catalog with those bumps and brought the Shelf Snap/PriceDrop Gradle wrappers up to the same version as Scrybe's, since Android Gradle Plugin 9 requires a newer Gradle than they were still on.
* Opted out of Android Gradle Plugin 9's built-in Kotlin support and its new build DSL, since built-in Kotlin bundles an older compiler than this repo's on-device model dependency requires.
* Re-enabled a Gradle source-set option Android Gradle Plugin 9 tightened by default, needed for the in-app changelog asset to keep generating correctly.
* Reformatted Kotlin source across the app for new default style rules that shipped with the ktlint bump; no behavior changes.

































## 1.53.10 (2026-09-26)

### Features

### Improvements

**On-device transcripts** — now show a "Processed on your device" badge.
* shows at a glance which transcripts ran locally vs. cloud

### Fixes

* Consolidated the three near-identical per-app model-download workers into one shared implementation.
* Crash reports now include a short trail of recent app activity (screen changes, service lifecycle) for better context on what led up to them.
* Reverted an attempt to route CI through a shared reusable workflow — it made every CI run fail immediately, so CI still builds inline for now.


































## 1.53.9 (2026-09-26)

### Features

### Improvements

**Insight analysis** — sentiment and topic detection now runs on gpt-5.4-mini for more headroom on longer recordings.

### Fixes

**Sentiment & topic insights** — no longer silently show a fake "neutral"/empty result when the model runs out of its output budget mid-response:
* a failed insight generation now surfaces as a failure instead of masking itself as a real result
* mirrors the same fix already shipped for speaker diarization

* CI now lints the release build variant instead of debug, matching Shelf Snap and PriceDrop.
* Authorization headers are redacted from debug HTTP logs instead of appearing in plaintext.
* Removed an unused, unencrypted API-key storage class in `shared/api-keys` that had no live callers in any app.



































## 1.53.8 (2026-09-23)

### Features

### Improvements

**Transcription footer** — now shows how long a transcription has been running

### Fixes

**Retry transcription** — leaving a recording's detail screen, or the app entirely, no longer stops a retry you just started:
* it used to cancel outright the moment you navigated away, even a moment after tapping retry
* a long recording can take a while to transcribe on-device — it now keeps a notification up and finishes in the background even if you lock your phone or switch apps; reopen the recording to see the result

* no user-visible change: the transcription footer's progress signal came from the database, which a fast local transcription could write and overwrite before anything ever observed it — now driven by a signal that can't miss a fast transcription

* no user-visible change: a failed or cancelled on-device transcription's debug log entry was missing how long it ran, unlike a failed cloud one — both now record it

* no user-visible change: a rare race between two transcriptions starting or finishing within moments of each other could leave the footer stuck visible after both were done — caught by review before this shipped




































## 1.53.7 (2026-09-21)

### Features

**Transcription progress** — see how far along a transcription is, not just that it's running:
* the footer now shows which chunk it's on and how many remain
* the progress ring fills in as chunks finish, instead of spinning blind

### Improvements

**Transcription footer** — the cancel button now sits at the right edge, not next to the text

### Fixes

**On-device AI** — fixed a crash that hit every local model on first use:
* app-store builds stripped code the on-device engine needed to start
* debug builds never showed this, only what you actually installed





































## 1.53.6 (2026-09-21)

### Features

**Backup & restore** — move your whole recording history to a new phone:
* one file holds every recording with its title, date and transcript
* restore adds what is missing and leaves what is already there
* optionally lock the backup with a passphrase

**Export recordings** — copy just the audio to a folder you choose:
* files are named so other apps can open them
* find it under Settings, Storage

### Improvements

### Fixes

* no user-visible change: the backup module now declares the background-service type it needs, instead of relying on the app to declare it

* no user-visible change: a passphrase-protected backup now detects tampering on the path that actually runs, not only in the case the first test happened to cover

* no user-visible change: the backup's record of which database version wrote it now reads the real version instead of a copy that could drift

* no user-visible change: fixed a compile error in the new backup code that CI caught before any of it shipped

* no user-visible change: a backup protected with a passphrase now refuses to restore if the file has been altered, even when only part of it is read

* no user-visible change: fixed two missing test dependencies that broke the build on the previous commits — caught by CI, so nothing shipped

* no user-visible change: restoring a backup merges it in — sessions already on the device are left alone, so restoring twice changes nothing the second time

**Recording format** — MP3 and WAV are no longer offered when recording:
* the recorder never produced either; both gave an AAC file under the wrong name
* existing recordings still play, and export now names them correctly

* no user-visible change: the backup writer and the bulk audio export, with no way to run them yet — the screen that does comes next

* no user-visible change: groundwork for backing up and restoring your whole recording history — the backup file format and its safety checks, with nothing using them yet

* no user-visible change: when an on-device model times out, the log now says whether it produced no output at all or stopped partway — opposite causes that used to read identically

**On-device AI** — fixed a library mismatch that stopped models returning a response:
* the bundled AI engine needed a newer coroutines version than shipped
* affected every on-device model, not one in particular

* no user-visible change: code formatting is now enforced on the shared modules too, using the same engine version the pre-commit hook uses, so a file the hook calls clean cannot fail in CI

* no user-visible change: renamed a subscription-state property in the shared billing code whose backing name did not match the one it exposes

* no user-visible change: fixed a build-breaking mistake in how the previous commit wired static analysis into the shared modules — caught by CI, so it never shipped

* no user-visible change: the Debug Log screen and its two ViewModels now exist once in a shared module instead of once per app — the screen was 326 lines in all three, differing by a single comment line

* no user-visible change: static analysis now runs on the shared modules too, and all three apps plus the shared code share one config instead of three identical copies — code moved into `shared/` used to leave the checks behind

**Your old debug history** — crash and AI-call logs from before the log screens merged are no longer dropped:
* one crash whose error carried no message used to discard the whole import

* no user-visible change: Scrybe now reads and writes the Debug Log through the shared module rather than its own copy of the same code — the stored file's format is unchanged, so existing logs are kept

* no user-visible change: restored an annotation on the shared Debug Log's entry-type enum that was dropped when the code moved into its own module — this app still uses its own copy, so nothing changes here yet

* no user-visible change: the Debug Log store now exists once in a shared module instead of three hand-synced copies — nothing uses it yet, so behaviour is unchanged; each app moves over in its own commit

**Sharing the Debug Log** — a shared log now carries what the screen shows:
* every entry, not just the ones the current filter leaves visible
* whether each call succeeded, its HTTP status, and its stack trace
* the device and how the previous run ended, at the top

**Cloud AI failures** — a failed transcription, diarization or insight is now always logged:
* previously it recorded nothing unless "AI call debug" happened to be on
* the failure entry now carries a stack trace too

* no user-visible change: fixed a compile error and a double-write hazard in the previous commit's debug-log locking — caught by CI, so neither shipped

* no user-visible change: each on-device model now states its own context window explicitly instead of inheriting an unverified default, so the four that have never been measured are visible rather than hidden

* no user-visible change: the Debug Log file is now safe against two processes writing it at once, and is replaced atomically — a torn write used to make the whole log parse as empty

* no user-visible change: a crash *during* on-device generation is now detected too, not only one during model load — the reported failure was the former, and it previously left no warning and no record at all

* no user-visible change: when an on-device model ends the process, the Debug Log now marks the next attempt at that same model and feature, instead of each retry looking like a first occurrence

**Stuck on-device tasks** — a jammed local model now reports instead of hanging forever:
* previously every later on-device task waited with no error and no log

* no user-visible change: local transcription now shares the one-model-at-a-time gate with the on-device LLM, so a transcription and a diarization can no longer both hold a model in memory

* no user-visible change: on-device models are no longer asked for a larger context window than they were built for, which a native runtime answers by killing the app

* no user-visible change: fixed a build-breaking API-level error in the previous commit's native-crash-trace capture — caught by CI, so it never shipped

* no user-visible change: the rule that decides "the last run crashed" is now a plain function covered by unit tests, and shared-module tests finally run in CI instead of being skipped silently

**False crash warnings** — the app no longer reports a crash that never happened:
* a normal launch with no AI activity no longer triggers the warning
* a successful local transcription no longer looks like a crash

* no user-visible change: the Debug Log file is now size-capped, and its launch entry is written off the main thread

**Transcribing footer** — the card now reaches the true bottom edge, no gap below it:
* the card's background fills edge to edge instead of floating above a strip of screen background

* no user-visible change: the transcribing footer now uses a shared `ProgressFooter` component (also used by Shelf Snap) instead of its own one-off composable — same look and behavior

**Auto-transcription** — fixed a real cause of a just-finished recording failing to transcribe:
* a second Stop tap could kill the service mid-transcription — fixed
* the recording notification's Stop button now disappears the moment you tap Stop

* no user-visible change: every on-device AI call (title/tag/cluster suggestions, transforms) now logs memory and a model-loaded marker to the Debug Log, matching local transcription — a native crash in any of them is now diagnosable

* no user-visible change: local transcription/diarization/insight failures are now logged to the Debug Log with a full stack trace even when "AI call debug" is off, since a failure is the one case that always needs diagnosing
* no user-visible change: a "Previous run ended in a crash" Debug Log entry now includes the OS's own native trace when available, not just the coarse crash reason
* no user-visible change: the Debug Log now records a device fingerprint (model, Android version, CPU, RAM) once per launch, since on-device crashes vary a lot by device






































## 1.53.5 (2026-09-16)

### Features

### Improvements

### Fixes

**Stuck transcriptions** — force-closing the app mid-transcription no longer leaves it stuck forever:
* now marked failed automatically the next time you open the app
* a still-running transcription is unaffected — only abandoned ones are cleared

**Transcribing footer** — the footer now reaches the true bottom of the screen everywhere:
* now matches Shelf Snap, instead of sitting short of the edge

* no user-visible change: on-device diarization/insight failures now log to the Debug Log for diagnosis







































## 1.53.4 (2026-09-13)

### Features

### Improvements

**Settings layout** — Profiles, Recording types, People, and AI configuration are now standalone cards instead of one grouped list:
* matches the settings-entry style already used in Shelf Snap and PriceDrop

**Call budget** — a clearer API-calls-per-session display:
* now a proportional bar with a computed total
* replaces the old fixed dot-row display

### Fixes

* no user-visible change: AiNoKeyWarning gained an optional message parameter (used by PriceDrop) — Scrybe's call sites are unaffected and render identically

* no user-visible change: fixed a CI compile failure from a missing import left behind by the Settings entry-card migration — caught by CI before merge, so this never shipped

**Local transcription** — fixed the real cause of on-device Whisper runs taking forever:
* audio is decoded in 28-second windows again instead of 10 — Whisper pads every window to 30s, so the 10s setting did nearly 3× the work and fed mostly silence to the model
* large recordings no longer get split as if for a cloud upload, so WAV/MP3/OGG files over 20 MB transcribe locally instead of failing with an upload-related error
* the Debug Log's transcribe entry now records chunk count and per-chunk timing

* no user-visible change: local Gemma/Qwen engines now go through a shared memory check and one-at-a-time gate, and the Debug Log records why the previous run ended — same fix as Shelf Snap

**Local transcription** — on-device Whisper transcription no longer gets stuck on "Transcribing…" forever:
* audio decoding and the native Whisper decode step each now fail with a clear timeout instead of hanging indefinitely if the device's media decoder or the on-device model never returns
* tapping Cancel during a local transcription now actually stops it and marks the recording as failed, instead of silently doing nothing
* the recording notification now stays visible and shows "Transcribing…" through the whole transcription phase instead of disappearing the moment recording stops, so a transcription in progress is never invisible or unprotected in the background — this also means swiping the app away no longer leaves a stuck transcription silently running

**Transcribing footer** — the "Transcribing…" footer no longer leaves a dead strip of untappable UI below it: * it now properly resizes the screen instead of floating on top of it








































## 1.53.3 (2026-09-04)

### Features

### Improvements

**Local AI** — generation now stays responsive while models load and run:
* model setup and inference move off the main thread
* local generation reports a clear timeout instead of hanging indefinitely

**Local models** — the small-model catalog changed:
* Gemma 3 1B and Gemma 3 270M are no longer offered — their generic (non-chip-specific) download requires accepting Google's license, which a direct link can't do
* Qwen 3 0.6B and SmolLM2 360M take their place as fast, low-RAM options

### Fixes

* no user-visible change: fixed a ktlint import-ordering violation in two local-ai files — caught by CI before merge, so this never shipped

* no user-visible change: fixed two bugs in this PR's own new streaming/cancellation code — multi-chunk responses were truncated to their last streamed fragment, and cancelling a caller mid-generation left native generation running — caught by review before merge, so neither ever shipped









































## 1.53.2 (2026-08-31)

### Features

### Improvements

### Fixes

* no user-visible change: added a shared `SharedCredentialId.FIRECRAWL` entry for Shelf Snap/PriceDrop's new Firecrawl page reader — Scrybe has no Firecrawl feature and ignores this credential










































## 1.53.1 (2026-08-27)

### Features

### Improvements

**Models tab** — Storage now links straight to File Manager:
* tap the link under Storage to see every installed model file
* File Manager gained a new "AI Models" section listing them

### Fixes

**Models tab** — a long model name no longer wrecks its own row:
* Whisper Base's size text ("~290 MB") wrapped one character per line
* the model name now truncates instead of squeezing its neighbor

* no user-visible change: File Manager's new model-file scan now runs off the main thread, avoiding a possible freeze on a large model directory

* no user-visible change: the Models tab no longer resets to Configuration after a round trip through the new File Manager link

* no user-visible change: fixed a Kotlin compile error in the shared `LocalModelPanel` row-squeeze fix (a stray import shadowed `Modifier.weight()`) — caught by CI before merge, so this never shipped











































## 1.53.0 (2026-08-25)

### Features

**Favorite recordings** — star any recording to mark it:
* star icon on the home list and inside the session screen
* stays in sync between both places

**Per-speaker transcript rows** — transcript now shows one row per utterance:
* colored speaker avatar and a timestamp per row
* tap a row to seek playback to that moment
* tap the avatar or name to open speaker management
* merge two speaker labels there to fix a diarization split

### Improvements

**Models tab** — one Import button instead of one per model:
* pick a file and it's matched to the right model automatically
* an unrecognized file opens a picker instead of failing silently
* Storage list now expanded by default, right below Import

* no user-visible change: removed the unused `feature:history` module, dead since bottom navigation was dropped in favor of the single-screen Capture home

### Fixes

**Cancel transcription** — tapping the X now actually stops it:
* previously nothing happened until decoding finished — cancel silently failed
* toast now shows "Cancelling…" immediately so a tap is never invisible
* now takes effect within seconds instead of never or eventually












































## 1.52.0 (2026-08-23)

### Features

### Improvements

**Models tab** — view and manage on-device model storage:
* shows every installed and leftover file with its exact size and the on-disk storage path
* clears bytes left behind by a removed model option, or a failed download/extraction nothing else could ever find or delete, with a confirmation before deleting
* Import lets you install a model from a file you already have (e.g. downloaded on a computer) instead of downloading it again in-app

### Fixes

**Whisper downloads** — no longer leak storage or corrupt state on a failed extraction:
* a corrupt archive, low memory, or the app getting killed mid-extract left the archive and a half-written model behind forever, unreachable by the delete button
* the half-written model could even be reported as ready to use
* extraction now writes to a temporary location and only replaces the real model once it fully succeeds
* leftovers are cleaned up automatically, and the delete button also clears a pre-existing leak from before this fix
* no user-visible change: fixed a Kotlin compile error in the shared `LlmModelDownloadCoordinator.importFrom()` (type-inference and cross-module smart-cast issues) — caught by CI before release, so this never shipped













































## 1.51.0 (2026-08-16)

### Features

### Improvements

**Crash recovery** — a one-time dialog on next launch if local transcription crashed:
* previously a native crash failed completely silently, with no way to tell it had even happened
* the dialog names what was running and links straight to the Debug Log

### Fixes

* fixed a crash on every local-transcription inference with the Whisper Medium model — it hardcoded int8-quantized model filenames, but sherpa-onnx's release only ships int8 encoder/decoder pairs for Tiny/Base/Small; Medium only has fp32 files, so the native model load aborted the app outright with no catchable error. Now falls back to the fp32 filenames when the int8 variant isn't present.
* no user-visible change: `LlmModelDownloadCoordinator.anyReady()` (shared with Shelf Snap/PriceDrop) gained an optional filter predicate, needed for a Shelf Snap vision-model crash fix — Scrybe's own callers are unaffected since the new parameter defaults to matching any model, same as before.














































## 1.50.0 (2026-08-11)

### Features

**On-device models** — Gemma 3 1B, Gemma 3 270M, and Qwen 3 1.7B added:
* Gemma 3 1B is a good default for lower-RAM devices
* Gemma 3 270M is the smallest/fastest option, for constrained devices
* Qwen 3 1.7B is a different model family entirely — an alternative if Gemma doesn't work well

**AI configuration** — downloads move to their own Models tab:
* a new "Models" tab lists every on-device model (Whisper, Gemma, Qwen) with Download/Delete in one place, instead of scattered across each feature
* each feature's Local option now just picks between models already downloaded
* picking Local with nothing downloaded yet shows a warning with a link straight to the Models tab

### Improvements

**Debug log** — on-device model downloads now show up, including failures:
* a failed download (a bad URL, a network drop, a checksum mismatch) previously only showed as an inline error chip in AI configuration, with no other record of it
* every download attempt — success or failure, Gemma or Whisper — is now logged

### Fixes

* removed the Gemma 3n on-device model option added in 1.49.0 — confirmed on a real device to fail with HTTP 401, since its HuggingFace repo gates the actual file behind a license click-through no matter the filename; re-added once a working unauthenticated source exists















































## 1.49.1 (2026-08-10)

### Features

### Improvements

**Transcription progress toast Cancel button** — now stops the actual work, not just the wait:
* the in-flight network request is now aborted, not left running to completion in the background
* the cancelled session's status resets so it's immediately retryable, instead of staying stuck as "in progress"

**Debug log** — old crash and AI-call history now carries over on upgrade:
* previously the switch to the merged Debug log left pre-upgrade entries stranded and invisible
* now migrated in automatically the first time the app launches after upgrading

### Fixes

* fixed the Gemma 3n on-device model download added in 1.49.0 — it pointed at the wrong file name and always failed instead of installing
















































## 1.49.0 (2026-08-10)

### Features

**Transcription progress toast** — now has a Cancel button:
* stops the transcription in progress, and anything still queued behind it
* previously there was no way to stop one once started

**On-device model** — Gemma 3n E2B/E4B added alongside Gemma 4:
* try this if Gemma 4 crashes or freezes on your device
* an older, more battle-tested runtime pairing, at somewhat lower quality

**Settings** — Crash log and AI call log merged into one Debug log:
* crashes, AI calls, and service calls now show as one chronological timeline
* filter chips narrow the view to just crashes, AI calls, or services
* Share now exports whatever's currently visible, filtered or not

### Improvements

* bumped the on-device LLM runtime (litertlm-android) to 0.15.0 — its changelog includes a fix for re-entrancy issues on concurrent engine initializations, relevant since some local-AI paths construct more than one engine at once

### Fixes

**Transcription progress toast** — no longer sits with an oversized gap at the bottom:
* trimmed the extra margin below the toast so it sits closer to the screen edge

* fixed a release-build compile failure in AI configuration — a missing import broke the model-picker dialog (no visual change)
















































## 1.48.0 (2026-08-08)

### Features

**AI call log** — every entry now shows how long the call took:
* transcription, diarization, and insight calls, local and cloud alike
* makes it possible to see whether local transcription is actually slower

### Improvements

* Shared: retriggered CI for all three apps after a GitHub Actions billing gap (no functional change)

### Fixes

**Transcription progress toast** — now follows the app's actual theme in dark mode:
* it used a fixed inverted color regardless of light/dark mode
* looked like a light popup even with the app set to dark mode
* now uses the same surface color as the rest of the screen


















































## 1.47.0 (2026-08-06)

### Features

### Improvements

### Fixes

**Local transcription** — recordings over 30 seconds now fully transcribe:
* only the first ~30 seconds of any recording was ever transcribed
* the model's fixed 30s window silently discarded the rest
* often produced a short "(mumbling)"/"(music)"-style result, no error shown
* long recordings are now split into chunks and transcribed in full

**Recording** — the saved audio file is no longer at risk from realtime streaming:
* file recording and the realtime stream opened the mic at the same time
* some devices mute whichever of the two opens the mic second
* could silently degrade the saved file, breaking every transcription path
* file recording now starts first; streaming only opens once it's running

* Shared: local-ai's vision-backend config no longer leaks a third-party type across the module boundary



















































## 1.46.5 (2026-08-04)

### Features

### Improvements

**Transcription** — a status toast now shows progress:
* slides up from the bottom while a recording is being transcribed
* shows which recording, and how many more are queued behind it

### Fixes

**Local transcription** — no longer freezes the app ("isn't responding"):
* manually retrying, batch transcribing, or the detail-screen button could freeze the app
* each ran the on-device model on the main thread
* now runs in the background instead, like auto-transcribe already did

**Local transcription** — stereo recordings now transcribe correctly:
* audio was always decoded as if mono, even when stereo
* stereo got scrambled into noise the model couldn't recognize
* result: a "successful" but wrong, near-empty transcript, no error shown
* now downmixes to mono first




















































## 1.46.4 (2026-08-04)

### Features

### Improvements

**Settings** — new crash log near the app version/privacy info:
* every app crash is now captured automatically, in full — not just a one-line error banner
* view or share the full stack trace right from Settings, no computer or adb needed

### Fixes

**Local transcription** — no longer crashes on longer recordings:
* anything past a minute or two could hit an out-of-memory error
* the decoded audio was buffered inefficiently; now uses a packed byte array

**On-device models** — starting a Gemma download no longer crashes the app:
* a required manifest declaration for the download's background service was missing
* affected every attempt, from the very first tap

* fixed a CI lint failure — the app module referenced a WorkManager-internal class in its manifest without a direct dependency lint could resolve it against (no visual change)





















































## 1.46.3 (2026-08-02)

### Features

### Improvements

**AI Config** — new crash log:
* every app crash is now captured automatically, in full — not just a one-line error banner
* view or share the full stack trace right from Settings, no computer or adb needed

### Fixes

* local transcription of anything longer than a minute or two could crash with an out-of-memory error — the decoded recording was buffered into a `List<Byte>`, which stores one boxed reference per byte (8+ times the memory of the raw audio) instead of a packed array





















































## 1.46.2 (2026-08-02)

### Features

### Improvements

**On-device models** — downloads are far more resilient:
* Gemma and Whisper downloads resume after a dropped or stalled connection, instead of restarting from scratch
* both retry automatically instead of failing on the first hiccup
* both check free storage before starting and clean up abandoned partial files
* a failed download gets a Discard action next to Retry
* Gemma downloads keep going through screen-off or backgrounding, with a progress notification

* Gemma model download/state-tracking logic moved into a shared coordinator used by Shelf Snap and PriceDrop too, replacing three near-identical copies (no visual change)
* fixed a build failure — the on-device download module's dependency on its shared library needed to be `api`, not `implementation`, since `LocalModelManager` publicly implements a type from it that Settings' module also references (no visual change)

### Fixes

* an interrupted model download could previously be misreported as fully installed and ready to use, since only file existence was checked, not completeness
* local transcription now logs to the AI Call Log like every other provider — previously an on-device transcription made no network call, so nothing was ever recorded and a run looked identical to one that never fired, regardless of which local model was selected
* local transcription now actually produces text instead of silently completing with nothing — the decoded audio was always handed to the on-device model as if it were 16kHz regardless of the recording's real sample rate (8-48kHz, user-configurable), so the model heard badly distorted audio and returned an empty result with no error























































## 1.46.1 (2026-07-29)

### Features

### Improvements

* Gemma 4 downloads are now checksum-verified against a known-good hash (no visual change)
* the on-device engine and model spec moved to shared modules Shelf Snap/PriceDrop now use too (no visual change)
* fixed a build error in the shared local-AI module — a nonexistent `.text` property on the model response (no visual change)
* fixed a stray blank line ktlint flagged in the on-device model manager (no visual change)
* bumped the repo's Kotlin/KSP toolchain to 2.3.0 everywhere — required to compile against the on-device engine's litertlm-android dependency, whose newer releases all ship Kotlin metadata older compilers can't read (no visual change)
* bumped Hilt to 2.58 — 2.51.1's Gradle plugin couldn't find KSP's task class once KSP moved to 2.3.0; 2.58 is the newest release that still supports this repo's AGP 8.7.3 (2.59+ requires AGP 9) (no visual change)
* removed a stale `ksp.useKSP2=false` setting that broke the build once KSP 2.3.0 dropped KSP1 entirely (no visual change)
* bumped Room to 2.8.4 — 2.6.1 predates Room's KSP2 support and crashed under KSP 2.3.0 (no visual change)
* release workflow's version bump changed to patch, matching Shelf Snap/PriceDrop (no visual change)

**On-device LLM engine switched to LiteRT-LM** — MediaPipe, the previous engine, is Google's maintenance-only API:
* local model is now Gemma 4 (E2B / E4B) and downloads in-app, one tap
* on-device transforms use a real system-prompt turn, improving instruction-following

### Fixes
























































## 1.46.0 (2026-07-23)

### Features

### Improvements

**Screen margins** — content now sits closer to the screen edges:
* the outer margin tightened from 16dp to 12dp across every screen for more usable width

### Fixes

























































## 1.45.0 (2026-07-22)

### Features

### Improvements

### Fixes

* Internal: shared chip row no longer over-expands in bounded parents (no visible change here; Scrybe's chip rows scroll)


























































## 1.44.0 (2026-07-21)

### Features

### Improvements

### Fixes

* Internal: CI now supports manual dispatch, matching Shelf Snap/PriceDrop



























































## 1.43.0 (2026-07-19)

### Features

### Improvements

**Calmer first run** — shared first-run behavior tightened across TwoBits apps:
* the welcome popup is gone; What's New starts with the next release
* shared empty-state component gains optional action buttons

**Location tagging** — now opt-in:
* the toggle defaults off for new and untouched installs

**Filter chips** — rows now fade at the edges instead of clipping:
* home, history, and task filters share one scrolling chip row
* the fade signals more options are offscreen

**Session detail** — the AI Notes tab now offers the next step:
* a Transcribe button appears when there is no transcript yet
* the hint names Post-process once a transcript exists

**Export files** — now actually exports to Obsidian when a vault is set:
* previously choosing a vault saved the link but nothing ever used it

### Fixes

**Settings** — removed non-functional Calendar/Slack/Notion rows:
* these were static text with nothing behind them, not real buttons

**Settings** — location permission is now requested only from the toggle:
* opening Settings no longer auto-fires the system location dialog
* an inline Grant hint appears when tagging is on without permission

**Tags** — comma-separated tags no longer stick together:
* "research,roadmap" now loads as two tags, not one chip
* pasted comma or semicolon lists split when saving

* History cards no longer show a flat placeholder waveform line



























































## 1.42.0 (2026-07-14)

### Features

### Improvements

* Shared: Codex now validates the sibling Worker workspace and PriceDrop discovery contracts (no visual change)

### Fixes





























































## 1.41.0 (2026-07-13)

### Features

### Improvements

* Codex and Claude now share deterministic local emulator navigation and visual regression tooling (no visual change)

### Fixes






























































## 1.40.0 (2026-07-12)

### Features

### Improvements

* internal: `shared/design`'s `CollapsibleProviderRow` gained a `summary` param, a compact requirement-dot indicator, and a new `ProviderInfoSheet` companion component — no Scrybe-visible change (Scrybe doesn't use this component's requirement indicator)

### Fixes































































## 1.39.0 (2026-07-11)

### Features

### Improvements

* internal: `shared/design`'s `CollapsibleProviderRow` gained an optional requirement tag and `shared/secure-store`'s `SharedCredentialId` gained a `SERPER` entry for Shelf Snap/PriceDrop's BYOK work — no Scrybe-visible change

### Fixes
































































## 1.38.0 (2026-07-10)

### Features

### Improvements

**Settings** — reorganized into clearer sections:
* Profiles now lives in Recording setup, alongside recording types, people, and AI configuration
* Recording behavior and feedback settings are combined into one section
* Send to app is now part of Integrations; File Manager is now part of Storage

### Fixes

































































## 1.37.0 (2026-07-10)

### Features

### Improvements

### Fixes

**Missing waveforms** — imported and older recordings get them back:
* recordings without stored waveform data are backfilled from audio on launch
* recovered and imported recordings now generate their waveform right away
* rows show a thin baseline until their waveform is ready


































































## 1.36.0 (2026-07-10)

### Features

### Improvements

**Waveform envelope** — bars replaced with a smooth shape:
* recording, list rows, and playback now share one mirrored envelope look
* resolution follows the view width, so short and long recordings scale fluidly
* playback keeps speaker colors, progress shading, and tap-to-seek

### Fixes



































































## 1.35.0 (2026-07-10)

### Features

**Recording types** — manage them from Settings:
* new Settings → Recording types screen lists all your custom types
* rename a type, change its icon, or relink its transform profile
* deleting still safely turns that type's recordings into Journal recordings

**Session header** — type and location are now editable:
* tap the type chip to move a recording to another mode or custom type
* tap the location chip to edit or clear the place label — or add one
* the marker/speaker legend button now sits inline with this header row

### Improvements

**Spoken languages** — a new AI configuration setting:
* name the languages you speak (e.g. "English, Korean")
* they're passed to transcription so multilingual recordings keep each language
* naming languages works far better than the generic keep-original instruction alone

**Recording details** — quieter diagnostics:
* the transcription & diarization details card is now fully collapsed by default
* the raw model response was removed — the AI call log covers troubleshooting

### Fixes

**List waveforms** — no more dotted gaps:
* short recordings drew periodic dots where downsampling left empty bars
* every bar now covers at least one audio sample

**Mode picker** — nothing hidden off-screen anymore:
* the sheet scrolls and respects the navigation bar, so Start recording stays visible
* the new-type dialog scrolls, keeping Create reachable with many profiles

**Playback controls** — speaker button matches its neighbours:
* switched to the outlined style so its visual weight matches the skip buttons




































































## 1.34.0 (2026-07-09)

### Features

**Custom types** — now first-class recording types:
* pick an icon when creating a type — shown in the mode picker and session badges
* custom types render as full mode cards, matching the built-in modes
* delete a type from the mode picker; its recordings safely become Journal recordings

### Improvements

**Waveforms** — clearer at every size:
* quiet recordings no longer render near-flat — bars are peak-normalized
* capture and history rows now share one waveform style with amplitude-tinted bars
* the live recording meter uses perceptual loudness shaping

**Playback card** — cleaner layout:
* the speaker button now sits with the playback controls, all centered
* topic, sentiment, and speaker legends moved into an info button above the waveform
* tap a speaker inside the legend to assign a person, as before

**Transcription** — multilingual recordings stay multilingual:
* each utterance is kept in the language it was spoken in — no more translating
* applies to live transcription and gpt-4o batch transcription

### Fixes





































































## 1.33.0 (2026-07-09)

### Features

### Improvements

### Fixes

**AI features source** — no longer inherits the old pre-split provider setting:
* installs that once used local transcription had speaker ID, insights, auto-rename, tags, and clustering silently running on-device
* with no on-device model installed, those features produced nothing — with no error shown
* AI features now go local only when explicitly set to Local

**AI source selectors** — now always show the stored setting:
* previously captured once before settings loaded and never re-synced
* the screen could show BYOK while the stored source was actually Local

**Speaker identification** — failed runs now report real errors:
* a missing on-device model no longer reads as "No distinct speakers were detected"
* an empty assignment response fails visibly instead of labeling everything one speaker
* the AI call log records when a run was routed on-device

**Speaker ID & insights** — restored results that token limits silently emptied:
* the assignment and insight models spend output tokens on internal reasoning
* the cost caps added in v1.26.0 were often exhausted before any answer was written
* both calls now use terse reasoning, with budgets sized to the job
* word timestamps now reach the assignment prompt — they were parsed from the wrong field

**API call estimate** — the per-session card now counts everything:
* adds the 2 speaker-identification and 2 insight calls when those features are enabled
* previously only transcription and transforms were shown






































































## 1.32.0 (2026-07-08)

### Features

**AI call log** — Settings → AI configuration's debug toggle (renamed "AI call debug") now records every AI request/response — transcription, diarization, and insights, not just diarization — with a new "View AI call log" screen showing what was called, whether it succeeded, and a short redacted summary of the response or error. Never logs raw audio or full transcript/prompt text.

### Improvements

* internal: diarization's Whisper verbose-transcription call is now recorded to the AI call log on both success and failure — previously a failure there was invisible everywhere except Logcat, since the per-session diarization debug card only ever gets written after that call already succeeded
* internal: a transport failure (timeout, no connectivity, TLS error) in the speaker-assignment call now correctly fails the whole diarization run again, instead of being caught for debug-log recording and silently defaulting every segment to a single speaker

### Fixes







































































## 1.31.0 (2026-07-07)

### Features

### Improvements

### Fixes

* internal: fixed the realtime session-configuration message to match OpenAI's current (GA) schema — the Realtime API Beta this was originally built against was retired, and the old flat config shape was being rejected almost immediately after connecting; v1.30.0 shipped with the old (broken) shape, so live streaming didn't work in that release
* internal: the realtime session-update and audio-append messages were missing their required "type" fields and audio format/VAD config in transit — the shared JSON serializer doesn't encode default-valued properties, so those fields were silently dropped even after the GA schema fix above; every field is now passed explicitly instead of relying on a default








































































## 1.30.0 (2026-07-05)

### Features

**Live transcript while recording** — Pro and BYOK users now see the transcript grow in real time during recording instead of only after you stop (Local-tier users are unaffected — no live preview is available for that tier, and the capture screen tells you so). If the live connection drops mid-recording, the screen falls back to today's "will transcribe after you stop" message and the save-time transcript still completes normally — nothing is lost.

### Improvements

**Internal: shared section-card components** — Settings and AI configuration screens now use shared `AppLabeledSectionCard`/`AiSectionCard`/`AppEmptyState` components instead of a private near-duplicate implementation in each app, so the two screen styles (flat cards for Settings, elevated cards for AI config) are now byte-identical across Scrybe, Shelf Snap, and PriceDrop rather than three subtly different implementations
* internal: added a raw-audio capture path (`AudioRecord`-based) alongside the existing file recorder, laying groundwork for upcoming real-time transcription; not wired into any recording flow yet, no behavior change
* internal: added a WebSocket client for OpenAI's Realtime API transcription streaming, routed through the same Pro/BYOK endpoint resolver as batch transcription; not wired into any recording flow yet, no behavior change
* internal: the recording service now attempts a live realtime transcription stream (Pro/BYOK only, gated on the auto-transcribe setting) alongside the file recording — when it succeeds, the streamed transcript is saved directly and the post-stop batch transcription call is skipped, avoiding double-billing for the same recording; falls back to today's batch flow whenever streaming wasn't available or the connection dropped mid-recording. No UI surface yet — live transcript display is a follow-up phase; needs live-device verification before this is relied on (see PR description)
* internal: a realtime stream that drops mid-recording now correctly discards its partial transcript and falls back to the full post-stop batch transcription, instead of silently saving a transcript truncated at the point of the drop
* internal: pausing a recording now also pauses the live realtime transcript stream, so audio spoken while paused (which the saved file already omits) can no longer leak into the final transcript

### Fixes

**What's New — bold formatting** — item titles in the full What's New screen (Settings → What's New) now render bold, matching the automatic popup — previously only the popup applied bold weight to item titles, so the two "unified" surfaces looked inconsistent
**Internal: What's New last-seen key** — standardized on the same DataStore key name/type Shelf Snap and PriceDrop use, with a one-time migration from the old key so existing users don't see a spurious re-prompt of the popup









































































## 1.29.0 (2026-07-03)

### Features

### Improvements

**What's New popup** — now renders the same polished, topic-grouped changelog formatting (bold topic rows with sub-bullets) as the full Settings → What's New screen, instead of a flatter list
**Internal: What's New popup** — de-duplicated the popup's version-tracking and changelog-loading logic into a shared `WhatsNewPopupCoordinator`
**Settings screen** — the Pro card and About/What's New/Privacy section now use shared design-system components, matching Shelf Snap and PriceDrop
**Internal: credential card** — fixed a shared bug where the "Connected" badge was tied to session-only validation state instead of whether a key is saved (Scrybe's own credential UI is unaffected — it already derived "Connected" from the saved key)

### Fixes

**Recent-sessions list** — no longer disappears from the capture screen while a recording is in progress or right after cancelling; starting or cancelling a recording was replacing the whole screen state with a fresh default instead of updating just the recording-specific fields
**Custom recording types** — a recording started from a custom type now shows its real name (mode badge, "Stop — process as …" button, and the live-transcript status line) instead of silently displaying as "Journal"
**"Stop, save raw transcript only"** — now actually skips the linked transform profile; it previously ran the exact same stop path as the primary "Stop — process as …" button and always applied the transform anyway
**Live-transcript panel** — now shows how the recording will be processed while it's still active (e.g. which profile it'll auto-transform into) instead of a generic "will appear here" placeholder










































































## 1.28.0 (2026-07-02)

### Features

### Improvements

* internal: introduced the shared `local-models` and `pro` core modules (on-device model specs/state and managed-Pro policy contracts) that Scrybe will consume to unify local-model and Pro handling across TwoBits apps (no behavior change yet)
* internal: extended the shared `ProTierCard` (badge / price note / accent / compact comparison layout) and added shared Pro usage, spend-cap, and BYOK-note cards for the upcoming unified Pro screen (no behavior change yet)
* internal: Scrybe's on-device Whisper and Gemma models now implement the shared `LocalModelSpec` contract and the local-model download/import flow uses the shared `LocalModelState` type (Absent/Acquiring/Ready/Error); no change to local transcription or transforms behavior
* the Pro screen now shows the managed monthly spend cap and the real per-feature allowances (replacing the placeholder "this month's usage" numbers), and the plan tiers use the shared design component
* the BYOK note now uses the shared wording making clear your key is used directly from the device and never routes through TwoBits managed infrastructure or your Pro allowance
* internal: the AI configuration screen's Local/BYOK/Pro segment controls for Transcription and Transforms now hold the shared `ExecutionMode` type instead of raw strings, so the compiler enforces all three modes are handled everywhere the segment is read; no change to persisted settings or behavior
* internal: fixed a `:core:model` build-script bug where the `local-models` dependency was declared with `api(...)`, a configuration that requires the `java-library` plugin this pure `kotlin.jvm` module doesn't apply; switched to `implementation(...)` since consumers already declare their own direct `local-models` dependency
* internal: fixed a CI build failure (`:core:datastore:compileReleaseKotlin` — "Cannot access LocalModelSpec which is a supertype of LocalGemmaModel/LocalWhisperModel") by adding the missing direct `local-models` dependency to `:core:datastore`, which uses those types as parameter types in `setLocalGemmaModel`/`setLocalWhisperModel`

### Fixes











































































## 1.27.0 (2026-06-28)

### Features

### Improvements

* the per-profile model override and the AI-draft model picker are now hidden in Pro mode (the managed service picks the model); they appear only when a BYOK OpenAI key is configured
* internal: the shared credential registry's SerpAPI entry was renamed to SearchAPI.io (no behavior change in Scrybe)

### Fixes

* Pro routing now refreshes subscription status on a cold start, so Pro users who haven't opened Settings no longer get "No API key configured" — the request correctly routes through the managed proxy
* a failed subscription refresh at cold start is now retried on the next request instead of staying on Free for the session, so a transient launch-time network error no longer forces a Pro user onto the BYOK path












































































## 1.26.0 (2026-06-27)

### Features

### Improvements

**Cost control — transcription model and transform caps:**
* default cloud transcription model changed to GPT-4o mini Transcribe ($0.003/min, was Whisper 1 at $0.006/min)
* GPT-4o mini Transcribe and GPT-4o Transcribe added as selectable models in Settings
* all LLM transform calls (summarize, tasks, tags, rename, cluster, search, diarization, sentiment, topics) now have explicit output-token caps, preventing unbounded cost on verbose responses

**Scrybe Pro — managed routing now active:**
* Pro subscribers' transcription, transforms, diarization, and insight requests now route through the TwoBits managed proxy (api.twobits.app); your own OpenAI key is no longer required on Pro
* in Pro, the model for each AI feature (transcribe, draft, diarization, insights, etc.) is now chosen by the managed service, so we can tune quality and cost without an app update; BYOK (Free) still uses your selected model
* Scrybe Pro is now its own independent subscription (scrybe_pro entitlement) — separate from Shelf Snap and PriceDrop Pro
* BYOK (Free) continues to call OpenAI directly with your stored key — unchanged

* shared credential-row component gained an optional cost-estimate slot (used by PriceDrop; no visual change in Scrybe)

### Fixes













































































## 1.25.0 (2026-06-25)

### Features

* **Bulk speaker re-identification** — the People screen's "Re-identify all" button now iterates every session with an audio file and re-runs speaker diarization sequentially

### Improvements

### Fixes

* **Bulk re-identification — preserve person assignments** — `reIdentifyAll()` and automatic post-transcription diarization now snapshot existing `personId` links before replacing speaker rows and restore them after, so manually assigned speaker identities are not lost when diarization re-runs














































































## 1.24.0 (2026-06-25)

### Features

* **Transcript result panel** — after a recording stops and auto-transcription completes, the capture screen keeps the active view open and shows the finished transcript inline; a "Done" button dismisses and returns to the session list
* **Shared: CollapsibleProviderRow setup guide** — the shared credential row component now accepts optional `setupHint` and `signupUrl` parameters; when present and no key is configured, the expanded row shows step-by-step setup instructions and a Sign up link (used by PriceDrop AI config; no visual change in Scrybe)
* **Credential security + cross-app sharing** — OpenAI key is now encrypted at rest using AndroidKeyStore AES-256/GCM; entering or changing the key in Settings automatically mirrors it to installed sibling TwoBits apps (Shelf Snap, PriceDrop); a missing local key is transparently read through from siblings on launch — no UI, no opt-in

### Improvements

* **Credential bridge** — the shared credential registry now covers all keys across the TwoBits suite (Brave, SerpAPI, Keepa, Couponlayer, Rainforest) in addition to OpenAI and Jina; Scrybe silently skips keys it doesn't use

* **Playback area** — removed the redundant seek slider below the waveform; tap or drag anywhere on the waveform to seek (playhead indicator visible); the marker legend (topics / sentiment) and time labels remain unchanged
* **Session metadata** — audio quality details now show as separate labelled rows (Format, Quality, File size) instead of a single cramped line; sample rate is displayed with one decimal place where needed (e.g. "44.1 kHz" instead of "44 kHz")
* **Profiles typography** — dialog and bottom sheet headings (AI Profile Draft, Review draft, Draft failed, New profile, Drafting profile) now use `titleMedium` instead of oversized `titleLarge`; removed unused internal `AiDraftModelInfoCard` composable
* **Custom type in-app help** — the "New recording type" dialog now shows a one-sentence explanation of what custom types do; each custom type button in the mode picker now shows the linked transform profile name (or "Plain transcript" if none), matching how standard modes show their output description

### Fixes

* **CaptureScreen build** — added missing `verticalScroll` import that caused a compile failure in release builds
* **Audio import** — MP3 and other formats that failed with "audio format may not be supported" now import correctly; metadata is read via file descriptor (more reliable across Android versions and codecs) and falls back to sensible defaults rather than blocking the import if metadata cannot be read
* **Custom recording types** — sessions recorded with a user-defined type are now stamped with mode `CUSTOM` (was `JOURNAL`); the history badge, mode filter chips, and waveform bar now use a secondary accent color and label icon to visually distinguish custom-type sessions from plain journal recordings
* **Import waveform** — imported audio files now generate a real waveform visualisation (amplitude over time via `MediaCodec` decode) instead of an empty bar; falls back gracefully to no waveform if decoding fails















































































## 1.23.0 (2026-06-24)

### Features

### Improvements

* **Format picker** — audio format in Settings now uses a dialog selector with a description of each codec (AAC, MP3, MP4, OGG, WAV, WEBM) instead of a cramped segmented-button row; the selected format's description is shown inline on the settings row

### Fixes

* **Settings build fix** — restored missing `SingleChoiceSegmentedButtonRow` / `SegmentedButton` / `SegmentedButtonDefaults` imports that were accidentally dropped when converting the audio format picker to a dialog; the Appearance / theme-mode segmented row uses them and would not compile
* **Profile draft error** — if the AI draft call fails, a "Draft failed" bottom sheet now appears with the error message and a Dismiss button; previously the error state was silent and the user was left looking at the profile list with no feedback
* **Profile review sheet** — added "Edit in full editor" button that opens the `ProfileEditorDialog` pre-populated with the AI draft so users can set the icon, color, mode, and other fields before saving
















































































## 1.22.0 (2026-06-23)

### Features

* **New profile unified sheet** — "New Profile" now opens a single bottom sheet combining manual and AI-draft creation: Name field, Prompt field, a tappable model selector showing the selected model name and description (opens a full picker dialog with all available models), "Draft with AI" primary button, and "Save profile" direct-save button
* **Animated drafting progress sheet** — while AI generates a profile, a 3-step progress sheet (Context extraction → Profile drafting → Self-critique) shows animated step indicators and a call counter; replaces the former inline spinner
* **Review draft sheet** — after AI finishes, an editable text area shows the generated prompt; a "3 calls · N tokens" chip shows token usage; a "Refine with AI" input lets the user iterate; "Save profile" commits the edited text directly
* **People screen — rich speaker cards** — each person now shows in a card with a color-coded avatar circle (initial letter), inline rename icon, session count / talk-time % / segment count stats, an animated progress bar, and direct Merge and Delete icon buttons (replacing the 3-dot menu)
* **People screen — Re-identify** — "Re-identify" button in the top-right opens a confirmation dialog for re-running speaker diarization across all sessions

### Improvements

* **AI draft model selection consolidated to creation screen** — the "Profile draft model" setting has been removed from Settings → AI Config; model selection now lives exclusively in the New Profile sheet where it's used, persisting the last selection across drafts
* Shared design: `CollapsibleProviderRow` added to `ProviderCredentialCard.kt` — a new composable for credential rows that collapse to a Connected or Not Configured badge (no changes to existing `ProviderCredentialCard` callers)
* `ProfileSuggestion` now carries `tokensUsed` populated from OpenAI response usage; the Review draft sheet displays the total token count
* `PersonDao` gains `segmentCountForPerson` and `talkRatioForPerson` queries for the People screen stat row

### Fixes

















































































## 1.21.0 (2026-06-23)

### Features

### Improvements

* Settings sections now use the shared gray uppercase section label (`AppSectionLabel`) rendered above the card — consistent with the design system spec and the other apps

### Fixes

* Profiles: profile card name and description text is now smaller (`titleSmall` / `labelSmall`) so all content fits on narrow screens without overflow
* Profiles: "New Profile" and "AI Draft" buttons no longer truncate their labels (e.g. "New Pro…") on narrow screens — reduced button content padding so the icon + full label fit
* AI credential rows (shared): status badge no longer wraps to two lines when the provider title is long — the badge stays on one line and the title ellipsizes instead


















































































## 1.20.0 (2026-06-22)

### Features

### Improvements

* shared design module gains a reusable per-provider credential card (`ProviderCredentialCard`) and `ProTierCard` — adopted by PriceDrop and Shelf Snap; no change to Scrybe behaviour
* README: added a "Custom recording types" guide (system prompt authoring, `{{transcript}}` placeholder, persistence); expanded Quick Start provider table with BYOK/Pro/local key-setup steps

**AI Profile Draft dialog** — tightened layout and removed redundant seed fields:
* "Seed name" and "Seed description" fields removed — the AI generates a name and description from the request; users refine via the refinement section after the first draft
* dialog title scaled down from `headlineSmall` to `titleLarge` for better proportion

**Live transcript panel** — the recording screen now shows a contextual panel during capture:
* pulsing microphone indicator while recording ("Transcript will appear when recording stops")
* spinner + "Saving and transcribing…" during the stop/save phase
* static message when auto-transcription is disabled in Settings

**Playback marker legend** — color-coded dot strips are now self-describing:
* a compact legend row appears below the dot strips when there is data to show (topics and/or sentiment)
* orange dot = Topics, green = Positive, grey = Neutral, red = Negative

### Fixes

* custom recording type name now displays correctly in the history badge — previously all custom-typed sessions showed "Journal" because `customTypeId` was not mapped into `RecordingSession` and the badge only read `RecordingMode`
* audio import now shows an actionable error ("Could not read file — format may not be supported") instead of a raw hex code when `setDataSource` fails
* imported recordings now prompt for a date before import, defaulting to the file's last-modified timestamp; the chosen date is used as the session's `createdAt` so history sort order is correct
* fix build: add `@OptIn(ExperimentalMaterial3Api::class)` to `ImportTimestampDialog` (DatePicker/DatePickerDialog APIs still experimental in the Compose BOM in use)



















































































## 1.19.0 (2026-06-22)

### Features

### Improvements

**Profile use count** — track and display how often each profile is used:
* "Used N×" caption shown on each profile card after at least one successful transform
* use count persists in the database (Room migration 14→15) and increments on every successful transform run

**Playback speed pill** — variable-speed audio playback:
* speed pill appears to the left of transport controls and cycles through 0.5×, 0.75×, 1×, 1.25×, 1.5×, 2× on each tap
* pill background switches to `primaryContainer` when speed is not 1× for at-a-glance visibility
* `AudioPlayer.setPlaybackSpeed()` implemented via `MediaPlayer.PlaybackParams` (API 23+, safe on minSdk 26)

### Fixes




















































































## 1.18.0 (2026-06-21)

### Features

### Improvements

* `scrybe/core/network` deleted; `OkHttpClient` and `Json` providers merged into `shared/network`; `core:transcription` and `core:transforms` now depend on `com.twobits.core:network` (resolved via composite-build substitution)

### Fixes

* shared/design Compose BOM updated to 2024.12.01 (was hardcoded 2024.06.00)
* shared scripts (manage-changelog.py, validate-manifests.py, ci-gradle-retry.sh) moved from apps/scrybe/scripts/ to repo-level scripts/ so all three apps reference a single copy
* CI and release workflows consolidated into reusable-build.yml and reusable-release.yml; per-app workflows are now thin callers (~1 400 lines of copy-paste reduced to ~600)
* scrybe-ci.yml build job inlined (was calling reusable-build.yml which doesn't exist on main yet; will re-wire once reusable-build.yml lands)
* shared/settings.gradle.kts now declares the version catalog so shared modules can use libs.* references
* shared/network, shared/common, shared/billing, shared/api-keys build.gradle.kts now reference the shared version catalog (libs.*) instead of hardcoded version strings





















































































## 1.17.0 (2026-06-19)

### Features

### Improvements

* migrated to shared `gradle/libs.versions.toml` version catalog across all three apps; upgraded Compose BOM to 2024.12.01, coreKtx to 1.15.0, lifecycleRuntimeKtx to 2.8.7, and navigationCompose to 2.8.5
* release workflow now uses `git rebase --autostash` so the changelog changes written by `promote-release` are preserved across the rebase instead of aborting it

### Fixes






















































































## 1.16.0 (2026-06-19)

### Features

**Pro** — standalone subscription screen:
* tier comparison: Try it / Pro / BYOK side-by-side
* plan picker: annual ($1.99/mo) or monthly ($2.49/mo)
* usage dashboard when Pro is active (transcription minutes, transforms, sessions)
* why Pro highlights and BYOK explanation

**AI Config** — call budget tracker:
* "API calls per session" card below the credential dock showing 1 call for transcription and 1–2 for transforms
* dot indicators (primary / secondary color) and a plain-language note per call type

**Profile AI draft** — model picker and agentic refinement:
* segmented model picker in the AI Draft dialog: GPT-5 mini, GPT-5 nano, GPT-5, GPT-5.4 (persists to preferences)
* "Refine with AI" section appears after a draft is generated — send a follow-up instruction to reshape the prompt without starting over

### Improvements

* purchase/restore logic now runs through a shared `PurchaseDelegate` in the shared billing module, removing duplicated billing orchestration across the apps
* removed the empty `TranscriptionWorkerPlaceholder` stub from the workers module

### Fixes

* Pro plan picker now passes the selected plan (annual / monthly) to the purchase flow — previously always initiated a monthly purchase regardless of selection
* "Manage subscription" on the active Pro card now opens the Google Play subscriptions page instead of doing nothing
* the "Orphaned" recording badge in File Manager is no longer rendered as a tappable chip























































































## 1.15.0 (2026-06-17)

### Features

**App Icon** — launcher refresh:
* updated the Android launcher icon to better reflect the app's intent

### Improvements

**Build system** — infrastructure and dependency upgrades:
* upgraded Kotlin to 2.0.21 and KSP to 2.0.21-1.0.25
* migrated to the Kotlin 2.0 Compose compiler plugin; deprecated `composeOptions` and `kotlinCompilerExtensionVersion` removed from all modules
* renamed `:core:common` module to `:core:base` to prevent naming collisions...
* added `x86_64` to ABI splits to support running the app on standard Android emulators
* sherpa-onnx is now downloaded via native Java I/O in `settings.gradle.kts` (Gradle initialization phase) rather than via curl, removing the curl system dependency while guaranteeing the AAR is present before any dependency resolution occurs

**Shared billing** — `BillingManager` and `SubscriptionRepository` expose `getAppUserId()` returning the RevenueCat app user ID, used by Shelf Snap to authenticate Worker proxy calls

**License** — dual-licensing setup:
* added standard GPLv3 license to both Scrybe and Shelf Snap apps to establish open source rights while preserving commercial/Pro distribution capability

### Fixes

* fixed Kotlin DSL "minus" operator error in `:service:recording` by correcting the Version Catalog accessor for `play-services-location` to `libs.play.services.location`
* fixed CI failure ("Could not find com.k2fsa:sherpa-onnx-android:1.13.0") — Gradle dependency resolution is a configuration-phase operation that runs before any task executes, so a task-level `dependsOn` cannot supply the AAR in time; the download is now performed unconditionally during Gradle initialization in `settings.gradle.kts`
* changelog enforcement now requires new `## Unreleased` bullets, not just a file touch — a cleanup-only edit no longer satisfies the pre-commit hook or CI check
























































































## 1.14.0 (2026-06-15)

### Features

### Improvements

**Recording** — back navigation and less-obtrusive status pill:
* pressing back (or the back arrow) while recording now shows the sessions list — the recording continues in the background via the foreground service
* returning to the recording view via the banner pill (or tapping "open") restores the full recording controls
* active-recording indicator replaced with a compact floating pill (pulsing red dot + elapsed time) instead of the full-width card that covered the top of every screen

### Fixes

* location tagging now works on Android 13+ — the API 33 `Geocoder.getFromLocation` callback is asynchronous but was being read before it fired, always returning null; fixed by suspending until the callback completes
* geocoder `onError` callback now resumes the coroutine with null instead of letting it hang until the outer timeout, so coordinates are still saved to the session even when reverse geocoding fails; corrected to use `Geocoder.GeocodeListener` (nested interface) instead of the non-existent `android.location.GeocodeListener`
* location capture timeout is now split: 5 s for the location fix, 3 s for geocoding — a slow or failing geocoder no longer causes the session to lose its coordinates
* location capture now falls back to `PRIORITY_HIGH_ACCURACY` when the balanced-power request returns no fix (e.g. cold start with no cached location)
* tapping the recording pill while already on the sessions list (minimized recording) now correctly restores the recording controls — previously the `launchSingleTop` navigate was a no-op and the lifecycle effect did not refire
* start FAB is hidden while a recording is minimized — previously it remained visible and tapping it could send a second ACTION_START to the foreground service while a recording was already in progress
























































































## 1.13.0 (2026-06-13)

### Features

**Custom recording types** — extend the mode picker with your own recording categories:
* tap "+ New type" at the bottom of the mode picker to create a named type with an optional default transform profile
* custom types appear in the mode picker alongside the built-in modes
* recordings captured with a custom type store the type ID; if a default profile is set, it auto-applies after transcription when auto-transcribe is on

**People management** — new screen accessible from Settings → Intelligence:
* lists all speaker profiles with session counts
* rename any person inline
* merge two people — all speaker assignments move to the target, source is removed
* delete a person with confirmation

### Improvements

**AI configuration** — model picker readability:
* cost label moved below the model subtitle rather than trailing the row — fixes extreme text wrapping (model names broken to one word per line) on the narrow AlertDialog layout
* cost label only shown when non-blank, so the Profile Draft model picker keeps its two-line rows clean

**What's New dialog** — structured release notes:
* multi-bullet entries now display as individual "• item" lines instead of a single dot-separated paragraph, making release notes easier to scan

**File Manager** — import audio from device storage:
* new "+" button in the File Manager toolbar opens the system file picker filtered to audio files
* selected file is copied into Scrybe's recordings folder and registered as a new recording ready for transcription
* orphaned recordings already present in the recordings folder continue to appear automatically with an Import button to register them

**Session playback** — waveform and indicator layout:
* waveform canvas height increased from 80 dp to 100 dp for a more prominent display
* sentiment dots (positive/negative/neutral) moved to a dedicated 14 dp strip below the waveform — no longer overlap the waveform bars
* topic/intent dots moved to a dedicated 14 dp strip above the waveform — no longer overlap the waveform bars
* seek bar track reduced from ~4 dp to 2 dp for a cleaner appearance; thumb size unchanged

**History** — alphabetical sort option:
* filter dialog sort section now includes "Name A→Z" to sort sessions by title

**Transcript editing** — pre-formatted with paragraph breaks:
* edit dialog now opens with the same sentence-level paragraph breaks and speaker labels that the read-only view shows, giving a clean starting point for edits

### Fixes

* File Manager imports now read duration, sample rate, bitrate, and channel count from the file using MediaMetadataRetriever — previously all four values were stored as zero, causing recordings to display as 0 sec with no cost or insight data
* File Manager imports now preserve the correct file extension for MP3 (audio/mpeg) and WAV (audio/wav) files — previously both were saved as .m4a, causing transcription to label them as audio/mp4
* AudioFormat enum extended with MP3 and WAV entries; exhaustive when expressions in AndroidMediaRecorder updated to handle both (mapped to AAC/MPEG-4 fallbacks — these formats are import-only and never used for live recording)
* delete person confirmation dialog title had Unicode curly-quote string delimiters (U+201C/D) instead of ASCII `"` — replaced so the file parses correctly
* deleting a person now clears their ID from all speaker segments before removing the person row — previously sessions kept stale personId references pointing to a nonexistent profile
* custom recording type ID no longer cleared when a stop/pause/resume command arrives — only ACTION_START updates the pending custom type, so auto-transform runs with the correct profile after stop
* back navigation no longer blocked during an active recording — the foreground service continues regardless of which screen is visible
* folder groups now remain visible while searching in folder mode; empty folders are hidden from results instead of collapsing to a flat list
* location tagging toggle moved from Intelligence to Recording section — it controls recording behaviour, not AI processing
























































































## 1.12.0 (2026-06-11)

### Features

### Improvements

**AI configuration** — unified model picker modal:
* "Transform model" row now opens a modal showing model name, supporting text, and cost — replaces the inline radio list
* "Profile draft model" modal upgraded to the same style showing name and description
* both pickers use a scrollable `AlertDialog` with radio buttons and consistent layout

**Diarization** — smarter speaker detection:
* removed the hard 0.8s gap gate — short gaps no longer prevent the model from switching speakers
* model now looks for conversational cues (questions, replies, discourse markers) to detect turns within shorter gaps
* added "Split" button per speaker in the speaker management sheet to manually split a segment at a given timestamp (MM:SS)
* added "Re-run identification" button at the bottom of the speaker sheet to re-run diarization on the existing transcript
* talk time and percentage displayed per speaker row (e.g., "2m 14s · 43%")

**Search** — capture screen visibility fix:
* search bar moved above the session list so it appears immediately when the search icon is tapped, regardless of scroll position
* search now also matches transcript preview text
* "no results" empty state shown when search returns zero sessions

**Search** — folder context in history results:
* session cards in History search results now show a folder chip (folder icon + name) so users know which folder each result belongs to

### Fixes

* fixed compiler error in speaker management sheet caused by nested lambda destructuring
























































































## 1.11.0 (2026-06-11)

### Features

### Improvements

**Settings** — design alignment:
* Profiles card moved directly below the Pro subscription card
* new Intelligence section groups AI configuration nav row and location tagging toggle
* location tagging toggle removed from Recording Behavior (now in Intelligence)
* AI Config subtitle updated to include "local models" in the feature list
* Profiles card description updated to mention "AI transforms + destinations"

**Capture** — design alignment:
* task nudge banner now uses primary container colors with a trailing arrow icon
* folder groupings no longer render while a search query is active; flat list shown instead

**Session detail** — design alignment:
* tabs replaced with underline-style indicator: 2 dp primary bottom border on active tab, no filled background
* seek bar added below the waveform for precise scrubbing: primary-colored track, glow-ring thumb
* transcript tab shows speaker color pills (colored 8 dp squares + labels) above the transcript when multiple speakers are detected

### Fixes
























































































## 1.10.0 (2026-06-11)

### Features

### Improvements

**What's New dialog** — structured release notes:
* update popup shows bold item titles with plain descriptions instead of raw flat bullets
* markdown code ticks and bold markers no longer leak into parsed release notes

**Navigation** — return to single-screen home:
* bottom navigation bar removed; Capture is the home screen again
* Settings opens from the top-bar gear, Profiles from Settings

**Settings** — reorganized menu:
* AI configuration card moved to the top, right after the Pro subscription card
* duplicate Auto-transcribe toggle removed; the Intelligence card is dissolved into Recording Behavior
* Recording Defaults renamed to Recording, Recording Automation to Recording Behavior
* Location tagging now lives with the other recording behaviors; Appearance moved below the recording sections

**Diarization** — debug mode for speaker identification:
* new "Diarization debug" toggle in AI configuration → Analysis
* session screen shows a debug card with raw speaker segments, timestamps, gaps, and the model's raw response
* verbose logging under the "Diarization" tag covers word timestamps, the LLM exchange, and merge decisions

### Fixes

* copying a transcript now copies what is shown on screen — paragraph breaks and speaker labels included
* diarization debug logs and persisted debug records now only written when the Diarization debug toggle is on — transcript content no longer stored or logged unconditionally
* model selection rows clamp long subtitles to two lines so the cost label stays aligned
























































































## 1.9.0 (2026-06-08)

### Improvements

**Settings** — privacy policy link in About section:
* new "Privacy policy" row opens the policy page in the browser

**AI configuration** — redesigned screen with shared design components:
* credentials panel now shows Save, Clear, and Test buttons side-by-side in the BYOK key field
* masked API key subtitle displayed in monospace when a key is set
* Pro/BYOK/Local source tabs redesigned as color-coded pills
* cloud transcription BYOK mode shows Whisper 1 / Whisper Large model picker with per-minute cost labels
* Gemma 3 1B and 4B GGUF models replace the previous Gemma 2 MediaPipe models; import a .gguf file from HuggingFace
* Whisper Medium model added to local speech-to-text options

### Fixes

* CI now builds assembleRelease so R8 minification runs on every PR, catching ProGuard stripping issues before they reach the release workflow
























































































## 1.8.3 (2026-06-06)

### Fixes

* fix R8 release build — add `-dontwarn` rules for commons-compress optional codec back-ends (XZ/LZMA via `org.tukaani.xz`, Zstandard via `com.github.luben.zstd`, Brotli via `org.brotli.dec`) that are absent from the bundled runtime; fix invalid `INSTANCE <fields>;` wildcard in serializer keep rule
























































































## 1.8.2 (2026-06-06)

### Improvements

**ProGuard** — broader rules for serialization and networking:
* covered kotlinx-serialization serializer companions, commons-compress SPI factories, and generic-signature retention for Retrofit — prevents potential R8 stripping of runtime-required classes

### Fixes

* fix release APK staging — glob changed from `app-release*.apk` to `app-*release.apk` so ABI-split filenames (`app-arm64-v8a-release.apk`) are matched correctly
























































































## 1.8.1 (2026-06-06)

### Improvements

**GitHub Actions** — release workflow trigger restriction:
* workflow no longer fires on PR CI completions — `branches: [main]` filter added to `workflow_run` trigger so it only activates when CI runs against `main`

### Fixes

* fix R8 release build — add `-dontwarn` rules for protobuf annotation types referenced by MediaPipe LLM inference library but absent from its bundled protobuf-lite runtime
























































































## 1.8.0 (2026-06-06)

### Improvements

**GitHub Actions** — CI trigger optimization:
* CI no longer fires duplicate runs — `push` trigger now restricted to `main` only; feature branches trigger CI exclusively via the `pull_request` event
























































































## 1.7.0 (2026-06-05)

### Features

**Session Playback** — PlaybackCard visual redesign:
* speaker colour palette updated to design tokens — signal blue `#89C7FF`, glow green `#88D7A8`, ember `#FFB695`, purple `#C6A0F6`
* centred transport controls (skip‑10s / play‑pause / skip‑10s) with `Arrangement.Center`
* waveform card height reduced to 80dp; `ScrybeSectionHeader` removed from playback

**Capture** — RecordingActiveView content area:
* recent-session mini-list replaces the empty spacer between the waveform card and stop controls
* each row shows mode badge, session title, duration, and status chip
* tapping a row navigates to that session while the recording continues in the background

### Improvements

**GitHub Actions** — release workflow validation:
* fail release workflow before commit/tag if keystore secret is invalid — early `Validate keystore secret` step catches bad base64 before any irreversible state is created; add `rebuild_for_tag` workflow_dispatch input to build and upload an APK for an existing tag after fixing secrets
























































































## 1.6.2 (2026-06-05)

### Improvements

**GitHub Actions** — keystore validation:
* fail release workflow before commit/tag if keystore secret is invalid — early `Validate keystore secret` step catches bad base64 before any irreversible state is created; add `rebuild_for_tag` workflow_dispatch input to build and upload an APK for an existing tag after fixing secrets
























































































## 1.6.1 (2026-06-04)

### Improvements

**GitHub Actions** — duplicate release prevention:
* add duplicate release prevention — `has-new-unreleased-since-tag` subcommand in `manage-changelog.py` compares current `## Unreleased` bullets against the last tag; both release workflows use this to skip releases when all bullets are already in a versioned section
























































































## 1.6.0 (2026-06-04)

### Improvements

**GitHub Actions** — consolidated CI/CD workflows:
* shared `reusable-validate.yml` for changelog and manifest validation; rename `android-ci.yml` → `scrybe-ci.yml` and `release.yml` → `scrybe-release.yml`; standardise signing secret names to `SIGNING_*` across both apps; add `workflow_dispatch` trigger to release workflows

**Documentation** — unified authoritative guides:
* merge `CLAUDE.md` into `AGENTS.md` as the single authoritative agent instruction file; update `README.md` to describe the TwoBits monorepo with both apps and the worker; fix stale `android-whispering` path references in `CONTRIBUTING.md`

**Build system** — standardised changelog location:
* move Scrybe changelog from repo root to `apps/scrybe/CHANGELOG.md` (matching Shelf Snap's `apps/shelf-snap/CHANGELOG.md`); update all CI workflow, pre-commit hook, manage-changelog.py, AGENTS.md, copilot-instructions.md, and codex skill references to new path; add per-app changelog gate in pre-commit hook covering both apps; fix `app/build.gradle.kts` changelog asset path accordingly

**Documentation** — per-app README files:
* create `apps/scrybe/README.md` with full feature table, recording modes, AI provider tiers, architecture diagram, module map, tech stack, and CI docs; expand root `README.md` into a TwoBits project overview covering design philosophy, privacy commitments, shared infrastructure, and monorepo layout; update `apps/shelf-snap/README.md` CI section to reference current workflow names
























































































## 1.5.0 (2026-06-04)

### Improvements

**GitHub Actions** — unified CI/CD setup:
* consolidate CI/CD workflows — shared `reusable-validate.yml` for changelog and manifest validation; rename `android-ci.yml` → `scrybe-ci.yml` and `release.yml` → `scrybe-release.yml`; standardise signing secret names to `SIGNING_*` across both apps; add `workflow_dispatch` trigger to release workflows

**Documentation** — monorepo migration and developer guidelines:
* unify documentation — merge `CLAUDE.md` into `AGENTS.md` as the single authoritative agent instruction file; update `README.md` to describe the TwoBits monorepo with both apps and the worker; fix stale `android-whispering` path references in `CONTRIBUTING.md`
























































































## 1.4.0 (2026-06-03)

### Features

**AI configuration** — vision model selector in Shelf Snap:
* add vision model selector for BYOK users in Shelf Snap — free-tier users can choose from GPT-4o, GPT-4o mini, GPT-5.4, GPT-5.4 mini, or GPT-4.1 mini for item photo analysis; selection persists in DataStore; Pro users continue to use the worker default

### Improvements

**Managed API Proxy** — backend validation:
* harden worker model validation — reject chat completions requests for any model not in the pricing table with HTTP 422 instead of silently falling back to gpt-5-mini pricing; prevents unexpected charges for newly added or expensive models

**Managed API Proxy** — spend tracking serialization:
* serialize worker spend tracking with Durable Objects — replace KV read-modify-write spend accounting with a SpendTracker Durable Object that atomically reserves budget before forwarding to OpenAI and settles to actual cost afterward; eliminates the race condition where concurrent requests could each read the same KV total and bypass the monthly spend cap
























































































## 1.3.0 (2026-06-03)

### Improvements

**Managed API Proxy** — vision pricing documentation:
* annotate worker vision support — gpt-4o and gpt-4o-mini entries in the Cloudflare Worker pricing table now carry explicit vision notes; image tokens are counted inside prompt_tokens by OpenAI so no separate billing path is needed
























































































## 1.2.0 (2026-06-03)

### Features

**Marketing** — TwoBits landing site:
* add twobits GitHub Pages marketing site — four-page static site in docs/ (index.html, scrybe.html, shelf-snap.html, privacy.html) copied pixel-faithfully from the Claude Design handoff; shared site.css with full design token system (DM Sans, dark palette, signal/ember/brand color scheme); pages workflow deploys to GitHub Pages on push to main; all inter-page links use clean URL-friendly filenames; covers landing, Scrybe product + Play Store listing, Shelf-Snap product + Play Store listing, Privacy data tables + FAQ

**Billing** — interceptor sheet:
* add ProGate composable to core:design — ModalBottomSheet paywall interceptor with two paths: “Go Pro” (purchase) and “Use your own API key” (navigate to settings); drop it anywhere an AI feature needs to be gated behind Pro or a BYOK key

### Improvements

**Managed API Proxy** — user spend caps:
* upgrade managed API proxy — rate-limited Cloudflare Worker now enforces a $2.00/month per-user spend cap tracked in KV; full GPT-5 and GPT-4.1 model pricing table (gpt-5-nano/mini/5/5.1/5.4/5.4-mini, gpt-4.1-nano/mini, gpt-4o/mini, whisper-1) synchronized with app model enums; vision calls via /v1/chat/completions billed correctly through prompt_tokens (image tiles counted server-side by OpenAI); streaming responses use include_usage injection to track token cost without buffering; spend keys auto-expire after 35 days

**GitHub Actions** — release trigger validation:
* fix Scrybe release stale check — release.yml now only considers itself stale when Scrybe-relevant files changed on main after the triggering commit; a concurrent shelf-snap version-bump push to main no longer suppresses a valid Scrybe release; push step retries with rebase to handle the concurrent-push race condition

**GitHub Actions** — CI validation alignment:
* align shelf-snap CI validation with Scrybe — shelf-snap-build.yml now runs changelog and validate jobs before building (validate-manifests.py --root apps/shelf-snap, manage-changelog.py validate + check-updated against apps/shelf-snap/CHANGELOG.md); shelf-snap-tag-release.yml replaces inline Python changelog promotion with manage-changelog.py has-unreleased-bullets + promote-release (skips release when no bullets, matching Scrybe's pattern); validate-manifests.py gains a --root argument so both apps reuse the same script; android-ci.yml updated to pass --root apps/scrybe explicitly; CLAUDE.md documents the shelf-snap changelog requirement

**GitHub Actions** — trigger paths and artifact collection:
* unify CI artifact output and triggers — android-ci.yml now uploads the Scrybe debug APK as a downloadable artifact and triggers on claude/** and copilot/** feature branches; shelf-snap-build.yml restructured to match Scrybe's single-Gradle-invocation pattern (lint + test + assembleDebug in one pass), drops redundant release APK build from CI (covered by shelf-snap-tag-release.yml on main), and reduces permissions to contents:read; all four shelf-snap workflows upgraded from setup-android@v3 to @v4 with explicit platform and build-tools package selection

**Build system** — cross-module AndroidX property support:
* fix composite build AndroidX property — add shared/gradle.properties with `android.useAndroidX=true` so the shared library modules (billing, design, etc.) resolve RevenueCat and Compose dependencies correctly; add pipefail to shelf-snap CI Gradle steps so build failures propagate correctly

**Build system** — SettingsScreen compilation error fix:
* fix SettingsScreen compile errors — add missing imports for CircularProgressIndicator, Spacer, and width used in the Pro subscription button; remove duplicate AutoAwesome import

**Build system** — AGP version pinning:
* align shelf-snap AGP to 8.7.3 — composite builds require a single AGP version across all included builds; shelf-snap was on 8.4.0 which conflicts with shared/ modules pinned to 8.7.3

**Build system** — KtLint compliance fix:
* fix BillingProviderModule KtLint violation — multiline BillingConfig(...) constructor call must start on a new line after the `=` operator per the multiline-expression-wrapping rule

**Theme** — shared typography and shapes system:
* migrate both app themes to shared design tokens — scrybe and shelf-snap now use TwoBitsTypography (DM Sans) and TwoBitsShapes from core:design; local Type.kt and Shape.kt become single-line aliases so existing symbol references continue to compile

**Theme** — shelf-snap dark mode:
* add ThemeMode support to shelf-snap — ShelfSnapTheme now accepts ThemeMode (SYSTEM/LIGHT/DARK) from core:design, matching scrybe's existing dark-mode architecture; wiring a settings toggle reads ThemeMode from DataStore

**GitHub Actions** — shared dependencies build triggers:
* both apps now rebuild when shared/** changes — android-ci.yml and shelf-snap-build.yml path filters now include shared/** alongside their respective app paths; shelf-snap tag-release also triggers on shared changes

**Build system** — standardized versionCode formula:
* align shelf-snap versionCode formula to scrybe — tag-release workflow now computes versionCode as major×1 000 000 + minor×1 000 + patch (e.g. 1.2.3 → 1002003) matching scrybe's formula; Play Store requires only monotonic increases so the jump from 2 is valid

**Billing** — Pro subscription integration:
* add Pro subscription tier — users can upgrade to Scrybe Pro ($1.99/month) via Google Play for managed OpenAI API access without requiring a personal API key; subscription status is surfaced at the top of the Settings screen

**Billing** — RevenueCat SDK wiring:
* add RevenueCat billing integration — core:billing module wraps RevenueCat Purchases SDK with a SubscriptionRepository and BillingManager providing subscription tier as a StateFlow; purchase, restore, and refresh flows are coroutine-based

**Build system** — core dispatchers and results module:
* add core:common shared module — Result<T> sealed interface, ReleaseNotesParser, AppDispatchers qualifier and enum, and a Hilt DispatchersModule providing IO and Default coroutine dispatchers under com.twobits.common

**Build system** — credentials manager shared module:
* add core:api-keys shared module — ApiKeyProvider interface, KeystoreApiKeyProvider (DataStore-backed, keyed by ProviderType), ApiKeyValidator, ApiKeyRouter (routes BYOK vs. managed Pro keys via api.twobits.app), ProUserIdProvider interface, and a Hilt ApiKeysModule under com.twobits.apikeys

**Build system** — networked operations client module:
* add core:network shared module — OkHttpClientFactory (configurable logging, AI-tuned timeouts), HttpErrorMapper for user-friendly HTTP error strings, and a Hilt NetworkModule providing a singleton OkHttpClient under com.twobits.network

**Build system** — design library core:
* add core:design shared module — DM Sans variable-font family, TwoBitsTypography (full Material 3 type scale), TwoBitsShapes (8/12/18/24/28dp radius scale), ThemeMode enum (SYSTEM/LIGHT/DARK), and shared Compose components: ApiKeyField, SubscriptionBanner, SettingsRow, ErrorCard, LoadingOverlay under com.twobits.design

**Rebrand** — monorepo unified marketing layout:
* rebrand monorepo to Two Bits — Cloudflare worker renamed to twobits-proxy, custom domain api.twobits.app configured in wrangler.toml, worker setup docs updated with deployment URL

**Build system** — monorepo code migration:
* migrate to monorepo — Shelf Snap app moved into apps/shelf-snap alongside apps/scrybe; all CI workflows unified under .github/workflows with per-app path filters; CLAUDE.md updated for monorepo layout

**Build system** — directory renaming:
* rename app directory from apps/android-whispering to apps/scrybe for clarity within the monorepo

**GitHub Actions** — automated Play Store assets build:
* release workflow now builds both APK and AAB (App Bundle) artifacts — AAB is attached to GitHub Releases for direct Google Play upload

**Settings** — billing banner display:
* settings screen surfaces Pro subscription card at the top with upgrade, restore, and error dismissal actions

### Fixes

**Billing** — monorepo composite billing consolidation:
* consolidate billing into shared core/billing module — BillingManager, SubscriptionRepository, SubscriptionTier, BillingConfig, and PurchaseCancelledException live once in core/billing under com.twobits.billing; both apps reference it via Gradle composite build (includeBuild); per-app Hilt BillingProviderModule supplies the RevenueCat key

**Billing** — Purchases SDK upgrade regression:
* fix BillingManager compile error — replace removed purchaseWith() with RevenueCat 8.x purchase(PurchaseParams, PurchaseCallback) API
