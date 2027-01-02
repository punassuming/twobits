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

## 0.29.1 (2027-01-02)

### Features

### Improvements

### Fixes

**Product page** — no more crash on open:
* the per-store price chart no longer crashes the app
* the whole tracked period fits the chart's width
* dots on each check drop once there are dozens
* a store with a single check still shows its dot

## 0.29.0 (2027-01-02)

### Features

### Improvements

* Shared: theme set up through the one TwoBits theme (no visual change)

### Fixes



## 0.28.2 (2027-01-02)

### Features

### Improvements

### Fixes

**Release files** — named by chip type:
* every APK's file name now says its chip type
* updaters like Obtainium then pick the file your phone runs




## 0.28.1 (2027-01-02)

### Features

### Improvements

**Smaller download** — a phone gets only its own engine:
* the APK is now built for phones with 64-bit Arm chips, which is nearly every phone in use, instead of one file that carried the AI engines for four chip types
* older 32-bit phones, Chromebooks and emulators have their own APK beside it on the release page

**Store searches** — results first:
* a store's search results are read before its menus and filters, so more of its products are checked

### Fixes





## 0.28.0 (2027-01-01)

### Features

### Improvements

* Under the hood: the shared app kit's item chat and photo grid were hardened for the newer apps; nothing changes here
* Under the hood: the shared app kit leaves listings priced in other currencies out of the newer apps' values; nothing changes here
* Under the hood: the shared AI client can send extra request headers, which the newer apps use for Pro; nothing changes here
* Under the hood: the shared item reader can also value things known only by name, for barcode scans; nothing changes here
* Under the hood: fixes in the shared app kit that the newer apps use; nothing changes here
* Under the hood: the shared agent loop can also run on models without tool calling, which the newer apps use; nothing changes here

### Fixes






## 0.27.0 (2027-01-01)

### Features

**Price history** — a line for each store you track:
* each store's latest price shows beside its colour
* replaces the single line for the cheapest store

**Research** — one button, with AI review shown plainly:
* AI review switch beside the button, on by default
* shows its cost: about 1¢ a run, 6¢ at most
* replaces the separate Deep research button

**Research list** — folds as pages are read:
* a progress bar and only the pages still being read
* read pages move into Found, Not this item and Couldn't read
* one group shows at a time

**Used prices** — used, refurbished and open box listings for the same item:
* research also searches eBay, Mercari, Swappa, Back Market, OfferUp and Facebook Marketplace
* research results, the pick screen and Sources show New and Used apart
* used prices never set the item's price; the chart gets a line for the lowest used price
* optional "Tell me about used deals" alert with its own target, checked about once a day

**Search** — results grouped by the site that sells them:
* tick each listing you want to track
* the cheapest three sites start ticked
* Track lists each page by site and price before saving

### Improvements

* saved AI keys are now shared with the new TwoBits apps Given, Hoardr and Ruled too, and the shared code gains an item module for them; PriceDrop is otherwise unchanged

### Fixes

**Research** — tells the item from an accessory by what each page is:
* a page with the item's barcode or part number counts
* a page with another one is set aside
* a page made "for" the item is set aside
* a price far below other stores is held back to check

* the same store page found by two searches counts once
* a listing ticked in search is tracked only once its page shows the item's price
* a page filed under a wholly different kind of product than the other stores is set aside
* the tracking rules card lists the stores an item tracks by its pages, instead of "Picked on the next check"
* the pick screen shows progress while it searches, with no empty New header
* after a run with AI review, PriceDrop says what it cost, and the switch shows your last run's cost







## 0.26.6 (2026-12-31)

### Features

**Pick where to track** — an item now tracks the places you choose:
* a search opens a screen with each store that sells the item, priced from its own page
* the 3 cheapest stores start ticked, and Track saves the item with the ticked pages and its Amazon price history
* a pasted link opens the same screen with that page ticked
* pages for other products fold into a Set aside row
* the item page has a Sources tab, where new finds show as New until you pin or dismiss them
* a dismissed page is never offered or priced again, and a cheaper find shows a note on the Price tab

### Improvements

### Fixes
* release builds no longer stop when two parts of the app generate code at once








## 0.26.5 (2026-12-30)

### Features

**Deep research rebuilt** — runs on Shelf Snap's research engine, searching each store's own site:
* both research buttons search each store's own search page in the app's browser
* Google covers stores that block the browser, and Amazon and Walmart always
* reads the top 8 pages first, so the AI judges each by its own title and text
* opens matches still missing a price after the AI finishes
* when the AI stops early, shows the cheapest page it read
* every search counts toward the run's cost cap, and the export lists each service

### Improvements

### Fixes









## 0.26.4 (2026-12-30)

### Features

### Improvements

* Deep research's agent loop moved onto the shared research engine's groundwork, so the Shelf Snap upgrades can follow

### Fixes










## 0.26.3 (2026-12-30)

### Features

**Research searches each store** — research fans out over Google, like Shelf Snap:
* a search for the product on Amazon, Best Buy, Target, Walmart and six more stores
* plus one general search, then up to 20 store pages read in the app
* other products and non-product pages are left out before reading
* each search shows in Share research details

### Improvements

**Search stand-ins** — when every search service fails, a saved one that's off takes over:
* store engines with nothing to search no longer count as answering

### Fixes

**Ask** — answered "hello" with "Request failed (400)":
* Ask now uses OpenAI's current API for gpt-5 and gpt-6 models
* reading a pasted product link does too
* a failed request shows the service's own reason











## 0.26.2 (2026-12-30)

### Features

**Research details** — after a research run, a link under the tray shares it as one file:
* each search, with every service's answer
* each result kept or left out, and why
* each page read: its time, price and where it came from
* the AI's decisions and what the run saved

### Improvements

**Research saves prices** — prices read on store pages show under Other sellers:
* marked as read by research, with when
* checks keep them; the next research run replaces them
* watching such a page hands its price to the checks
* each page and run also shows in Debug info's log

### Fixes

**Store page prices** — Best Buy and Target pages showing $199.99 read as having no price:
* the reader now reads the price a page shows, near its heading
* a price split as $, 199 and a raised 99 counts
* struck-out, hidden and smaller prices aren't taken
* a page that names another currency isn't read as dollars












## 0.26.1 (2026-12-30)

### Features

**Coupon codes from coupon sites** — each coupon check reads DealNews, Slickdeals and Goodshop in the app's own browser:
* DealNews and Slickdeals are searched for the product, and a code is kept only when its deal names the product (its model, when it has one)
* the store's Goodshop page adds store-wide codes, leaving out codes it lists for other stores; long deal lines are checked whole
* codes show under Promotions as untested, with the site they came from; a check that can't read any site, or only gets an error page, keeps the last codes

### Improvements

* builds and releases fetch libraries from Google's mirror of Maven Central first, so its download limits stop failing them

**Ask searches the stores** — with your own OpenAI key, Ask can look up a product's current prices and store links with PriceDrop's own search, instead of saying it can't

**Tracking rules** — the dialogs suggest values:
* Set target price shows the price now and offers 5% under, 10% under and the lowest price seen
* Same product, other model numbers shows the product's own numbers and offers model numbers seen on pages found for it

**Research** — the tray says pages are read in the app's browser out of sight, and a tap shows one

### Fixes

**Research reads store pages, not Google's** — research and Deep research read Google's own result pages as listings and found no price on them:
* a shopping result now links to the store's page when it gives one, links and watched pages saved earlier through a Google redirect move to the store's page, and Google's pages aren't read or counted against the page limit
* search results about other products, like a tool bag for AirPods, aren't offered, and a page about another product is set aside instead of counted as a price; a model number written with or without dashes, or an approved equivalent model number, still matches













## 0.26.0 (2026-12-29)

### Features

**Several pages per watch** — one product can follow several store pages:
* Watch this page adds the page to the product instead of replacing the one it follows
* each check reads every watched page, and the product's price follows the cheapest one that shows a price
* the product page lists the watched pages with each one's last price, and Remove takes one off; removing the last goes back to searching the stores
* after Remove, the price follows the cheapest page left, and a page removed during a check stays removed

### Improvements

**Services** — setting up a service takes one step:
* saving a new key turns the service on for everything that uses it
* a service with one job has its on/off switch on its own row, so there's nothing to expand
* a saved key shows as set even before you tap Test

### Fixes

**Search by name** — a saved SearchAPI.io, Serper.dev or Jina key is now used:
* search ignored saved keys and said no search service was set up, because each service also needed a setting that no screen could change
* when keys are saved but switched off for search, the message names them and says where to turn them on

**AI agent** — when a tool's service fails twice in a run:
* The AI is told which tools still work
* The run finishes after two turns of refused calls

**Page reader** — price checks on a page finish sooner:
* A read ends once the price shows
* A page the site says is gone ends the read at once
* A browser Android shuts down to free memory no longer closes the app














## 0.25.10 (2026-12-28)

### Features

### Improvements

**Watch and product pages** — laid out like the design:
* the Watch list says how many items you track and how many are below target, with a strip that opens your price drops
* Watch cards show a product tile, brand and store, the target next to the price, how far the price has fallen and where the price comes from
* a product's page opens with the price, your target and the all-time low together, with Buy now and Watching right below, and the date you added it under the title

**Screen slides** — switching tabs slides left or right by where the tab sits on the bar, and screens you open slide in from the right and back out the same way

* the shared agent can carry earlier turns of a conversation into a new run; nothing in this app uses it yet

* build tools: Android Gradle plugin 9.5.1 → 9.5.3, a patch update with no change in the app

### Fixes

**Ask** — with the keyboard open, the message box now sits right above the keyboard, with no gap and no screen sliding up

**Search** — a search that finds nothing now says why:
* with no search service set up, it says to add a Serper.dev or SearchAPI.io key in Settings › Services, or paste a link
* with Pro, it says Pro's search service isn't available yet instead of showing no results
* when a service fails, it shows what the service said
* names with accents, like Garmin fēnix, now match a search typed without them, and a lone number like the 9 in "fenix 9 pro" counts

**Search** — when nothing matches exactly, the closest results show, marked as close matches, so you can pick one yourself

**Pasted links** — a link shared with its title in front, or without https://, is now read as a link and not searched as a name:
* a page that opens but shows no price can still be watched, and each check reads it again
* a page behind a robot check, or one the site says is gone, says so

**Ask** — answers your latest question instead of the one before it, and shows bold text, lists and links instead of raw Markdown marks:
* Ask no longer makes up links; it says when it can't look something up and suggests Search
* a long chat sends only its latest 20 messages, to keep each answer's cost down















## 0.25.9 (2026-12-26)

### Features

**Research prices** — a product's page can now read its price on other store pages with the research browser from Shelf Snap:
* tap Research prices on other pages to open every store page a search finds, on your phone
* each page shows the price it lists, or why it needs you
* tap + on a priced page to watch it: each check then reads that page, whatever site it is on
* a site you sign in to in the research browser stays signed in for the checks of a watched page
* picking a store to track goes back to searching the stores, and a page the site says is gone records a missed check

**Deep research** — with your own OpenAI key, AI searches the stores, opens pages on your phone and picks out the ones selling this same product:
* the cheapest match shows first, at the price its own page lists
* pages it set aside say why, and any priced page can be watched
* a run spends about 6¢ at most on your key
* a listing it judged the wrong item never shows as the cheapest match

### Improvements

**Track any page** — a pasted link is read on your phone first, so a page with a price can be watched without a page reader key, and each check reads that page

### Fixes
















## 0.25.8 (2026-12-25)

### Features

### Improvements

### Fixes

* Shared: agent evidence can point a record at a link resolved after it was recorded (not used by PriceDrop yet)

















## 0.25.7 (2026-12-23)

### Features

### Improvements

### Fixes

* Shared: agent module shows the model every dollar amount in a result's text (not used by PriceDrop yet)
* Shared: agent module counts a result judged a second time once in its step list (not used by PriceDrop yet)
* Shared: agent module lets a tool skip a call without it counting as a failure or using a slot (not used by PriceDrop yet)


















## 0.25.6 (2026-12-21)

### Features

### Improvements

### Fixes

**Price checks** — fewer wrong prices and false alerts:
* a model number that only shares its first part with yours, like ABCDE-200 for ABCDE-100, no longer counts as the same product
* switching the store you track no longer sends a drop alert on the next check
* items whose history came from Amazon keep following Amazon
* when the same listing comes in twice, the copy that shows its shipping is kept
* offers for a model number you marked as the same product count toward your tracked store and show in its offers list




















## 0.25.5 (2026-12-20)

### Features

**Retailer stores** — PriceDrop asks Best Buy, Walmart, Target and The Home Depot directly:
* uses your SearchAPI.io key, alongside Google Shopping
* a search asks all four; a price check only asks your tracked store
* finds first-party offers that Google Shopping can miss

**Model numbers** — mark another model number as the same product:
* a retailer's own SKU, like WD40EFZZ-SPCPAN0, matches with a note
* offers matched less than fully show their match percentage

### Improvements

### Fixes

**Shipping** — offers with no shipping listed no longer count as free shipping or look cheapest





















## 0.25.4 (2026-12-20)

### Features

### Improvements

**Product detail** — choose the store whose price you track:
* the chart and alerts follow one store, so a cheaper store isn't a price drop
* pick another store, or any store, under Tracking rules
* items without Amazon history say their history starts when you added them

### Fixes

**Price checks** — only this item's price is recorded:
* a check that can't find this item notes a missed check instead of another product's price
* Low, Avg and High use PriceDrop's own checks, not imported Amazon history
* the chart says which points are imported history





















## 0.25.3 (2026-12-20)

### Features

### Improvements

### Fixes

* Shared: agent module reports token totals and each call (not used by PriceDrop yet)
* Build: tests use a copy of Android's test runtime that Gradle downloads, instead of fetching it mid-run, and code generation runs one module at a time so it can't silently produce nothing






















## 0.25.2 (2026-12-19)

### Features

### Improvements

### Fixes

**AI configuration** — model prices sit under the model name, so names no longer break

* Shared: back-to-back on-device jobs reuse the loaded model instead of loading it again























## 0.25.1 (2026-12-19)

### Features

### Improvements

### Fixes

* Shared: agent module keeps listing checks sent with the final answer (not used by PriceDrop yet)
























## 0.25.0 (2026-12-19)

### Features

### Improvements

* Shared: new agent module for tool-using AI research (not used by PriceDrop yet)

### Fixes

























## 0.24.4 (2026-12-18)

### Features

**Bottom bar** — Watch, Drops, Ask and Settings are now at the bottom of the screen:
* Drops shows the count of new drops as a badge on its tab, in place of the bell in Watch's top bar
* The floating button is now "Add", for searching or scanning a barcode; Ask AI has its own tab

### Improvements

* AI settings > Models shows where each downloaded on-device model runs (GPU or CPU), why it fell back to the CPU, and how long the last load took; **Check** loads the model and times a short reply, **Try GPU again** clears a remembered GPU failure, and the Debug Log's ask-engine-loaded entry now names the backend and load time

### Fixes


























## 0.24.3 (2026-12-18)

### Features

### Improvements

**Pro screen** — prices now come from Google Play, in your currency:
* The monthly and yearly plans show the price Google Play will charge, with the yearly total first and the per-month figure as a note
* A line under the Upgrade button says the plan renews automatically until you cancel in Google Play
* Terms of use and Privacy policy links at the bottom of the screen

**Settings** — new Terms of use and Licences rows under About:
* Terms of use covers subscriptions, renewals, refunds and AI results
* Licences lists the on-device models and open-source software

* Compiles against API 36 (target stays 35); shared Pro pricing now has its own unit tests in CI

### Fixes



























## 0.24.2 (2026-12-18)

### Features

### Improvements

* Shared: a common client for cloud embeddings from OpenAI and Google Gemini (used by Scrybe only), and CI now runs the shared network and on-device AI library tests

### Fixes




























## 0.24.1 (2026-12-17)

### Features

### Improvements

* Shared: new on-device models from Liquid AI: LFM 2.5 1.2B, and LFM 2.5 1.6B Vision, under the LFM Open License
* Shared: a common client for Anthropic and Google Gemini keys, and Anthropic and Gemini keys can be shared between TwoBits apps (not used in this app yet)
* Shared: on-device AI tries the phone's GPU first and falls back to the CPU; a model whose GPU load fails or crashes stays on the CPU from then on
* Shared: the on-device model catalog knows a Parakeet speech model family (used by Scrybe only)
* Shared: the on-device AI library can load an embedding model and the model catalog knows an embedding task (used by Scrybe only)
* Model lists offer GPT-6 Luna, GPT-6.1 Terra and GPT-5.4 mini in place of the retired GPT-5 mini

### Fixes

* Ask and search work again: OpenAI shut down gpt-5-mini on 11 Dec, so Pro and your own key now use GPT-6 Luna





























## 0.24.0 (2026-12-15)

### Features

* Shared: new on-device models: Qwen 3.5 0.8B, and Qwen 3.5 2B Vision

### Improvements

* Shared: tests for on-device model downloads and the one-model memory guard
* Shared: an opt-in check that the on-device model checksums still match Hugging Face
* Shared: on-device AI now runs on LiteRT-LM 0.20.1 with thinking turned off, so Qwen 3 replies come about 2.5x faster

### Fixes

* Shared: Gemma 4 E2B and E4B download again after Hugging Face replaced both files on 14 Dec
* Shared: Qwen 3 1.7B answers the prompt again, and Qwen 3 0.6B moves to a newer file that works on the new runtime
* Shared: importing a model file by hand now checks it against that model's known checksum for every on-device model, not only Gemma






























## 0.23.16 (2026-12-15)

### Features

### Improvements

### Fixes

* A build where a shared module's generated setup code comes out empty now stops with a clear error instead of producing an app that crashes on some screens































## 0.23.15 (2026-12-14)

### Features

### Improvements

* Screen tests that open each main screen on a computer (no phone or emulator) and save a screenshot of it, plus Pro tests that run against a local test copy of the TwoBits server

### Fixes
































## 0.23.14 (2026-11-15)

### Features

**Appearance** — pick your theme:
* Choose System, Light or Dark in Settings
* Content stays a comfortable width on tablets and foldables

### Improvements

**Shared building blocks** — one look and behavior across TwoBits apps:
* Confirmation dialogs, undo snackbars and loading states now come from one shared design
* Settings switches respond to taps anywhere on the row and read as one control in TalkBack
* Error cards can offer a Retry action
* The tablet content-width cap now actually limits wide screens
* Removed unused shared loading overlay, Pro gate and subscription banner components
* The Pro screen is now one shared screen across all three apps

**Search & Ask** — clearer states:
* Search shows a "No results" message when nothing matches, and errors offer Retry
* Barcode lookup errors offer "Scan again"
* Clearing your search history now asks first
* AI source pills use the same colors as Scrybe and Shelf Snap
* Settings switch rows line up with the rest of their card
* Links in What's New now open the screen they mention

* Build tooling updated: Kotlin 2.4.21, Android Gradle Plugin 9.5.1, KSP 2.3.13, Gradle 9.8.2

### Fixes

































## 0.23.13 (2026-11-02)

### Features

### Improvements

**Pro pricing** — one consistent price everywhere:
* PriceDrop Pro now costs $5.99/mo, or $4.99/mo billed annually
* Settings and the Pro screen now always show the same price

**Local model delete** — no more accidental multi-GB deletes:
* Deleting a downloaded model now asks first and shows the space it frees
* Delete buttons are larger and easier to tap

### Fixes

**Watchlist** — no more silent failures:
* Removing a product can be undone from a snackbar, keeping any newer price
* A failed price check now tells you, with a Retry
* Clearing the Ask chat asks first

**Search** — clearer when something goes wrong:
* A link that can't be read shows an error instead of an empty product
* Searches and barcode lookups can be cancelled
* Coupon status colors: only valid coupons are green
* The Pro screen back button is labelled for screen readers

**Pro screen** — removed a placeholder renewal date:
* No longer shows "renews Jul 15, 2026"
* Points you to Google Play to manage billing and renewal


































## 0.23.12 (2026-10-14)

### Features

### Improvements

**Shapes & spacing** — matches the design-system mockups:
* Corner radii now use the shared shape scale everywhere
* Section spacing across Settings, Services, and AI configuration tightened to match the other two apps

**Colors** — palette reconciled with the mockups:
* Primary/secondary/tertiary containers are now accent tints, not solid colors
* Light-mode outline shades changed
* A few status badges moved off green to a neutral tint
* Barcode scanner's in-progress indicator moved to amber

**AI configuration** — shared provider row:
* Provider toggle row now matches the one Shelf Snap and Scrybe use
* Inline warning shown when a feature is on without a saved key

**Services** — clearer provider rows:
* Per-feature "enabled for…" switches now live inside each provider's own row

**Settings** — safer, clearer actions:
* "Clear search history" now asks for confirmation first
* "Export data" shares a real JSON file instead of pasting it into the share sheet as text

**Notifications** — asked once, not every launch:
* Requested once while leaving onboarding's "Never overpay" page
* A "Notifications" row in Settings lets you turn it on later if you skipped or denied it there

**Debug log** — respects filters:
* Share and Clear now respect the active filter chip

**Background tasks** — one footer, not two:
* Ask and a price-check refresh now collapse into one "2 tasks running" card when both run at once

### Fixes



































## 0.23.11 (2026-10-10)

### Features

### Improvements

### Fixes

* Replaced PriceDrop's own `ProviderMode` enum with the shared `ExecutionMode` type already used by Shelf Snap and (for display) Scrybe — no behavior or on-disk storage format change, since both used the same `"off"/"byok"/"pro"/"local"` strings.
* Removed a dead, unused shared `ProviderType` enum from `shared/api-keys` — no behavior change.
* The shared on-device model list now has a way to mark a model as import-only (no download URL) — currently unused by any shipping model, but needed before a future model that only supports manual import can be added safely.
* Fixed the shared on-device model list's Retry button for a failed import-only model, which called the (nonexistent) download path instead of re-opening the file picker — not yet reachable since no shipping model is import-only.
* Bumped the Gradle wrapper from 9.7.1 to 9.8.0 (Dependabot).




































## 0.23.10 (2026-10-09)

### Features

### Improvements

### Fixes

* Re-wired CI to build through the shared reusable workflow again, fixing the permissions gap that made the first attempt fail instantly; collapses ~75 duplicated lines back into one shared definition.




































## 0.23.9 (2026-09-27)

### Features

### Improvements

### Fixes

* Updated Gradle build tooling and plugin versions (Android Gradle Plugin, Kotlin, Kotlin Compose plugin, ktlint, detekt) via automated dependency updates.
* Bumped the Gradle wrapper to match the newer Android Gradle Plugin's minimum requirement.
* Opted out of Android Gradle Plugin 9's built-in Kotlin support and its new build DSL, since built-in Kotlin bundles an older compiler than this repo's on-device model dependency requires.
* Re-enabled a Gradle source-set option Android Gradle Plugin 9 tightened by default, needed for the in-app changelog asset to keep generating correctly.
* Reformatted Kotlin source across the app for new default style rules that shipped with the ktlint bump; no behavior changes.
* Raised the CI build's Metaspace limit, which Android Gradle Plugin 9's newer code-shrinking tool needed more of than the old cap allowed.






































## 0.23.8 (2026-09-26)

### Features

### Improvements

**Ask assistant** — on-device replies now show a "Processed on your device" badge.
* marks answers that ran locally instead of in the cloud

### Fixes

* Consolidated the three near-identical per-app model-download workers into one shared implementation.
* Crash reports now include a short trail of recent app activity (screen changes, service lifecycle) for better context on what led up to them.
* Reverted an attempt to route CI through a shared reusable workflow — it made every CI run fail immediately, so CI still builds inline for now.







































## 0.23.7 (2026-09-26)

### Features

### Improvements

**Ask assistant** — the on-device chat session now automatically rebuilds itself if it's sat idle too long or a reused session hits an error, instead of assuming indefinitely holding it open is safe.

### Fixes

* Authorization headers are redacted from debug HTTP logs instead of appearing in plaintext.
* Removed an unused, unencrypted API-key storage class in `shared/api-keys` that had no live callers in any app.
* Removed the unused `PromotionProvider` interface and registry method — it had no implementations and was never called from any provider or screen.








































## 0.23.6 (2026-09-23)

### Features

**Progress footer** — Ask and a price-check refresh now show what's happening, and can be cancelled:
* both used to be a bare spinner with no label, no way to stop it, and nothing to see once you left the screen
* now they show how long they've been running, work from any screen, and a tap jumps back to the item or conversation

### Improvements

### Fixes

* no user-visible change: the new Ask and price-check footers looked like they survived navigating away, but the underlying send/refresh was still cancelled the moment you did — caught by review before this shipped









































## 0.23.5 (2026-09-21)

### Features

### Improvements

### Fixes

* no user-visible change: the shared progress footer gained an optional determinate-progress mode and a layout fix so a cancel button sits at the trailing edge — this app doesn't use either yet

**On-device AI** — fixed a crash that hit every local model on first use:
* app-store builds stripped code the on-device engine needed to start
* debug builds never showed this, only what you actually installed

**App-store reliability** — fixed a rule protecting this app's own data from a packaging step:
* it named another app's package by mistake and protected nothing here
* could show as blank prices, missing search results, or a parsing error










































## 0.23.4 (2026-09-21)

### Features

### Improvements

### Fixes

* no user-visible change: when an on-device model times out, the log now says whether it produced no output at all or stopped partway — opposite causes that used to read identically

**On-device AI** — fixed a library mismatch that stopped models returning a response:
* the bundled AI engine needed a newer coroutines version than shipped
* affected every on-device model, not one in particular

* no user-visible change: code formatting is now enforced on the shared modules too, using the same engine version the pre-commit hook uses, so a file the hook calls clean cannot fail in CI

* no user-visible change: fixed a build-breaking mistake in how the previous commit wired static analysis into the shared modules — caught by CI, so it never shipped

* no user-visible change: the Debug Log screen and its two ViewModels now exist once in a shared module instead of once per app — the screen was 326 lines in all three, differing by a single comment line

* no user-visible change: static analysis now runs on the shared modules too, and all three apps plus the shared code share one config instead of three identical copies — code moved into `shared/` used to leave the checks behind

**Your old debug history** — crash and AI-call logs from before the log screens merged are no longer dropped:
* one crash whose error carried no message used to discard the whole import

* no user-visible change: Scrybe moved onto the same shared Debug Log this app now uses, so a fix to it reaches both at once

* no user-visible change: PriceDrop now reads and writes the Debug Log through the shared module rather than its own copy of the same code — the stored file's format is unchanged, so existing logs are kept

* no user-visible change: the Debug Log store now exists once in a shared module instead of three hand-synced copies — nothing uses it yet, so behaviour is unchanged; each app moves over in its own commit

**Sharing the Debug Log** — a shared log now carries what the screen shows:
* every entry, not just the ones the current filter leaves visible
* whether each call succeeded, its HTTP status, and its stack trace
* the device and how the previous run ended, at the top

* no user-visible change: fixed a compile error and a double-write hazard in the previous commit's debug-log locking — caught by CI, so neither shipped

* no user-visible change: each on-device model now states its own context window explicitly instead of inheriting an unverified default, so the four that have never been measured are visible rather than hidden

* no user-visible change: the Debug Log file is now safe against two processes writing it at once, and is replaced atomically — a torn write used to make the whole log parse as empty

* no user-visible change: a crash *during* on-device generation is now detected too, not only one during model load — the reported failure was the former, and it previously left no warning and no record at all

* no user-visible change: when an on-device model ends the process, the Debug Log now marks the next attempt at that same model and feature, instead of each retry looking like a first occurrence

**Stuck on-device tasks** — a jammed local model now reports instead of hanging forever:
* previously every later on-device task waited with no error and no log

* no user-visible change: on-device models are no longer asked for a larger context window than they were built for, which a native runtime answers by killing the app

* no user-visible change: fixed a build-breaking API-level error in the previous commit's native-crash-trace capture — caught by CI, so it never shipped

* no user-visible change: the rule that decides "the last run crashed" is now a plain function covered by unit tests, and shared-module tests finally run in CI instead of being skipped silently

**False crash warnings** — the app no longer reports a crash that never happened:
* a normal launch with no AI activity no longer triggers the warning

* no user-visible change: the Debug Log file is now size-capped, and its launch entry is written off the main thread

* no user-visible change: local Ask now logs a model-loaded marker to the Debug Log too, closing the last gap in on-device crash diagnostics shared with Scrybe and Shelf Snap

* no user-visible change: the Debug Log now also records why the app's last run ended (crash, low memory, ANR) with the OS's own native trace when available — this app never had that check at all before, unlike Scrybe and Shelf Snap
* no user-visible change: product-search and page-read failures now include a full stack trace in the Debug Log, not just a one-line message
* no user-visible change: the Debug Log now records a device fingerprint (model, Android version, CPU, RAM) once per launch, since on-device crashes vary a lot by device











































## 0.23.3 (2026-09-13)

### Features

**Local models** — import downloaded model files directly from AI configuration:
* choose a local model file instead of downloading it again
* the small-model catalog changed: Gemma 3 1B and Gemma 3 270M are no longer offered (their generic download requires accepting Google's license, which a direct link can't do) — Qwen 3 0.6B and SmolLM2 360M take their place

**Services** — search, shopping, and page-reading providers now live in their own Settings screen:
* OpenAI stays in AI configuration → Credentials
* Jina AI, SearchAPI.io, Serper.dev, Firecrawl, and Rainforest API moved to Settings → Services, alongside per-feature "which provider" toggles for the providers that support one

### Improvements

**Local Ask** — the app stays responsive while local models initialize:
* model loading and generation run away from the main thread

**Settings** — the AI configuration entry card now matches the shared design system:
* larger icon chip, bordered card, and an arrow icon consistent with the rest of the app

**AI configuration** — a clearer missing-key warning for each feature:
* now a full-width banner naming the actual missing provider
* replaces the old small "No key" chip

### Fixes

* no user-visible change: Local Ask's on-device engine now goes through the shared memory check and one-at-a-time gate added for Shelf Snap/Scrybe

* no user-visible change: fixed two bugs in this PR's own new local-ai streaming/cancellation code (shared by all three apps) — multi-chunk responses were truncated to their last streamed fragment, and cancelling generation mid-flight left native generation running — caught by review before merge, so neither ever shipped

* no user-visible change: fixed the new Import button crowding the model details column on narrow phones in the shared Local Models panel — caught by review before merge, so this never shipped

* no user-visible change: Call budget estimate migrated onto a new shared component — same bar+legend layout, no behavior change

* no user-visible change: fixed the new missing-key banner showing "No API key configured" for a key imported from a sibling app, which is real and usable but hadn't been Test-verified yet — caught by review before merge, so this never shipped

* no user-visible change: removed the new Rainforest "Enabled for Price checking" toggle in Settings → Services — price checking, history, and barcode lookups route entirely off Rainforest's own connection mode and never read that toggle, so it would have silently done nothing — caught by review before merge, so this never shipped












































## 0.23.2 (2026-08-31)

### Features

**Firecrawl page reader** — an alternative to Jina AI for reading a pasted product URL:
* bring your own Firecrawl API key in AI configuration
* BYOK only, same as Jina today

### Improvements

### Fixes

* no user-visible change: confirmed Firecrawl's scrape response nests markdown under `data` (verified against both official SDKs' own response parsing) and simplified the reader's parsing accordingly

* no user-visible change: Firecrawl reads now pin a US location — live-tested against a real eBay listing, without it eBay served a GDPR cookie-consent shell instead of the actual page

* no user-visible change: fixed Firecrawl page reads always silently returning nothing — Firecrawl has no BYOK/Pro mode toggle of its own, so the existing mode check could never pass; a saved key now enables it directly, caught by review before merge

* no user-visible change: clearing a Firecrawl key while it's the active page reader now resets the selection back to Jina, so the reader picker can't disappear with a now-unusable reader still selected













































## 0.23.1 (2026-08-27)

### Features

### Improvements

### Fixes

**Models tab** — a long model name no longer wrecks its own row:
* the size text could wrap one character per line next to a long name
* the model name now truncates instead of squeezing its neighbor

* no user-visible change: fixed a Kotlin compile error in the shared `LocalModelPanel` row-squeeze fix (a stray import shadowed `Modifier.weight()`) — caught by CI before merge, so this never shipped














































## 0.23.0 (2026-08-25)

### Features

### Improvements

**Models tab** — the Storage list is now expanded by default, right where it's needed, instead of collapsed behind a generic "View" tap.

### Fixes

**Models tab** — Import button temporarily removed while it's redesigned:
* download remains the way to install a model in-app for now
* per-model Import returns as one top-level action, matching Scrybe















































## 0.22.0 (2026-08-23)

### Features

### Improvements

**Models tab** — view and manage on-device model storage:
* shows every installed and leftover file with its exact size and the on-disk storage path
* clears bytes left behind by a removed model option, or a failed download/extraction nothing else could ever find or delete, with a confirmation before deleting
* Import lets you install a model from a file you already have (e.g. downloaded on a computer) instead of downloading it again in-app

### Fixes

* no user-visible change: fixed a Kotlin compile error in the shared `LlmModelDownloadCoordinator.importFrom()` (type-inference and cross-module smart-cast issues) — caught by CI before release, so this never shipped
















































## 0.21.0 (2026-08-16)

### Features

### Improvements

**Crash recovery** — a one-time dialog on next launch if local Ask crashed:
* previously a native crash failed completely silently, with no way to tell it had even happened
* the dialog names what was running and links straight to the Debug Log

### Fixes

* no user-visible change: `LlmModelDownloadCoordinator.anyReady()` (shared with Scrybe/Shelf Snap) gained an optional filter predicate, needed for a Shelf Snap vision-model crash fix — PriceDrop's own callers are unaffected since the new parameter defaults to matching any model, same as before.

















































## 0.20.1 (2026-08-11)

### Features
**Icon** - updated application icon
### Improvements

### Fixes


















































## 0.20.0 (2026-08-11)

### Features

**On-device models** — Gemma 3 1B, Gemma 3 270M, and Qwen 3 1.7B added:
* Gemma 3 1B is a good default for lower-RAM devices
* Gemma 3 270M is the smallest/fastest option, for constrained devices
* Qwen 3 1.7B is a different model family entirely — an alternative if Gemma doesn't work well

**AI configuration** — downloads move to their own Models tab:
* a new "Models" tab lists every on-device model with Download/Delete in one place
* Ask's Local option now just picks between models already downloaded
* picking Local with nothing downloaded yet shows a warning with a link straight to the Models tab

### Improvements

**Debug log** — on-device model downloads now show up, including failures:
* a failed download (a bad URL, a network drop, a checksum mismatch) previously only showed as an inline error chip in AI configuration, with no other record of it
* every download attempt — success or failure — is now logged

### Fixes

* removed the Gemma 3n on-device model option added in 0.19.0 — confirmed on a real device to fail with HTTP 401, since its HuggingFace repo gates the actual file behind a license click-through no matter the filename; re-added once a working unauthenticated source exists



















































## 0.19.1 (2026-08-10)

### Features

### Improvements

**Debug log** — old crash and AI-call history now carries over on upgrade:
* previously the switch to the merged Debug log left pre-upgrade entries stranded and invisible
* now migrated in automatically the first time the app launches after upgrading

### Fixes

* fixed the Gemma 3n on-device model download added in 0.19.0 — it pointed at the wrong file name and always failed instead of installing




















































## 0.19.0 (2026-08-10)

### Features

**On-device model** — Gemma 3n E2B/E4B added alongside Gemma 4:
* try this if Gemma 4 crashes or freezes on your device
* an older, more battle-tested runtime pairing, at somewhat lower quality

**Settings** — Crash log and AI call log merged into one Debug log:
* crashes, AI calls, and service calls now show as one chronological timeline
* product search, price/history/barcode lookups, and Jina web search/page reads are now logged too — previously invisible
* filter chips narrow the view to just crashes, AI calls, or services
* Share now exports whatever's currently visible, filtered or not

### Improvements

* bumped the on-device LLM runtime (litertlm-android) to 0.15.0 — its changelog includes a fix for re-entrancy issues on concurrent engine initializations, relevant since some local-AI paths construct more than one engine at once

### Fixes

* fixed a unit test compile failure introduced by the new product-search debug logging (no visual change)




















































## 0.18.0 (2026-08-08)

### Features

**Settings** — new AI call log, next to AI configuration:
* every local Ask call is now recorded with timing
* a call that crashes mid-run still leaves a "started" entry behind it

### Improvements

* Shared: retriggered CI for all three apps after a GitHub Actions billing gap (no functional change)

### Fixes






















































## 0.17.0 (2026-08-06)

### Features

### Improvements

### Fixes

* Shared: local-ai's vision-backend config no longer leaks a third-party type across the module boundary























































## 0.16.2 (2026-08-04)

### Features

### Improvements

**Settings** — new crash log near the app version/privacy info:
* every app crash is now captured automatically, in full — not just an error toast
* view or share the full stack trace right from Settings, no computer or adb needed

### Fixes

**On-device models** — starting a Gemma download no longer crashes the app:
* a required manifest declaration for the download's background service was missing
* affected every attempt, from the very first tap

* fixed a CI build failure — the crash log's `Json` serializer wasn't resolvable from this module's own dependencies (no visual change)
























































## 0.16.1 (2026-08-01)

### Features

### Improvements

**On-device models** — downloads are far more resilient:
* resumes after a dropped or stalled connection, instead of restarting from scratch
* retries automatically instead of failing on the first hiccup
* checks free storage before starting and cleans up abandoned partial files
* a failed download gets a Discard action next to Retry
* keeps downloading through screen-off or backgrounding, with a progress notification

* Gemma model download/state-tracking logic moved into a shared coordinator used by Scrybe and Shelf Snap too, replacing three near-identical copies (no visual change)

### Fixes

* an interrupted model download could previously be misreported as fully installed and ready to use, since only file existence was checked, not completeness

























































## 0.16.0 (2026-07-29)

### Features

**Ask assistant gets a Local mode** — a fourth option next to Off/BYOK/Pro:
* runs entirely on-device once you download the Gemma model, no key or subscription
* multi-turn conversation, same as the cloud path, just private and offline

### Improvements

* Shared: local-models gained a single-file download acquisition type, for Scrybe's Gemma fix (no visual change)
* fixed a missing Gradle dependency that broke the build after the Local Ask mode landed (no visual change)
* fixed a build error in the shared local-AI module — a nonexistent `.text` property on the model response (no visual change)
* bumped the repo's Kotlin/KSP toolchain to 2.3.0 everywhere — required to compile against the on-device engine's litertlm-android dependency, whose newer releases all ship Kotlin metadata older compilers can't read (no visual change)
* bumped Hilt to 2.58 — 2.51.1's Gradle plugin couldn't find KSP's task class once KSP moved to 2.3.0; 2.58 is the newest release that still supports this repo's AGP 8.7.3 (2.59+ requires AGP 9) (no visual change)
* bumped Room to 2.8.4 — 2.6.1 predates Room's KSP2 support and crashed under KSP 2.3.0 (no visual change)

### Fixes


























































## 0.15.0 (2026-07-23)

### Features

### Improvements

**Screen margins** — content now sits closer to the screen edges:
* the outer margin tightened from 16dp to 12dp across every screen for more usable width

### Fixes



























































## 0.14.2 (2026-07-22)

### Features

### Improvements

### Fixes

**Watchlist** — products now show again below the filter chips:
* the chip row could expand to fill the screen and push the list off-screen




























































## 0.14.1 (2026-07-21)

### Features

### Improvements

### Fixes

**Ask** — its own Source setting now actually controls it:
* the two features shared one provider setting; each now has its own
* choosing BYOK or Pro for Ask now routes its calls accordingly, not Product search's setting




























































## 0.14.0 (2026-07-19)

### Features

### Improvements

**Calmer first run** — permissions and popups now wait their turn:
* notification permission is asked on the watchlist, not at app start
* the welcome popup no longer appears right after onboarding

**Watchlist** — a clearer start and no dead filters:
* empty watchlist gains an "Add your first product" button
* filter chips are hidden until something is watched
* a filter with no matches offers a "Show all" reset

**Filter and suggestion chips** — rows fade at the edges instead of clipping:
* watch filters and Ask AI suggestions signal offscreen options

**Product detail** — the price now states its verdict against your target:
* a "$X above/below your target" line appears under the price
* Buy now is demoted to an outline while above target

### Fixes

**Watch cards** — clearer freshness wording:
* "Never checked" is now "Not checked yet — tap to check now"

**AI configuration** — Source now controls what actually runs:
* Price checking and Ask now share their real provider's Off/BYOK/Pro state
* turning Ask off now actually stops it, instead of quietly still answering
* Ask's web-search toggle and Product search's model picker now take effect
* Promotions and Drop detection no longer show a Source picker they don't use

**Background price checks** — Wi-Fi-only and charging-only now apply right away:
* previously a mid-session change waited for a restart or a frequency edit





























































## 0.13.0 (2026-07-14)

### Features

**Product discovery** — searches now combine structured offers from enabled providers:
* Serper is the primary broad Google Shopping source
* SearchAPI can run alongside Serper for additional coverage
* matches include identifiers, confidence evidence, and variant conflicts

**Promotion codes** — product details now accept manually entered savings codes:
* embedded offer promotions show their applicability confidence
* unverified codes never reduce the displayed effective price

### Improvements

**Price history** — tracked observations are now provider-neutral and append-only:
* local observations remain authoritative across refreshes
* imported Amazon history retains explicit external provenance
* existing watchlists and price events migrate without data loss

**Provider setup** — search credentials now reflect their actual roles and costs:
* Rainforest is optional Amazon enrichment, not a core requirement
* broad coupon aggregation remains experimental and is not advertised

### Fixes

* Removed obsolete Couponlayer and LinkMyDeals credential routing































































## 0.12.3 (2026-07-13)

### Features

### Improvements

### Fixes

**Screen transitions** — fixed a white flash on the edges during navigation:
* backgrounds now stay themed throughout the slide animation
* most noticeable previously in dark mode
































































## 0.12.2 (2026-07-13)

### Features

### Improvements

**Screen transitions** — navigation now matches Scrybe's directional slide motion:
* forward screens slide in from the right
* back navigation returns toward the left

* Codex and Claude now share deterministic local emulator navigation and visual regression tooling (no visual change)

### Fixes

































































## 0.12.1 (2026-07-12)

### Features

### Improvements

### Fixes

**AI configuration** — fixed a layout bug, decluttered provider rows, added missing-key warnings:
* fixed the Recommended/Required tag wrapping into vertical letters
* provider rows show a compact colored dot instead of a text tag
* full descriptions, setup steps, and signup links moved to an info sheet (tap ⓘ)
* the feature list now flags BYOK features that have no saved key


































































## 0.12.0 (2026-07-11)

### Features

### Improvements

**Settings & AI configuration card style** — the Settings screen's "Tracking" and "Privacy" cards and the AI configuration screen's "Credentials" card now use the same shared card components Scrybe and Shelf Snap use — Settings cards gain the correct rounded corners (they were missing an explicit shape before), and the Credentials card switches from a flat card to the same elevated-card style as the rest of AI configuration in all three apps, a visible but intentional style change
**Internal: shared empty-state component** — the empty watchlist state now uses a shared `AppEmptyState` component instead of a private implementation, matching Scrybe's task-list empty state

**BYOK clarity** — AI configuration now shows what's required vs optional:
* credential rows tag each key Required, Recommended, or Optional
* provider and feature descriptions rewritten to match real behavior

**Serper.dev search** — a cheaper alternative to SearchAPI.io:
* new BYOK shopping search provider with real price data
* keyword search now tries SearchAPI.io, then Serper, then Jina

### Fixes

**Price history** — now works, backed by Rainforest instead of Keepa:
* dropped the Keepa BYOK option; Rainforest covers history in both modes
* new watchlist items backfill their price history automatically

**BYOK with no key** — a clear message instead of a raw failure:
* switching a provider to BYOK without a saved key now explains what to do

**What's New — bold formatting** — item titles in the full What's New screen (Settings → What's New) now render bold, matching the automatic popup — previously only the popup applied bold weight to item titles, so the two "unified" surfaces looked inconsistent
**Internal: What's New last-seen key** — standardized on the same DataStore key name/type Scrybe and Shelf Snap use, with a one-time migration from the old key so existing users don't see a spurious re-prompt of the popup



































































## 0.11.0 (2026-07-03)

### Features

**What's New popup** — PriceDrop now shows an automatic popup after an update, matching Scrybe and Shelf Snap (previously PriceDrop had no automatic update notice at all — only the Settings → What's New screen)

### Improvements

**Settings screen** — the Pro card and About/What's New/Privacy section now use shared design-system components, matching Scrybe and Shelf Snap — "Upgrade" now purchases inline from Settings instead of only navigating to the Pro screen, and a "Restore purchases" option is now available there too
**Internal: check-frequency default** — fixed a fallback-value inconsistency where the default was `24` in one place (`SettingsPrefs.DEFAULT_CHECK_FREQ_HOURS`, used at app boot) but hardcoded to `6` in two others (the Settings screen's initial state and its DataStore-read fallback) — all three now reference the same constant

### Fixes

**Changelog asset** — fixed a build bug where it was never bundled (the Gradle task pointed at a repo-root `CHANGELOG.md` that no longer exists) — the "What's New" screen was silently rendering empty
**Internal: credential card** — fixed a shared bug where the "Connected" badge was tied to session-only validation state instead of whether a key is saved; PriceDrop's own credential flow already re-validates on every save so this was latent here, but the fix removes the risk of a saved-but-not-yet-tested key showing as "Not configured"
**Check-frequency slider** — no longer allows hourly (or sub-4-hour) polling — the range is now 4–96 hours; a previously saved value outside that range is transparently clamped on next read instead of being scheduled as-is




































































## 0.10.0 (2026-07-02)

### Features

### Improvements

* internal: introduced the shared `pro` core module (managed-Pro policy contracts) that PriceDrop will consume to unify Pro handling across TwoBits apps (no behavior change yet)
* internal: extended the shared `ProTierCard` (badge / price note / accent / compact comparison layout) and added shared Pro usage, spend-cap, and BYOK-note cards for the upcoming unified Pro screen (no behavior change yet)
* the Pro screen now states the managed monthly usage caps up front — Pro is metered, not unlimited. The plan comparison no longer says "Unlimited products / Hourly price checks"; it now shows the real monthly AI Ask allowance, a managed spend-cap card, and the actual per-feature allowances instead of placeholder usage numbers
* the BYOK note now uses the shared wording making clear your key is used directly from the device and never routes through TwoBits managed infrastructure or your Pro allowance
* AI configuration's "Ask assistant" feature now shows the real managed Pro allowance (e.g. "Up to 100 questions included with Pro each month") instead of a generic usage note, sourced from the same policy the Pro screen and worker enforcement share

### Fixes





































































## 0.9.0 (2026-06-28)

### Features

### Improvements

### Fixes

* BYOK Google Shopping: search and key verification now actually call SearchAPI.io — the earlier provider rename left the search request and the Test/Save validator pointed at SerpAPI, so newly entered SearchAPI.io keys were rejected and searches failed
* the Google Shopping key is now stored and shared across TwoBits apps under the "searchapi" identity (was "serpapi"), completing the SearchAPI.io migration
* Free product cap now refreshes subscription status on a cold start, so a returning PriceDrop Pro subscriber isn't temporarily limited to 3 products before opening Settings
* BYOK Google Shopping results are now parsed from SearchAPI.io's actual response shape (shopping_results + popular_products, seller / product_link), so common queries no longer return empty or save products with a blank retailer/URL
* AI Config: a provider key that previously passed verification now shows "Connected" on launch — the verified state is persisted, so you no longer have to expand, save, and test each key every time you open the app






































































## 0.8.0 (2026-06-27)

### Features

**Free plan product limit:**
* the free plan now tracks up to 3 active products at once; pausing or removing a product frees a slot
* PriceDrop Pro removes the limit entirely — track unlimited products
* attempting to add past the limit shows a prompt to remove a product or upgrade

### Improvements

**Providers — SearchAPI.io replaces SerpAPI for Google Shopping search:**
* BYOK Google Shopping provider updated to SearchAPI.io (~6× cheaper at low volume: ~$4/1k vs $25/1k searches)
* existing BYOK SerpAPI keys will stop working — re-enter a SearchAPI.io key in AI Config
* Pro managed search endpoint updated automatically (no user action needed)
* price history (Pro) now sourced from Rainforest instead of Keepa — eliminates a separate Keepa subscription requirement; BYOK Keepa still supported for existing subscribers

**AI Config — BYOK cost transparency:**
* each provider key field now shows an estimated cost note (e.g. "~$0.004 per search", "free tier covers hundreds of searches") so you know what bring-your-own-key usage will cost before enabling it

**Background tracking — reduced API cost:**
* default background check interval changed from 6 hours to 24 hours — 4× fewer price calls per product
* coupon checks are now throttled to at most once every 72 hours per product (were checked every background run)
* changing the check frequency in Settings takes effect immediately without requiring an app restart

**AI Config — credential verification** — Test and Save now make a live call to confirm the key works:
* OpenAI, Jina AI, SearchAPI.io, Keepa, Couponlayer, and Rainforest keys are each verified against their provider's API (not just checked for valid format)
* a "Checking connection…" message is shown while the verification is in progress
* Keepa connection shows remaining token count on success

### Fixes

* Ask AI (Pro): chat requests now identify the app to the managed proxy, fixing a "Pro subscription required" error for PriceDrop Pro subscribers (the shared OpenAI proxy was checking the wrong entitlement)
* Ask AI and URL product extraction (Pro): the model is now chosen by the managed service, so we can tune quality/cost without an app update; BYOK still uses your selected model
* AI Config: Keepa sign-up link now opens the correct Keepa API subscription page







































































## 0.7.0 (2026-06-26)

### Features

* **Jina AI BYOK** — web search and page reading now call Jina AI directly when WEB_SEARCH is in BYOK mode: text product search uses Jina as fallback when SerpAPI is not configured; the Ask assistant fetches live web context before generating answers; adding a product by URL reads the page via Jina reader and extracts the title and price automatically

### Improvements

### Fixes

* **URL product metadata** — when adding a product by URL the extracted title and current price (from Jina reader + OpenAI) are now saved to the watchlist; previously the product was always stored with the placeholder title "Product from URL" and price $0.00
* **Export data** — "Export data" in Settings → Privacy now shares the full watchlist as a JSON file via the system share sheet; previously the button was a no-op
* **Build version** — `versionCode` and `versionName` in `build.gradle.kts` corrected to 0.6.0; automated release tooling mis-stamped 0.0.1 due to a tag-fetch race (now fixed in the release workflow)








































































## 0.6.0 (2026-06-25)

### Features

* **Pro screen** — redesigned to match Scrybe and Shelf Snap: compact three-column tier comparison (Try it / Pro / BYOK), separate billing section with annual vs monthly plan cards, active plan card with Manage + Restore buttons, monthly usage card, Why Pro benefit list, and BYOK note with Configure keys link
* **Provider setup guides** — each provider credential row in AI Config now shows step-by-step setup instructions and a "Sign up" link when not yet configured (OpenAI, Jina AI, SerpAPI, Keepa, Couponlayer, Rainforest API)
* **Credential security + cross-app sharing** — all BYOK API keys (OpenAI, Jina/Web search, SerpAPI, Keepa, Couponlayer, Rainforest) are now encrypted at rest using AndroidKeyStore AES-256/GCM; all six keys auto-mirror to installed sibling TwoBits apps when saved and are read through from siblings on a local miss; credential DataStore excluded from Google Auto Backup

### Improvements

* **Credential bridge** — all keys managed by this app (OpenAI, Jina, SerpAPI, Keepa, Couponlayer, Rainforest) are covered by the bridge; future shared credential types are silently skipped if this app doesn't support them

### Fixes

* **Price drop notifications** — tapping an OS notification now opens the app directly to that product's detail screen; previously the app opened to the last-viewed screen with no navigation









































































## 0.5.0 (2026-06-24)

### Features

* **AI credentials — collapsible rows** — provider credential rows in the AI Config screen now collapse by default; connected rows show a masked key ("sk-••••••••1234") and a coral "Connected ✓" badge; unconfigured rows show the provider description and a gray "Not configured" badge; tapping expands to reveal the key field, Save, Test, and Clear
* **Rainforest API provider** — added as a new optional BYOK provider for Amazon product data (ASIN lookup + real-time price); included in Price check feature
* **Provider metadata** — each provider row now shows a description line below the name explaining what it does
* **Provider icon avatars in feature detail** — the PROVIDERS card in each feature's detail sheet now shows a 28dp icon avatar per provider (filled when key is set, muted when not) alongside the provider name, description, and key-status badge

### Improvements

* Renamed "Web search" → "Jina AI" and "Shopping search" → "SerpAPI" to match provider brand names
* A "BYOK · YOUR KEYS" sub-header now separates the Pro row from the BYOK provider rows in the Credentials card

### Fixes

* Release automation corrected from 0.0.1 → 0.5.0 (concurrent-release race caused tag action to start from 0.0.0)
* BYOK providers now call upstream APIs directly from the app (SerpAPI, Rainforest, Keepa, CouponLayer), matching the existing OpenAI BYOK pattern — the Worker is never in the BYOK path; price/barcode BYOK only activates when Rainforest is configured (SerpAPI is search-only)
* Price lookups for ASIN products now prefer Rainforest BYOK when configured, rather than always falling back to SerpAPI/Shopping
* Chat model selection now reads the user's AI Config model choice for the Ask feature; falls back to default Pro/BYOK model constants only when the user has not selected a model
* `ProviderSettingsStore` gains `getFeatureModel()` suspend getter (was missing — only the flow + setter existed); `isByok()` in `PriceDropApiClient` is now a suspend function to correctly call the suspend `getMode()` — fixes compile errors in CI










































































## 0.4.0 (2026-06-23)

### Features

**AI configuration — feature-oriented redesign:**
* the AI Configuration screen is now organized by feature (Product search, Price checking, Coupon discovery, Drop detection, Ask assistant) instead of a flat provider list
* each feature has its own source selector (Off / BYOK / Pro), provider toggles, and — where applicable — model choice, all persisted independently of the provider credentials that drive request routing
* a call-budget gauge shows the relative API-call weight of each feature plus an estimated total per event
* the per-provider credentials dock (OpenAI, Web search, Shopping, Keepa, Coupons) is preserved as a "Credentials" section with a Pro upgrade affordance

### Improvements

**Settings — redesigned layout:**
* a richer PriceDrop Pro banner at the top with an upgrade button (or an "Active" chip when subscribed) and a details link
* a dedicated AI configuration entry card (providers · models · API keys · call budget)
* Tracking, Privacy, and About sections now use the shared gray uppercase section label (icon + ALL-CAPS text above the card) consistent with the design system spec

### Fixes

* Pro screen: the plan toggle "Monthly – $5.99/mo" chip no longer wraps to two lines — the Annual/Monthly chips now share the row evenly and keep their labels on one line
* AI configuration: provider status badges no longer wrap to two lines when a provider title is long (shared credential row fix)












































































## 0.3.0 (2026-06-22)

### Features

**Ask AI — persistent multi-turn chat:**
* conversation history now persists across app restarts (stored in Room `chat_messages` table)
* all previous turns are included in each API request so the assistant maintains context across multiple messages
* a "Clear chat" button in the top bar lets users start a fresh conversation

### Improvements

**Documentation** — provider setup and BYOK status:
* README: added "Getting your OpenAI key (BYOK)" step-by-step section; clarified that only OpenAI BYOK is functional today (other providers route to Pro until per-provider adapters land); updated data model table with `ChatMessageEntity`; updated architecture with `ChatMessageDao`

**AI Configuration** — credential save validation and consistent provider cards:
* each provider (OpenAI, Web search, Shopping, Keepa, Coupons) now shows Save, Test, and Clear actions with inline success/error feedback
* keys are format-validated on save and test — invalid keys are flagged instead of being silently accepted
* provider cards now use the shared design-system credential component for a consistent look across the suite

**Pro plans** — now uses the shared `ProTierCard` design-system component:
* Free / Pro / BYOK tier cards extracted to shared design module; visual output unchanged

**About** — version and privacy parity:
* About section now shows the app version plus a Privacy policy link, matching Shelf Snap and Scrybe

### Fixes

* restore missing `fillMaxWidth` import in `ProScreen` that caused a build failure after extracting `ProTierCard`













































































## 0.2.0 (2026-06-22)

### Features

**Watch** — redesigned filter chips and per-card actions:
* filter chips updated to All / Below target / Coupons / Needs check / Paused for clearer intent
* three-dot context menu on each card with Refresh, Pause/Resume, Open retailer, and Remove actions
* below-target banner shows savings amount when current price ≤ target
* last-checked timestamp footer with inline refresh spinner per card

**Drops** — section grouping and dismiss all:
* drops now grouped into Ready to buy · New coupons · Big drops · Historical lows sections
* section headers show a color-coded icon and drop count
* "Mark all done" button in the top bar dismisses all active drops at once

**Search** — alert type picker:
* confirm dialog now shows radio buttons to choose the alert type: Below target price / Any % drop / Coupon found
* selected alert type is persisted on the watched product

**Ask** — expanded suggestion chips:
* updated from 4 to 6 suggestion chips covering: find cheaper, good deal check, find coupons, compare, track until drop, free shipping filter

**Product detail** — Buy now and tracking rules:
* "Buy now" button opens the retailer URL directly in the browser
* "Tracking rules" card shows target price (with Edit link), alert type, and Pause/Resume toggle

**Settings** — privacy section:
* new Privacy section with local-first storage description, clear search history action, and export data action

### Improvements

* added `apps/price-drop/README.md` with features table, architecture diagram, data model, AI provider tiers, setup guide, and CI/CD section

### Fixes














































































## 0.1.0 (2026-06-21)

### Features

### Improvements

### Fixes

* ktlint formatting fixes across source files (trailing commas, annotation placement, multiline expressions, blank lines)















































































## 0.0.1 (2026-06-19)

### Features

**PriceDrop** — initial release:
* watch screen with live price watchlist, alert status badges, and coupon chips
* drops feed showing price drops, coupons found, and historical lows
* search screen for adding products by URL, keyword, or barcode
* barcode scan via device camera
* product detail with price history chart and multi-retailer offer comparison
* ask AI screen for shopping recommendations
* Pro tier and BYOK configuration
* onboarding flow for new users

### Improvements

**Live data** — wired the app to the TwoBits Worker (Pro passthrough):
* product search now calls the real `/v1/pricedrop/search` endpoint instead of placeholder results
* the Ask assistant now answers via the managed `/v1/chat/completions` proxy with a shopping-scoped prompt
* added a network layer (OkHttp + Gson) reusing `shared/network`, with friendly error mapping and bearer auth from the RevenueCat user id
* repository can now refresh current price, backfill Keepa price history, fetch coupons, and resolve scanned barcodes

**Tooling** — PriceDrop now has its own CI workflow (build + unit tests + Android lint on every PR) and a ktlint `.editorconfig`, matching Scrybe and Shelf Snap.

**Billing** — purchase/restore logic now runs through a shared `PurchaseDelegate` in the shared billing module, removing duplicated billing orchestration across the apps.

**Background price checks** — the app now actually tracks prices on its own:
* a periodic WorkManager job refreshes price + coupons for every active product, honoring the check-frequency, Wi-Fi-only, and charging-only settings
* it generates drops on target-hit and big-drop (≥ alert threshold) crossings and posts notifications, gated by the quiet-hours toggle (22:00–08:00 local)
* three notification channels (price drops / coupons / provider issues); tapping a drop opens the app
* requests the Android 13+ notification permission on launch
* the worker resolves its dependencies via a Hilt entry point, so no custom WorkerFactory is required

**Product detail** — surfaced the data the model already tracks:
* price-history chart now plots observed price, effective price (incl. shipping/fees), and the target line, with 7D/30D/90D/All range selectors and a current/low/avg/high metrics row
* added a coupons section with verification-state badges (Valid/Untested/Restricted/Expired), discount labels, and copy-to-clipboard
* added an activity timeline (added / checked / dropped / coupon found / alert sent) with relative timestamps
* the price overview shows the effective price when shipping or fees apply
* toolbar refresh action pulls the latest price and coupons from the Worker on demand

**Data model** — expanded local schema for the full tracking experience:
* new `Offer`, `Coupon`, and `Activity` entities plus DAOs; `WatchedProduct` gains shipping/fees/seller/source/confidence and `PriceEvent` gains effective price
* added effective-price math (`item + shipping + fees − coupon`, never negative) with unit tests
* added a per-provider settings store (Off/BYOK/Pro modes + encrypted key storage) as the foundation for provider management

**AI Config** — per-provider routing and BYOK support:
* AI Config screen now shows a per-provider card (OpenAI, Web search, Shopping, Keepa, Coupons) with an Off / BYOK / Pro segmented toggle
* BYOK mode stores the user's API key and routes calls directly to the upstream provider; OpenAI BYOK bypasses the TwoBits proxy entirely
* Pro mode uses a fixed internally-managed model — not user-configurable

**Offer comparison** — multi-retailer price rows on Product Detail:
* `pdPrice` Worker handler now surfaces Rainforest's `sellers_results.listings` as an `offers[]` array alongside the buybox winner
* Product Detail refreshes competing-seller offers and shows them in an "Other sellers" section sorted by effective price (base + shipping)

**Tooling** — migrated to shared `gradle/libs.versions.toml` version catalog across all three apps; upgraded Compose BOM to 2024.12.01, coreKtx to 1.15.0, lifecycleRuntimeKtx to 2.8.7, and navigationCompose to 2.8.5

### Fixes

* barcode scan now resolves the scanned UPC through the Worker (`/v1/pricedrop/barcode`) and pre-fills the product before tracking, with a manual fallback when there is no catalog match — previously it returned a placeholder result after a fixed delay
* first launch now shows the onboarding flow exactly once, gated by a persisted `onboarding_complete` flag — previously the app always opened straight to the watchlist and the onboarding screens were unreachable
* Pro entitlement now checks `pricedrop_pro` (was defaulting to the shared `pro` entitlement)
* Pro upgrade CTA now initiates a real RevenueCat purchase (annual or monthly based on the selected plan) instead of a no-op; BYOK CTA routes to AI Config
* annual plan selection is now correctly passed through to the purchase flow — previously always purchased the monthly package regardless of selection
