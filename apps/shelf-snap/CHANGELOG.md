# Changelog

## Unreleased

### Features

### Improvements

**Deep research** — similar listings beside exact matches:
* similar listings stay even when exact matches are found
* their estimate shows as a check on the matches' price
* eBay sold pages keep sales of the same product line too
* those similar sales never set the item's sold price
* Debug info says what the eBay sold page held
* the research export says which app version ran it

### Fixes

**API keys** — keys stay in step across your TwoBits apps:
* removing a key here removes it from your other TwoBits apps
* leaving the screen straight after still removes it everywhere
* keys saved in another TwoBits app arrive on first start

* Shared: debug builds no longer print any service's API key in network logs

## 1.38.0 (2027-01-02)

### Features

### Improvements

* Shared: theme set up through the one TwoBits theme (no visual change)

### Fixes


## 1.37.3 (2027-01-02)

### Features

### Improvements

**Deep research** — a price even with no exact match:
* similar listings are kept, each marked worth more, about the same or less
* each says what differs, like more memory or a newer model
* the estimate comes from them when nothing is the exact item
* it needs two listings worth the same, or three around it
* searches quote the model number alone, and keep its product line
* eBay's own sold listings are read in the app's browser
* a listing found on eBay's sold page counts as a sale
* a site whose pages show no price stops being opened after two

### Fixes



## 1.37.2 (2027-01-02)

### Features

### Improvements

### Fixes

**Release files** — named by chip type:
* every APK's file name now says its chip type
* updaters like Obtainium then pick the file your phone runs




## 1.37.1 (2027-01-02)

### Features

### Improvements

**Smaller download** — a phone gets only its own engine:
* the APK is now built for phones with 64-bit Arm chips, which is nearly every phone in use, instead of one file that carried the AI engines for four chip types
* older 32-bit phones, Chromebooks and emulators have their own APK beside it on the release page

**Research browser** — results first:
* a search page's results are read before its menus and filters, so more of its listings are checked

### Fixes





## 1.37.0 (2027-01-01)

### Features

**Share photos to Shelf Snap** — from Hoardr or any app:
* share one or more photos to Shelf Snap and they open as a new draft item
* Hoardr's Sell with Shelf Snap hands over the item's photos and name this way
* only photos from other apps are taken, up to 12 at a time

**Tell me more on the phone** — with an on-device model downloaded, the item chat works on it when AI configuration picks the phone, or when there's no key; replies are slower than in the cloud

### Improvements

* Under the hood: the shared app kit's item chat and photo grid were hardened for the newer apps; nothing changes here
* Under the hood: the shared app kit leaves listings priced in other currencies out of the newer apps' values; nothing changes here
* Under the hood: the shared AI client can send extra request headers, which the newer apps use for Pro; nothing changes here
* Under the hood: the shared item reader can also value things known only by name, for barcode scans; nothing changes here
* Under the hood: photo cropping moved to a shared module that Hoardr, Given and Ruled also use; nothing changes here

### Fixes






## 1.36.0 (2027-01-01)

### Features

**AI review** — Deep research, renamed and on by default:
* a line under Research price says whether it will run
* the line also says what it costs

**Photo cropping** — crop any item photo to frame just the item:
* Crop from the camera's photo strip or the item's photo viewer
* free or square frame, and Full photo puts the original back
* cropped photos are what the AI analyses and what listings show

**Tell me more** — chat about an item to fill in its details:
* say what you know, like the model, size or wear
* every field and listing it touches is updated, with Undo
* flags price research that's out of date after a model change

**Research list** — folds as listings are read:
* a progress bar and only the pages still being read
* read pages move into Found, Not this item and Couldn't read
* one group shows at a time

### Improvements

* saved AI keys are now shared with the new TwoBits apps Given, Hoardr and Ruled too, and the shared code gains an item module for them; Shelf Snap is otherwise unchanged

* the shared research list can show used finds in a group of their own, for PriceDrop; Shelf Snap's list is unchanged

### Fixes

* a listing found by two searches counts once more often: more tracking tags come off its link
* the shared page reader also reads a page's product category and codes; Shelf Snap doesn't use them yet







## 1.35.5 (2026-12-30)

### Features

### Improvements

* the in-app browser also notes each page's links, for PriceDrop's store search; Shelf Snap's research is unchanged

### Fixes








## 1.35.4 (2026-12-30)

### Features

### Improvements

* Deep research runs on a research engine shared with PriceDrop, with the same searches, reads and results

### Fixes









## 1.35.3 (2026-12-30)

### Features

### Improvements

### Fixes

**Duplicate listings** — the same listing no longer counts twice in market research:
* Tracking tags are dropped from search result links
* Priced pages from the first pass aren't opened again by Deep research










## 1.35.2 (2026-12-30)

### Features

### Improvements

### Fixes

**Listing page prices** — the research browser reads the price a page shows:
* used when the page's hidden data gives no price
* struck-out and hidden prices aren't taken
* a page that names another currency keeps it











## 1.35.1 (2026-12-30)

### Features

### Improvements

* builds and releases fetch libraries from Google's mirror of Maven Central first, so its download limits stop failing them

### Fixes












## 1.35.0 (2026-12-29)

### Features

### Improvements

**Services** — setting up a search service takes one step:
* saving a new key turns the service on for market research
* each service's on/off switch is on its own row, so there's nothing to expand

### Fixes

**Search fallback** — when a search service stops answering:
* Searches move to another service you have on, within budget; failed ones cost nothing
* With no other service on, one more try on a fresh connection, within budget
* Dead connections are found and closed sooner
* The Market tab names the failed service and what to do
* Deep research skips its own searches when no search works

**Deep research speed** — pages are read faster and dropped listings are explained:
* A page read ends once its price shows, not at the time limit
* Five pages are read at once, up from three
* A browser Android shuts down to free memory no longer closes the app
* Gone or blocked pages are read once; a page that timed out can be retried
* Results that name nothing of the item aren't opened
* More matches without a price get their page opened, from any search service
* A line counts listings found, checked, priced and set aside, by reason; a listing that set the price counts as checked













## 1.34.15 (2026-12-28)

### Features

### Improvements

**Price research** — clearer prices and fewer wrong listings:
* Searches leave out a colour taken from the description, so a listing that doesn't name the colour still turns up
* Craigslist searches return listings instead of search pages
* A size or measurement like 32x30, 20V, 128GB or 18-55mm is no longer taken for the model, while models like 5600G stay, and a number in the title, like a set number, stays in the search
* When no model is saved, items made to fit or copy the brand ("compatible", "fits", "for" before the brand, "inspired", replicas), accessories like cases and chargers (when the title is about the accessory, not a detail of the item), and items sold for parts or not working no longer count as other models
* "Which one is yours?" also offers the models of listings used in the price, and no longer offers clothing sizes or capacities
* Each platform's suggested price says how many listings it comes from
* Under the confidence, a line says what would raise it, such as picking your model when there are models to pick from

**Screen slides** — switching tabs slides left or right by where the tab sits on the bar, and screens you open slide in from the right and back out the same way

* the shared agent can carry earlier turns of a conversation into a new run; nothing in this app uses it yet

* shared design gains a helper that lets a screen resize with the keyboard; Shelf Snap doesn't use it yet

* build tools: Android Gradle plugin 9.5.1 → 9.5.3, a patch update with no change in the app

### Fixes

**Light mode** — the teal used for buttons, links and icons is a shade darker, so it is easier to read on every light background

**Market tab** — wording and layout fixes:
* The Apply buttons beside each platform's price no longer wrap one letter a line
* A listing whose page is gone no longer also shows as a match without a price
* The price bar's circle is labelled as the suggested price, and listings in other conditions say they weren't counted when the price left them out
* Counts read "1 more search" and "1 comparable listing" instead of plural forms

**Item save buttons** — Save draft and Confirm now say when they've saved
* "Saved as a draft" or "Item confirmed and saved" shows above the buttons
* before, they saved silently, so a tap looked like nothing happened
* screen readers now hear which condition chip is selected














## 1.34.14 (2026-12-26)

### Features

### Improvements

**Research browser** — the browser that reads listing pages now lives in code PriceDrop shares, with no change to how it works here: it still reads in a browser profile of its own

### Fixes















## 1.34.13 (2026-12-26)

### Features

**Pick the listings** — after Deep research, the research tray lists every listing it found:
* tap + on a listing set aside, or one read but not used, to count it in the price
* tap × to leave one out, such as a TV that a search for its remote turned up
* a listing you dropped can be added back with one tap, just as it was, sold or not, even if its page now says it's gone
* a listing added from the tray keeps whether the research found it sold

**Export run data** — Debug info has an Export all run data button that shares the item, every search, page and listing, the tray and the run's log lines as one JSON file

### Improvements

**No model, no exclusions** — when your item has no model saved, listings of other models of the same kind now count toward the price instead of being set aside, and the tray marks them

### Fixes

**Facebook prices** — the research browser reads the price on Facebook listings:
* a price cut ("$8" with "$10" struck through) gives the new price
* a listing whose page title says more than its heading is still found
* a Facebook listing with a Log in button no longer reads as needing you to sign in
















## 1.34.12 (2026-12-26)

### Features

**Which one is yours?** — when Deep research can't tell which model you have:
* the result lists the models it found, most listed first
* tap the one on your item's label to save it and research again with it

### Improvements

### Fixes

**Research tray** — clearer labels after a run:
* a page read with a price that the research didn't use now says so, instead of just Read
* a Facebook listing that tries to open the Facebook app says that, instead of a code name

**Page reader** — prices from pages with no listing data:
* a Facebook Marketplace listing now gives the price shown right under its title, as you see it when you open it
* eBay listings are read by the in-app browser like other marketplaces, and their prices count; Use this page takes them too
* a page that shows a bot check (eBay's "Pardon Our Interruption") waits for you as a bot check, not as a sign-in
* Poshmark, Etsy and Swappa listings are opened by the in-app browser too, not just priced from search results

















## 1.34.11 (2026-12-25)

### Features

**Research tray** — see the in-app browser at work on the Market tab:
* while Deep research runs, each page it opens shows live: reading, read with its price, needs you, or gone
* afterwards the tray stays with the result and says how each page counted: used in the price, set aside and why, or waiting for you
* tap a page to open it in the app's browser, sign in if the site asks, and tap Use this page to add its price
* drop a listing from the price with its close button; the price is worked out again either way
* pages can be added or dropped once the research finishes, and a listing added again keeps a proven sale
* quick drops one after another all count
* a page you added and then dropped stays in the tray, so you can add it again
* only a single listing can be added, not a search or shop page
* the research reader keeps a browser profile of its own where the phone supports it, so your sign-ins stay out of its reads

### Improvements

### Fixes

**Deep research** — fixes from the Dec 25 evening run:
* matches priced after the model finished now count in the price, not just the one it cited
* listings the site says are gone (HTTP 410 or 404) are set aside, not shown as Verified
* eBay rows under the in-app reader say whether Jina read them or why not
* a stopped run's searches no longer show as failed searches in Debug info

**Deep research** — more listings to compare:
* once the model number is known, every marketplace gets a specific search and a generic one (brand and what the item is)
* a search with no generic words counts only the searches it ran against the run's spending cap
* also searches Etsy, Poshmark and Swappa, from Google's results only: their pages aren't opened
* keeps up to 16 search results instead of 12
* with a pricier search service such as SearchAPI, the extra searches are left out when they'd use up the run's cost cap
* the generic search must say what the item is, never just the brand and a broad category like "Sony electronics"
* the photo identifier now names what the item is in its title, with the model number, e.g. "Sony voice TV remote RMF-TX520U", instead of just "Electronics"


















## 1.34.10 (2026-12-25)

### Features

### Improvements

### Fixes

**Deep research** — fixes from the Dec 25 in-app reader run:
* matched listings with no price are now opened before pricing; removed ones are set aside
* the model-number search runs on all marketplaces at once, not one by one
* Craigslist's Google links get a long enough wait to resolve
* Debug info shows what the page reader saw on each page; it also reads a listing's own microdata price when its offers agree



















## 1.34.9 (2026-12-25)

### Features

**Page reader** — new In-app browser option (beta) for sites that block cloud readers:
* opens listings in a hidden browser on your phone, no key needed
* reads the price from the page's own listing data when it's clear
* reads 3 pages at most at once, slowly per site; eBay pages still use Jina
* Debug info shows when a page's own data gave the price

### Improvements

### Fixes

**Deep research** — fixes from the Dec 24 Sony remote run:
* late Google links get one more lookup, so Craigslist results count
* a found model number is searched on every marketplace in one step
* a match whose text shows one clear price is priced
* Debug info counts priced matches and matches without a price




















## 1.34.8 (2026-12-23)

### Features

### Improvements

### Fixes

**Deep research** — fewer results lost before the model sees them:
* searches keep accented and non-Latin letters, so "Pokémon" and Japanese titles search whole
* the research model sees every price in a listing's text, not just the first lines
* its follow-up marketplace searches look only at listing pages, like the standard searches
* Google's encrypted redirect links (results past the top three) are resolved through Serper's and SearchApi's own free resolve endpoints, so most first-round results count as listings again; one that can't be resolved yet still counts when its search was limited to a marketplace's listing pages, and is never sent to the page reader
* Craigslist post pages in the newer `/view/d/` form are recognized
* when nothing matches exactly, a rough range from close single-item variants is shown (bundles, lots and multi-packs are left out), clearly not the item's price
* the footer counts only the pages Deep research itself opened ("more pages opened"), matching the debug totals
* a listing of the same brand and kind with the item's features can count as a match when the item's own model is unknown
* a listing found again by a follow-up search is no longer counted twice in "Checked N results"
* follow-up Facebook Marketplace searches accept "facebook" as well as "fbmarket"
* a condition read from page text keeps only its first phrase, not the rest of the page
* asking to open a link that couldn't be resolved no longer uses up a page read or turns the page reader off
* a near match's price for the range must read as its listing price (title, leading the snippet, or after "price"/"asking"), never a shipping or fee amount
* the headline says close variants were found, instead of "no listings match", when it shows their price range
* a replay test runs the Dec 22 Sony remote run offline (no paid calls) through the real search, page checks and Deep research code





















## 1.34.7 (2026-12-22)

### Features

### Improvements

### Fixes

**Deep research** — clearer when it can't price an item:
* a listing judged a match but without a usable price is shown with the reason, instead of "no listings match"
* when close models can't be told apart, it says what to check, such as the model number on the back
* a blocked or sign-in page no longer wipes the price its search result showed, and counts as "couldn't be read"
* steps name the marketplace and the listing instead of cut-off search text and internal ids
* search and page counts agree across the steps, the summary line and Debug info
* the warning no longer says "no verified sold prices" when the sites searched only show asking prices
* Debug info lists a few links a search found that weren't listings






















## 1.34.6 (2026-12-21)

### Features

### Improvements

### Fixes

**Market tab** — a price based on sales only says how fresh it is when the sales have dates
























## 1.34.5 (2026-12-20)

### Features

### Improvements

**Market tab** — prices worked out the way buyers see them:
* headline is the median for your item's condition, so one odd listing can't swing it
* typical range shows the middle half of prices
* each price says how many sales or listings back it and how fresh they are
* each platform shows what a sale nets after fees, as an estimate

### Fixes

* confidence can only drop when listings are few, never rise

























## 1.34.4 (2026-12-20)

### Features

### Improvements

### Fixes

**Market prices** — asking prices are no longer counted as sales:
* eBay's sold search now returns active listings, so they count as asking prices
* the headline says "asking price" when no sale was found
* the AI can't call a listing sold unless its source says so

























## 1.34.3 (2026-12-20)

### Features

### Improvements

**Market research** — searches and usage you can check:
* searches use the item's model number and a few words from its title and description, not just the brand
* search, category and brand pages and other countries' eBay sites no longer count as listings
* the Debug info and debug log show each run's calls and tokens per service, including every Deep research step
* AI configuration shows the text model and the on-device model once each instead of in every job's card

### Fixes

* research keeps its result when you leave the item before it finishes, and a failure shows when you come back
* a research run that matched no listings now shows what it searched instead of an empty Market tab
* Build: code generation runs one module at a time and fails loudly if it produces nothing


























## 1.34.2 (2026-12-19)

### Features

### Improvements

### Fixes

**AI configuration** — model prices sit under the model name, so names no longer break

* Shared: back-to-back on-device jobs reuse the loaded model instead of loading it again



























## 1.34.1 (2026-12-19)

### Features

### Improvements

### Fixes

**Deep research** — keeps listings it used to drop:
* checks sent together with the answer now count
* prices further down an opened listing can be confirmed




























## 1.34.0 (2026-12-19)

### Features

**Deep research (beta)** — an optional price check that works like a careful reseller:
* turn it on in AI configuration → Market research (off by default)
* checks each listing and sets aside lots, parts and wrong variants
* searches again on Mercari, OfferUp and others when results are thin
* the Market tab shows how it priced the item and what it set aside

### Improvements

### Fixes





























## 1.33.4 (2026-12-18)

### Features

**Bottom bar** — Inventory, Summary and Settings are now at the bottom of the screen:
* The Summary and Settings icons are gone from Inventory's top bar, since both are on the bar
* The camera button stays where it was; Settings opened from the camera still has a back arrow

### Improvements

* AI settings > Models shows where each downloaded on-device model runs (GPU or CPU), why it fell back to the CPU, and how long the last load took; **Check** loads the model and times a short reply, **Try GPU again** clears a remembered GPU failure, and the Debug Log's engine-loaded entries now name the backend and load time

### Fixes






























## 1.33.3 (2026-12-18)

### Features

### Improvements

**Pro screen** — prices now come from Google Play, in your currency:
* The monthly and yearly plans show the price Google Play will charge, with the yearly total first and the per-month figure as a note
* A line under the Upgrade button says the plan renews automatically until you cancel in Google Play
* Terms of use and Privacy policy links at the bottom of the screen

**Settings** — new Terms of use and Licences rows under About:
* Terms of use covers subscriptions, renewals, refunds and AI results
* Licences lists the on-device models and open-source software

* Targets Android 16 (API 36); CI and the dev container install platform 36 and build-tools 36.0.0
* Robolectric screen tests keep rendering at API 35, because Robolectric needs JDK 21 for API 36 and CI runs JDK 17

### Fixes































## 1.33.2 (2026-12-18)

### Features

### Improvements

* Shared: a common client for cloud embeddings from OpenAI and Google Gemini (used by Scrybe only), and CI now runs the shared network and on-device AI library tests

### Fixes
































## 1.33.1 (2026-12-17)

### Features

### Improvements

* Shared: new on-device models from Liquid AI: LFM 2.5 1.2B, and LFM 2.5 1.6B Vision, under the LFM Open License
* Shared: a common client for Anthropic and Google Gemini keys, and Anthropic and Gemini keys can be shared between TwoBits apps (not used in this app yet)
* Shared: on-device AI tries the phone's GPU first and falls back to the CPU; a model whose GPU load fails or crashes stays on the CPU from then on
* Shared: the on-device model catalog knows a Parakeet speech model family (used by Scrybe only)
* Shared: the on-device AI library can load an embedding model and the model catalog knows an embedding task (used by Scrybe only)
* Vision and reasoning model lists drop the retired GPT-5 models and add GPT-6.1 Terra and GPT-6 Luna; a saved choice of a removed model moves to the new default

### Fixes

* Photo analysis and price research work again: OpenAI shut down gpt-5-mini on 11 Dec, so they now use GPT-6.1 Terra and GPT-6 Luna

































## 1.33.0 (2026-12-15)

### Features

* Shared: new on-device models: Qwen 3.5 0.8B, and Qwen 3.5 2B Vision (it can also read item photos)

### Improvements

* Shared: tests for on-device model downloads and the one-model memory guard
* Shared: an opt-in check that the on-device model checksums still match Hugging Face
* Shared: on-device AI now runs on LiteRT-LM 0.20.1 with thinking turned off, so Qwen 3 replies come about 2.5x faster

### Fixes

* A build where a shared module's generated setup code comes out empty now stops with a clear error instead of producing an app that crashes on some screens
* Shared: Gemma 4 E2B and E4B download again after Hugging Face replaced both files on 14 Dec
* Shared: Qwen 3 1.7B answers the prompt again, and Qwen 3 0.6B moves to a newer file that works on the new runtime
* Shared: importing a model file by hand now checks it against that model's known checksum for every on-device model, not only Gemma


































## 1.32.17 (2026-12-14)

### Features

### Improvements

* Screen tests that open each main screen on a computer (no phone or emulator) and save a screenshot of it

### Fixes



































## 1.32.16 (2026-11-15)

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
* The shared AI source selector can now offer an Off choice

**Consistency** — Shelf Snap now uses the shared TwoBits screens:
* Inventory search, loading and empty states match the other apps
* Deleting an item uses the standard confirmation
* Item detail and Summary use the standard loading indicator
* The Inventory search field has a labelled clear button and a keyboard Search key
* "Total summary" and other titles use sentence case

* Build tooling updated: Kotlin 2.4.21, Android Gradle Plugin 9.5.1, KSP 2.3.13, Gradle 9.8.2

### Fixes




































## 1.32.15 (2026-11-02)

### Features

### Improvements

**Pro pricing** — one consistent price everywhere:
* Shelf Snap Pro now costs $3.99/mo, or $2.99/mo billed annually
* Settings and the Pro screen now always show the same price

**Local model delete** — no more accidental multi-GB deletes:
* Deleting a downloaded model now asks first and shows the space it frees
* Delete buttons are larger and easier to tap

### Fixes

**Camera** — controls no longer hide under the system bars:
* Close, Flash and the shutter tray stay clear of the status and navigation bars
* Removing a captured photo can be undone from a snackbar
* Close, Flash and remove buttons are larger and labelled for screen readers
* API key fields turn off autocorrect

**Accessibility** — clearer labels and colors:
* Clear-search, photo arrows and photo tiles are now announced by TalkBack
* Listing status is a plain badge instead of a button that does nothing
* Green is reserved for good outcomes on the Market tab
* Light theme cards and sheets use teal surfaces instead of stray purple

**Pro screen** — removed a placeholder renewal date:
* No longer shows "renews Jul 15, 2026"
* Points you to Google Play to manage billing and renewal





































## 1.32.14 (2026-10-14)

### Features

### Improvements

**Shapes & spacing** — matches the design-system mockups:
* Corner radii now use the shared shape scale everywhere
* Section spacing across Services and AI configuration tightened to match

**Colors** — palette reconciled with the mockups:
* Teal-tinted surfaces replace the shared navy neutrals
* Secondary moves from blue to green
* Estimate label moves from brown to amber
* A few status badges moved off green to a neutral tint

**AI configuration** — flatter cards, clearer key state:
* Market research and listing summary cards are now flat, not elevated
* "No key" chip shown when BYOK has no saved key

**Services** — provider rows do more:
* Each provider's "enabled for market research" switch now lives inside its own row
* Page reader picker appears once Firecrawl has a saved key, not just once it's freshly tested

**Settings** — clearer storage view:
* Storage bar now shows the database's own share as a second segment

**Debug log** — consistent copy, respects filters:
* Crash dialog buttons read "View debug log" / "Close"
* Share and Clear now respect the active filter chip

**Background tasks** — one footer, not two:
* Local analysis and market research now collapse into one "2 tasks running" card when both run at once

### Fixes






































## 1.32.13 (2026-10-10)

### Features

### Improvements

### Fixes

* Removed a dead, unused shared `ProviderType` enum from `shared/api-keys` — no behavior change.
* Fixed the on-device badge check on item detail to compare against the `ExecutionMode` enum's own name instead of a hardcoded `"LOCAL"` string literal.
* The shared on-device model list now has a way to mark a model as import-only (no download URL) — currently unused by any shipping model, but needed before a future model that only supports manual import can be added safely.
* Fixed the shared on-device model list's Retry button for a failed import-only model, which called the (nonexistent) download path instead of re-opening the file picker — not yet reachable since no shipping model is import-only.
* Bumped the Gradle wrapper from 9.7.1 to 9.8.0 (Dependabot).







































## 1.32.12 (2026-10-09)

### Features

### Improvements

### Fixes

* Re-wired CI to build through the shared reusable workflow again, fixing the permissions gap that made the first attempt fail instantly; collapses ~75 duplicated lines back into one shared definition.







































## 1.32.11 (2026-09-27)

### Features

### Improvements

### Fixes

* Updated Gradle build tooling and plugin versions (Android Gradle Plugin, Kotlin, Kotlin Compose plugin, ktlint, detekt, KSP) via automated dependency updates.
* Bumped the Gradle wrapper to match the newer Android Gradle Plugin's minimum requirement.
* Opted out of Android Gradle Plugin 9's built-in Kotlin support and its new build DSL, since built-in Kotlin bundles an older compiler than this repo's on-device model dependency requires.
* Re-enabled a Gradle source-set option Android Gradle Plugin 9 tightened by default, needed for the in-app changelog asset to keep generating correctly.
* Reformatted Kotlin source across the app for new default style rules that shipped with the ktlint bump; no behavior changes.
* Raised the CI build's Metaspace limit, which Android Gradle Plugin 9's newer code-shrinking tool needed more of than the old cap allowed.









































## 1.32.10 (2026-09-26)

### Features

### Improvements

**On-device analysis** — now shows a "Processed on your device" badge.
* appears on results analysed fully on your phone

**Multi-photo analysis** — now works in local mode too:
* previously only the first photo was analysed locally, even with multi-photo on
* each photo is now analysed individually, then combined into one result
* the combined result shows the same on-device badge

### Fixes

* Consolidated the three near-identical per-app model-download workers into one shared implementation.
* Crash reports now include a short trail of recent app activity (screen changes, service lifecycle) for better context on what led up to them.
* Reverted an attempt to route CI through a shared reusable workflow — it made every CI run fail immediately, so CI still builds inline for now.
* Fixed a compile error in the new multi-photo local analysis code (a progress-tracker ID was typed wrong).










































## 1.32.9 (2026-09-26)

### Features

### Improvements

**Onboarding** — the privacy page now mentions fully on-device (local) AI analysis alongside BYOK and Pro, not just the latter two.

### Fixes

* Authorization headers are redacted from debug HTTP logs instead of appearing in plaintext.
* Removed an unused, unencrypted API-key storage class in `shared/api-keys` that had no live callers in any app.











































## 1.32.8 (2026-09-23)

### Features

**Market research footer** — stays visible no matter where you go in the app, and can be cancelled:
* it used to disappear the moment you left the item you were researching, even though research kept running
* tap it to jump straight to the full query-by-query and page-by-page research detail

### Improvements

**Local analysis footer** — can now be cancelled, and shows how long it's been running:
* the elapsed time used to be baked into the status text itself, changing its shape every second
* now it's its own steady reading next to the text, same as every other footer in the app

### Fixes

* no user-visible change: market research's new cross-screen footer looked like it survived navigating away from the item, but the research itself was still cancelled the moment you did — caught by review before this shipped












































## 1.32.7 (2026-09-21)

### Features

### Improvements

### Fixes

* no user-visible change: the shared progress footer gained an optional determinate-progress mode and a layout fix so a cancel button sits at the trailing edge — this app doesn't use either yet

**On-device AI** — fixed a crash that hit every local model on first use:
* app-store builds stripped code the on-device engine needed to start
* debug builds never showed this, only what you actually installed













































## 1.32.6 (2026-09-21)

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

* no user-visible change: this app's own import of pre-merge logs was never affected by the bug fixed in the other two — its old reader tolerated the missing field that the shared one did not

* no user-visible change: Shelf Snap's Debug Log now uses the same shared implementation as the other two apps instead of its own copy, and reads existing logs unchanged

* no user-visible change: two of the three apps now share one Debug Log implementation; this app still has its own copy and moves over next

* no user-visible change: restored an annotation on the shared Debug Log's entry-type enum that was dropped when the code moved into its own module — this app still uses its own copy, so nothing changes here yet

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

* no user-visible change: market research now sizes its evidence to the context window of the model you picked, instead of one figure chosen for the largest — a real defect, but on-device crashes are not resolved by it

* no user-visible change: fixed a build-breaking API-level error in the previous commit's native-crash-trace capture — caught by CI, so it never shipped

* no user-visible change: the rule that decides "the last run crashed" is now a plain function covered by unit tests, and shared-module tests finally run in CI instead of being skipped silently

**False crash warnings** — the app no longer reports a crash that never happened:
* a normal launch with no AI activity no longer triggers the warning

* no user-visible change: the Debug Log file is now size-capped, and its launch entry is written off the main thread

* no user-visible change: the local-analysis footer's card now reaches the true bottom edge the same way Scrybe's does — this app's version wasn't visibly broken, fixed for consistency

* no user-visible change: the local-analysis and market-research footers now both use a shared `ProgressFooter` component (also used by Scrybe) instead of two separate one-off composables — same look and behavior

* no user-visible change: market research's on-device synthesis step now logs memory and a model-loaded marker to the Debug Log, matching local vision analysis, so a native crash there is diagnosable instead of leaving no trace

* no user-visible change: local listing refinement now logs memory and a model-loaded marker to the Debug Log too, closing the same gap for the last remaining on-device call

* no user-visible change: a "Previous run ended in a crash" Debug Log entry now includes the OS's own native trace when available, not just the coarse crash reason

* no user-visible change: the Debug Log now records a device fingerprint (model, Android version, CPU, RAM) once per launch, since on-device crashes vary a lot by device














































## 1.32.5 (2026-09-16)

### Features

### Improvements

### Fixes

**Local AI errors** — on-device AI failures now show the real reason, not one generic message:
* a memory shortage now names the model and free space needed
* a failed local listing refinement now shows an error instead of nothing

**Debug Log** — a search provider timing out now reads as a plain timeout, not a cryptic crash-looking stack trace:
* affects the "web-search" entries recorded during market research















































## 1.32.4 (2026-09-13)

### Features

### Improvements

**Call budget estimate** — AI configuration now shows an estimated per-item API call cost:
* a precise breakdown for vision and listing generation
* a note that market research's own cost varies by item and enabled providers, instead of a misleadingly small fixed number

### Fixes

**Local AI** — on-device Gemma analysis no longer silently kills the app when the device can't fit the model:
* checks free memory before loading and shows a clear error instead of crashing
* only one local model runs at a time, instead of several loading at once
* the Debug Log now records why the previous run ended (out of memory, native crash, etc.) and how long the model took to load

* no user-visible change: migrated the AI configuration and Services entry cards onto a new shared SettingsEntryCard component — same look, now shared with PriceDrop and Scrybe

* no user-visible change: AiNoKeyWarning gained an optional message parameter (used by PriceDrop) — Shelf Snap's call sites are unaffected and render identically

**Progress footers** — the market-research and local-analysis progress footers no longer leave a dead strip of untappable UI below them: * they now properly resize the screen instead of floating on top of it, matching the same fix in Scrybe
















































## 1.32.3 (2026-09-04)

### Features

**Local models** — import downloaded model files directly from AI settings:
* choose a local model file instead of downloading it again
* the small-model catalog changed: Gemma 3 1B and Gemma 3 270M are no longer offered (their generic download requires accepting Google's license, which a direct link can't do) — Qwen 3 0.6B and SmolLM2 360M take their place

### Improvements

**Local analysis** — progress now shows model loading and generation status:
* elapsed time updates while native generation is waiting or running

### Fixes

* no user-visible change: fixed a ktlint formatting violation (unwrapped multi-param function signature) — caught by CI before merge, so this never shipped

* no user-visible change: fixed two bugs in this PR's own new local-ai streaming/cancellation code (shared by all three apps) — multi-chunk responses were truncated to their last streamed fragment, and cancelling generation mid-flight left native generation running — caught by review before merge, so neither ever shipped

* no user-visible change: fixed the new Import button crowding the model details column on narrow phones in the shared Local Models panel — caught by review before merge, so this never shipped

















































## 1.32.2 (2026-08-31)

### Features

**Firecrawl page reader** — an alternative to Jina AI for reading listing pages:
* bring your own Firecrawl API key in Settings → Services
* pick which reader does the reading when both are configured

### Improvements

### Fixes

* no user-visible change: confirmed Firecrawl's scrape response nests markdown under `data` (verified against both official SDKs' own response parsing) and simplified the reader's parsing accordingly

* no user-visible change: Firecrawl reads now pin a US location — live-tested against a real eBay listing, without it eBay served a GDPR cookie-consent shell instead of the actual page


















































## 1.32.1 (2026-08-27)

### Features

### Improvements

### Fixes

**Models tab** — a long model name no longer wrecks its own row:
* the size text could wrap one character per line next to a long name
* the model name now truncates instead of squeezing its neighbor

* no user-visible change: fixed a Kotlin compile error in the shared `LocalModelPanel` row-squeeze fix (a stray import shadowed `Modifier.weight()`) — caught by CI before merge, so this never shipped



















































## 1.32.0 (2026-08-25)

### Features

### Improvements

**Models tab** — the Storage list is now expanded by default, right where it's needed, instead of collapsed behind a generic "View" tap.

### Fixes

**Models tab** — Import button temporarily removed while it's redesigned:
* download remains the way to install a model in-app for now
* per-model Import returns as one top-level action, matching Scrybe




















































## 1.31.0 (2026-08-23)

### Features

### Improvements

**Models tab** — view and manage on-device model storage:
* shows every installed and leftover file with its exact size and the on-disk storage path
* clears bytes left behind by a removed model option, or a failed download/extraction nothing else could ever find or delete, with a confirmation before deleting
* Import lets you install a model from a file you already have (e.g. downloaded on a computer) instead of downloading it again in-app

### Fixes

* no user-visible change: fixed a Kotlin compile error in the shared `LlmModelDownloadCoordinator.importFrom()` (type-inference and cross-module smart-cast issues) — caught by CI before release, so this never shipped





















































## 1.30.0 (2026-08-16)

### Features

### Improvements

**Crash recovery** — a one-time dialog on next launch if local analysis crashed:
* previously a native crash failed completely silently, with no way to tell it had even happened
* the dialog names what was running and links straight to the Debug Log

### Fixes

* fixed a crash on local photo analysis when a non-vision-capable model (Gemma 3 1B/270M, Qwen 3) was selected for Listing generation or Market research while Vision was also set to Local — the two features shared one "selected local model" preference, so picking a text-only model for one silently pointed Vision's native `generateWithImage()` call at a model it can't use, aborting the app with no catchable error. Vision now resolves its own model independently and only ever picks a vision-capable one (Gemma 4 E2B/E4B), showing a clear in-app error instead of crashing if none is downloaded.






















































## 1.29.0 (2026-08-11)

### Features

**On-device models** — Gemma 3 1B, Gemma 3 270M, and Qwen 3 1.7B added:
* Gemma 3 1B is a good default for lower-RAM devices
* Gemma 3 270M is the smallest/fastest option, for constrained devices
* Qwen 3 1.7B is a different model family entirely — an alternative if Gemma doesn't work well
* on-device vision analysis still only offers Gemma 4, the only variant it's been tested with

**AI configuration** — downloads move to their own Models tab:
* a new "Models" tab lists every on-device model with Download/Delete in one place, instead of scattered across Vision, Listing generation, and Market research
* each feature's Local option now just picks between models already downloaded
* picking Local with nothing downloaded yet shows a warning with a link straight to the Models tab

### Improvements

**Debug log** — on-device model downloads now show up, including failures:
* a failed download (a bad URL, a network drop, a checksum mismatch) previously only showed as an inline error chip in AI configuration, with no other record of it
* every download attempt — success or failure — is now logged

### Fixes

* removed the Gemma 3n on-device model option added in 1.28.0 — confirmed on a real device to fail with HTTP 401, since its HuggingFace repo gates the actual file behind a license click-through no matter the filename; re-added once a working unauthenticated source exists























































## 1.28.1 (2026-08-10)

### Features

### Improvements

**Debug log** — old crash and AI-call history now carries over on upgrade:
* previously the switch to the merged Debug log left pre-upgrade entries stranded and invisible
* now migrated in automatically the first time the app launches after upgrading

### Fixes

* fixed the Gemma 3n on-device model download added in 1.28.0 — it pointed at the wrong file name and always failed instead of installing
























































## 1.28.0 (2026-08-10)

### Features

**On-device model** — Gemma 3n E2B/E4B added alongside Gemma 4:
* try this if Gemma 4 crashes or freezes on your device
* an older, more battle-tested runtime pairing, at somewhat lower quality

**Settings** — Crash log and AI call log merged into one Debug log:
* crashes, AI calls, and service calls now show as one chronological timeline
* web search and Jina Reader calls are now logged too — previously invisible
* filter chips narrow the view to just crashes, AI calls, or services
* Share now exports whatever's currently visible, filtered or not

### Improvements

* bumped the on-device LLM runtime (litertlm-android) to 0.15.0 — its changelog includes a fix for re-entrancy issues on concurrent engine initializations, relevant since some local-AI paths construct more than one engine at once

### Fixes

























































## 1.27.0 (2026-08-08)

### Features

**Settings** — new AI call log, next to AI configuration:
* every local and cloud AI call is now recorded with timing
* covers vision analysis and listing refinement so far
* a call that crashes mid-run still leaves a "started" entry behind it

### Improvements

* Shared: retriggered CI for all three apps after a GitHub Actions billing gap (no functional change)

### Fixes

**Progress toasts** — now follow the app's actual theme in dark mode:
* the local-analysis and market-research toasts used a fixed inverted color
* looked like a light popup even with the app set to dark mode
* now uses the same surface color as the rest of the screen


























































## 1.26.0 (2026-08-06)

### Features

**Market research** — local Gemma can now write up the estimate:
* web search still runs through your configured Services providers
* on-device Gemma synthesizes the price estimate instead of OpenAI
* no OpenAI key needed for this path — only a downloaded local model

### Improvements

### Fixes

**Settings** — Services moved to its own menu item:
* was nested inside AI Configuration instead of a top-level row
* now sits directly below AI Configuration in Settings

**Local analysis** — analyzing a photo no longer crashes the app:
* the on-device engine was never configured for image input
* crashed natively before reaching the app's own crash log
* photo analysis now configures the engine correctly

**Market research** — local preflight now checks for a saved key, not just a toggle:
* the enabled toggle alone could pass with no key ever saved
* previously fell back to a silent model-only estimate instead of erroring



























































## 1.25.5 (2026-08-04)

### Features

### Improvements

**AI Configuration** — web search services split into their own section:
* SearchAPI.io, Serper.dev, Jina AI, and Brave Search moved out
* previously mixed into Credentials and Market research
* now in one new "Services" card below AI Configuration
* keys and enable/disable toggles are both in one place

**Local analysis** — a status toast now shows progress:
* slides up from the bottom while on-device Gemma analysis is running
* shows whether it's refining a listing or analyzing a photo

### Fixes

**Local analysis** — no longer freezes or crashes the app:
* starting analysis could freeze the UI or crash the app
* freezing came from running the on-device model on the main thread
* crashing came from decoding a full-res photo alongside a multi-GB model
* model calls now run in the background, and photos are downscaled first
* failures are now recorded to the crash log, not swallowed silently




























































## 1.25.4 (2026-08-04)

### Features

### Improvements

**Settings** — new crash log near the app version/privacy info:
* every app crash is now captured automatically, in full — not just an error toast
* view or share the full stack trace right from Settings, no computer or adb needed

### Fixes

**On-device models** — starting a Gemma download no longer crashes the app:
* a required manifest declaration for the download's background service was missing
* affected every attempt, from the very first tap





























































## 1.25.3 (2026-08-01)

### Features

### Improvements

**On-device models** — downloads are far more resilient:
* resumes after a dropped or stalled connection, instead of restarting from scratch
* retries automatically instead of failing on the first hiccup
* checks free storage before starting and cleans up abandoned partial files
* a failed download gets a Discard action next to Retry
* keeps downloading through screen-off or backgrounding, with a progress notification

* Gemma model download/state-tracking logic moved into a shared coordinator used by Scrybe and PriceDrop too, replacing three near-identical copies (no visual change)

### Fixes

* an interrupted model download could previously be misreported as fully installed and ready to use, since only file existence was checked, not completeness






























































## 1.25.2 (2026-08-01)

### Features

### Improvements

* market research search calls now have a hard 20s time limit (30s for page reads) — previously a slow-but-trickling response could run well past the intended timeout, since that only capped the gap between reads, not the call as a whole; one such call was observed stretching an entire research run past 100 seconds
* a marketplace's page-read candidates are now verified concurrently instead of one at a time — previously a slow read (now more likely on eBay, which reads via full browser rendering) serialized every later candidate behind it
* "Sources" now shows the same clean listing title as the matching "Comparable listings" entry, instead of the raw, sometimes-mangled title the search engine indexed for that page

### Fixes

* the market research progress toast now uses this app's actual teal/blue palette in both light and dark mode — it was silently falling back to Material3's generic default colors since the theme never defined them
* eBay page reads were silently failing 100% of the time — Jina Reader's default fetch got a short bot-check page instead of the real listing (consistently under the confirmation threshold), so eBay evidence never made it into comps; page reads for eBay now force full browser rendering, which reads eBay's real listing content






























































## 1.25.1 (2026-07-30)

### Features

### Improvements

* Market research's Debug info panel now shows raw vs. recognized result counts per query, and every Jina Reader page-open attempt with why it was or wasn't confirmed as a real listing — previously an empty comps list for a marketplace gave no clue whether nothing was found, results weren't recognized, or candidate pages failed verification
* Mercari/OfferUp/Craigslist/Facebook Marketplace core queries now use `site:` scoping like eBay's already did, instead of bare domain text that let unrelated pages mentioning the domain rank alongside real listings
* the research progress toast now animates between status updates (phase, detail line, running counts) instead of the text jump-cutting on every change
* fixed a ktlint blank-line-before-declaration violation in the marketplace URL matcher (no visual change)

### Fixes

* Mercari matches were silently including listings from Mercari's Japanese site (jp.mercari.com / mercari.jp) — URL-to-platform matching now requires the actual mercari.com domain
































































## 1.25.0 (2026-07-29)

### Features

**On-device AI is real now** — Gemma downloads in-app instead of a manual .gguf import:
* local listing generation now actually refines your copy, on-device
* local vision analysis (experimental) can identify items from a photo, on-device
* both share one downloaded model — no separate Moondream import anymore

### Improvements

* Shared: local-models gained a single-file download acquisition type, for Scrybe's Gemma fix (no visual change)
* fixed a build error in the shared local-AI module — a nonexistent `.text` property on the model response (no visual change)
* bumped the repo's Kotlin/KSP toolchain to 2.3.0 everywhere — required to compile against the on-device engine's litertlm-android dependency, whose newer releases all ship Kotlin metadata older compilers can't read (no visual change)
* bumped Hilt to 2.58 — 2.51.1's Gradle plugin couldn't find KSP's task class once KSP moved to 2.3.0; 2.58 is the newest release that still supports this repo's AGP 8.7.3 (2.59+ requires AGP 9) (no visual change)
* bumped Room to 2.8.4 — 2.6.1 predates Room's KSP2 support and crashed under KSP 2.3.0 (no visual change)

**Market research** — searches finish noticeably faster:
* a provider's eBay/Mercari/OfferUp queries now run at the same time, not one after another

**Market research** — a live status toast now shows research progress:
* slides up from the bottom while searching, verifying, and analyzing
* shows short marketplace names and a verified count that stays visible throughout
* the "found" count no longer drops when analysis starts

**Market research** — Craigslist and Facebook Marketplace are now searched too:
* both were previously skipped entirely, even as broadening queries
* expect fewer hits there — Facebook is barely indexed, Craigslist deletes sold posts

**Market research** — active listings are found, not just sold ones:
* eBay's sold-only filter no longer silently excluded every active listing
* the extra query now runs only for the provider that needs it
* other marketplaces already return a natural mix, so no extra query needed

**Market research** — Debug info now shows total API calls and which services ran:
* a new "API calls" section lists the total count and services used

### Fixes

**Market research** — active-listing evidence is now used correctly:
* a historical sales count no longer misclassified active listings as sold
* the managed (Pro) search path no longer stops after one marketplace hits 5 results
* active listings can now become comps instead of being silently discarded

































































## 1.24.2 (2026-07-28)

### Features

### Improvements

### Fixes

**Market research** — every marketplace is searched again, not just eBay:
* a quota bug let eBay results crowd out Mercari and OfferUp
* SearchAPI and/or Serper now search every marketplace directly
* Jina now verifies listings independently of its own search toggle
* Brave only searches as a fallback, skipping dead or blocked reads


































































## 1.24.1 (2026-07-28)

### Features

### Improvements

**Market research** — far fewer search calls for the same evidence:
* each provider now stops once it finds four real marketplace postings
* the same query is no longer fanned out to every provider at once
* real marketplace listings outrank blog and shop pages in the evidence

**Price analysis** — the plot now shows every comparable price:
* each listing price appears as its own bar, so the spread is visible
* the comp average is a separate circle, never mistaken for a real sale
* the plotted range always covers every price shown, active or sold

### Fixes

**Price analysis** — an AI guess no longer poses as sold data:
* with no verified listings it now reads "AI estimate", not "Avg sold price"
* the price range and plot are hidden when nothing backs them

**Sources** — only listings that back the estimate are cited:
* unrelated results the AI already rejected no longer appear
* a note explains that verified sold prices need SearchAPI.io

**Facebook Marketplace comps** — these were silently discarded:
* marketplace detection returned a platform key nothing could resolve



































































## 1.24.0 (2026-07-23)

### Features

### Improvements

**Screen margins** — content now sits closer to the screen edges:
* the outer margin tightened from 16dp to 12dp across every screen for more usable width

### Fixes




































































## 1.23.3 (2026-07-23)

### Features

### Improvements

**AI categories** — analysis now assigns consistent resale-friendly categories:
* clothing, home goods, media, toys, and other items use a shared taxonomy
* common AI terms such as apparel and kitchenware map consistently to those categories
* similar labels no longer split matching items across near-duplicate groups

### Fixes





































































## 1.23.2 (2026-07-22)

### Features

### Improvements

### Fixes

**Inventory list** — items now show again below the filter chips:
* the chip row was expanding to fill the screen and pushing the list off-screen






































































## 1.23.1 (2026-07-21)

### Features

### Improvements

### Fixes

**Photo upload size** — large captures are now actually downsized:
* a common 4032px-wide photo previously skipped resizing entirely

**Inventory filters** — selecting a filter with no matches no longer hides everything:
* filter chips and search stay visible; a "Show all items" action appears instead






































































## 1.23.0 (2026-07-19)

### Features

**Welcome walkthrough** — a four-page intro now runs on first launch:
* covers capture, AI review, cross-listing, and local-first privacy
* skippable, and finishes on the inventory capture action

### Improvements

**Better first steps** — the empty inventory now leads with capture:
* "Snap your first item" is the primary action; Settings is demoted
* the capture button shows a text label until the first item exists
* the welcome popup no longer covers the walkthrough
* the empty listing summary now jumps back to the List tab

**Market research** — the screen now reports its own status:
* a "Last researched" line shows when results were fetched
* research errors now appear on this screen, not just elsewhere

**Cross-listing** — FB Marketplace copy now matches Facebook's own listing form:
* condition text now reads New / Used – Like New / Used – Good / Used – Fair
* title length matches Facebook's real limit, tips cover photos and tags

**Vision analysis** — sharper photos and a real AI-written title:
* photos are captured and uploaded at much higher quality
* small text like model and serial numbers reads far more reliably
* the AI now writes a specific, marketable title directly

### Fixes

**Inventory cards** — readable status at a glance:
* condition badges are legible in light theme, not washed out
* "92% conf." is now "92% confidence"
* inventory filter chips fade at the edges instead of clipping

**Item title** — re-analyzing an item now actually saves its refreshed title:
* previously the field updated on screen but reverted on save

**Multi-photo analysis toggle** — Settings → AI now does what it says:
* off sends only the primary photo; on sends every captured photo
* previously every photo was always sent regardless of this toggle

**AI analysis toggles** — three more Settings controls now do what they say:
* condition detection off keeps condition manual, instead of always AI-set
* price estimate off leaves value blank, instead of always AI-filled
* auto-analyze now actually skips the manual Analyse tap on the first photo

**Removed "Keep original photos"** — it never affected app behavior:
* no compression or deletion path existed for it to control







































































## 1.22.1 (2026-07-15)

### Features

### Improvements

### Fixes

**Market research** — verified sold listings now produce reliable price comparisons:
* SearchAPI uses completed sales and preserves structured sold prices
* provider failures appear beside the exact query that failed
* unverified AI listings no longer appear as comparable evidence
* empty evidence no longer displays a misleading zero-price card









































































## 1.22.0 (2026-07-14)

### Features

### Improvements

* Shared: Codex now validates the sibling Worker workspace and PriceDrop discovery contracts (no visual change)

### Fixes










































































## 1.21.4 (2026-07-13)

### Features

### Improvements

### Fixes

**Screen transitions** — fixed a white flash on the edges during navigation:
* backgrounds now stay themed throughout the slide animation
* most noticeable previously in dark mode











































































## 1.21.3 (2026-07-13)

### Features

### Improvements

**Screen transitions** — navigation now matches Scrybe's directional slide motion:
* forward screens slide in from the right
* back navigation returns toward the left

* Codex and Claude now share deterministic local emulator navigation and visual regression tooling (no visual change)

### Fixes












































































## 1.21.2 (2026-07-12)

### Features

### Improvements

### Fixes

**AI configuration** — fixed a layout bug, decluttered credential rows, added missing-key warnings:
* fixed the Recommended tag wrapping into vertical letters
* credential rows show a compact colored dot instead of a text tag
* full descriptions, setup steps, and signup links moved to an info sheet (tap ⓘ)
* a search provider toggled on with no saved key now shows an inline warning













































































## 1.21.1 (2026-07-11)

### Features

### Improvements

**Internal: shared section-card components** — Settings and AI configuration screens now use shared `AppLabeledSectionCard`/`AiSectionCard`/`AppEmptyState` components instead of a private near-duplicate implementation, matching Scrybe and PriceDrop's card styling exactly

**BYOK clarity** — AI configuration now shows what's required vs optional:
* credential rows tag each key Required, Recommended, or Optional
* descriptions explain what breaks vs just degrades without each key

**Serper.dev search** — a cheaper alternative to SearchAPI.io:
* new BYOK search provider, off by default like Brave
* honors site: filters but has no dedicated eBay engine

### Fixes

**What's New — bold formatting** — item titles in the full What's New screen (Settings → What's New) now render bold, matching the automatic popup — previously only the popup applied bold weight to item titles, so the two "unified" surfaces looked inconsistent
**Internal: What's New last-seen key** — standardized on the same DataStore key name/type Scrybe and PriceDrop use, with a one-time migration from the old key so existing users don't see a spurious re-prompt of the popup
**Re-analyze — item title** — re-running AI analysis on an existing item now refreshes the title from the new brand/model/category, unless you've already typed your own title — previously the title stayed stuck at whatever it was when the item was first created, even after re-analysis found very different brand/model info
**Vision analysis — more specific titles** — the AI is now asked to identify the specific product/style name when it's visible in photos (e.g. "Air Force 1 '07"), not just a generic brand — this feeds directly into the item's auto-generated title
**Listing refine — better titles** — AI-refined per-platform listing titles are now explicitly composed to be specific and keyword-rich (brand + model + size/color + condition), the way experienced resale sellers write them, instead of a generic copywriting instruction with no guidance on title quality; size and color are now included in what the AI sees when refining a listing
**Inventory search — no-results state** — searching with no matches now shows a proper empty state (search icon + message) instead of plain unstyled text
**Back button accessibility** — every screen's back button now has a "Back" content description for screen readers, instead of none














































































## 1.21.0 (2026-07-03)

### Features

**Item title field** — items now have an editable Title field (Item Detail → Title, above Category). New AI-created items get a generated title (brand + model, or category as fallback); existing items show the same fallback until edited. The title is now used for the Inventory list, the listing preview, per-platform listing copy, and market-research search queries instead of each screen recomputing its own brand/model fallback

### Improvements

**What's New popup** — now renders the same polished, topic-grouped changelog formatting (bold topic rows with sub-bullets) as the full Settings → What's New screen, instead of a flatter list
**Internal: What's New popup** — de-duplicated the popup's version-tracking and changelog-loading logic into a shared `WhatsNewPopupCoordinator`
**Settings screen** — the Pro card and About/What's New/Privacy section now use shared design-system components, matching Scrybe and PriceDrop
**AI configuration** — now has a dedicated "Listing generation" section (separate from "Market research"), each with its own Pro / BYOK / Local source control and model picker, matching PriceDrop's per-feature layout — listing refinement is routed through the same Pro/BYOK logic as Vision and Market Research instead of always using your raw OpenAI key directly
**Market Research** — now fails immediately with a clear message ("Add an OpenAI key and enable at least one search provider…", "needs an active Shelf Snap Pro subscription…", or "is turned off…") instead of spinning for several seconds before a generic error when nothing is configured

### Fixes

**Changelog asset** — fixed a build bug where it was never bundled (the Gradle task pointed at a repo-root `CHANGELOG.md` that no longer exists) — the full "What's New" screen and the automatic popup were both silently rendering empty
**API keys** — (OpenAI, Jina, Brave, SearchAPI.io) now correctly show as "Connected" immediately after a cold app restart — the "Connected" badge was tied to this session's live validation result, which always starts unset, instead of to whether a key is actually saved; a re-test can still reset the validation feedback, but the saved key now always shows as configured
**Internal: Market Research preflight** — now refreshes the subscription status before rejecting a request — otherwise a cold-started Pro user could hit the "needs an active Pro subscription" error until they'd separately opened Settings once
**Internal: item title field** — editing an item's category, brand, or any other field no longer silently writes the title-field's fallback text (brand+model or category) into the persisted title — the fallback stays a display-only fallback until the title field is actually edited















































































## 1.20.0 (2026-07-02)

### Features

### Improvements

* internal: introduced the shared `local-models` and `pro` core modules (on-device model specs/state and managed-Pro policy contracts) that Shelf Snap will consume to unify local-model and Pro handling across TwoBits apps (no behavior change yet)
* internal: extended the shared `ProTierCard` (badge / price note / accent / compact comparison layout) and added shared Pro usage, spend-cap, and BYOK-note cards for the upcoming unified Pro screen (no behavior change yet)
* internal: Shelf Snap's on-device Moondream and Gemma models now implement the shared `LocalModelSpec` contract and the import flow uses the shared `LocalModelState` type (Absent/Acquiring/Ready/Error); local AI execution is still not implemented (the existing "not yet available" behavior is unchanged)
* the Pro screen now shows the managed monthly spend cap and the real per-feature allowances (replacing the placeholder "this month's usage" numbers), and the plan tiers use the shared design component
* the BYOK note now uses the shared wording making clear your key is used directly from the device and never routes through TwoBits managed infrastructure or your Pro allowance
* internal: `ItemRepository.analysePhotos`/`researchPrice` now dispatch on the shared `ExecutionMode` type instead of raw "pro"/"byok"/"local" strings, so the compiler enforces all three modes are handled at the exact call sites that decide whether a request goes to the worker, direct to the provider, or on-device; no change to behavior or persisted settings

### Fixes
















































































## 1.19.0 (2026-06-28)

### Features

### Improvements

**Market research — SearchAPI.io search:**
* added SearchAPI.io as a BYOK web-search provider (in Credentials) and made it the primary search for market research — it honors `site:` filters and returns real marketplace listings with links, where Jina returned eBay error pages and no usable links
* Jina AI is now used to read listing pages and as a search fallback; Brave remains a supplemental index
* fixed an over-long fallback search query (it embedded the full AI description) that returned 0 results

**AI configuration — all keys in one place:**
* OpenAI, Jina AI, and Brave Search keys are now grouped in a single Credentials section at the top of AI configuration — collapsible rows with masked keys and connection status, matching PriceDrop
* the Web search section now just toggles each provider on/off; the keys live in Credentials above

* internal: shared billing gained a one-time subscription-refresh helper used by sibling apps to avoid cold-start Pro mis-detection (no behavior change in Shelf Snap — its Pro/BYOK source is an explicit setting)
* internal: the shared credential registry's SerpAPI entry was renamed to SearchAPI.io (no behavior change in Shelf Snap)
* internal: the shared billing refresh helper now retries after a failed RevenueCat fetch rather than latching to Free (no behavior change in Shelf Snap)

### Fixes

* List tab: a sold listing can now be marked unsold (reverted to active) — previously a listing marked sold had no way to undo it

















































































## 1.18.0 (2026-06-27)

### Features

### Improvements

**Market research — marketplace search now honors site: filters:**
* managed (Pro) web search switched to SearchAPI.io, which respects `site:` operators — the previous Jina endpoint silently ignored them, so platform-targeted queries (eBay, Mercari, OfferUp) returned no marketplace evidence
* eBay-targeted queries use SearchAPI.io's dedicated eBay engine for structured sold-listing results
* generic item searches now use up to 50 characters of item name instead of 40, preserving more context for platform-targeted queries

**Shelf Snap Pro — independent subscription:**
* Shelf Snap Pro is now its own subscription (shelfsnap_pro entitlement), separate from Scrybe and PriceDrop Pro
* managed requests carry an app identifier so the Worker verifies the Shelf Snap entitlement specifically
* in Pro, the model for vision analysis, price research, and listing generation is chosen by the managed service, so we can tune quality/cost without an app update; BYOK still uses your selected model

**Vision model default** — item analysis now uses GPT-5 mini by default:
* default changed from GPT-5 ($1.25/$10 per 1M tokens) to GPT-5 mini ($0.25/$2 per 1M tokens) — 5× cheaper with comparable accuracy for draft generation
* existing model selection in AI Config is preserved; GPT-5 remains available

**AI Config — credential validation** — key verification is now consistent across all providers:
* saving a Jina AI or Brave Search key immediately tests the connection, matching OpenAI's save-and-verify behaviour
* a "Checking connection…" message is shown while any key is being verified
* success messages use "Connected to X" format across all three providers

### Fixes


















































































## 1.17.0 (2026-06-25)

### Features

* provider credential rows: added optional setup hint and Sign up link (used in PriceDrop; no visual change in Shelf Snap)

**Credential security** — your API keys are now encrypted on this device:
* OpenAI, Jina, and Brave keys stored with AndroidKeyStore AES-256/GCM
* saving a key in Settings silently mirrors it to Scrybe and PriceDrop
* a missing local key reads through from sibling apps on launch — no setup needed
* credential data excluded from Google Auto Backup; keys re-populate from siblings after restore

### Improvements

* cross-app credential bridge covers OpenAI, Jina, and Brave keys; future shared types silently skipped if unsupported

**Market research** — price research results load significantly faster and return more relevant sold listings:
* All search queries now run in parallel instead of sequentially, cutting total wait time from ~44s to ~10–15s
* Page reading (Jina Reader) also runs in parallel across the top results
* Search queries for items without a brand or model are now shorter and more targeted, producing real sold-listing results from eBay and Mercari instead of generic article pages

### Fixes



















































































## 1.16.0 (2026-06-23)

### Features

**Listing summary** — new screen after cross-listing shows per-platform expandable cards:
* Title, Description, Condition, Price, and Shipping fields each have a copy button
* title field shows character count against the platform limit
* "Copy all fields" copies everything to the clipboard at once
* "Refine" and "Refine all" call the AI listing copywriter to polish your draft

**Inline platform tips** — tips appear directly below each checked platform row:
* no expand/collapse needed — tips show when you check a platform, hide when you uncheck

**Unlist action** — active listings now have an Unlist button:
* tapping Unlist moves the listing to Unlisted and removes it from the active section

**Cross-listing flow** — platforms are now created as Drafts before going live:
* "List on X platforms" generates copy and navigates to the Listing summary screen
* "Mark listed" in the summary confirms the listing went live on a platform

### Improvements

**Market research** — platform-targeted queries always run, even for generic items:
* site:ebay.com/itm, mercari.com, and offerup.com queries generated for all items
* generic items previously got bare text queries that returned 0 sold listings

**Market research debug** — new expandable Synthesis prompt section:
* shows the first 800 characters of the AI system prompt used to synthesize price estimates

* market research: AI now instructed to copy exact source URLs rather than synthesizing them, reducing hallucinated comp links

**Comparable listings** — source attribution shown below the comps list:
* shows which platforms were searched and which AI provider synthesized the estimates

### Fixes

* market research: generic-item query descriptor now uses item.description + category (Item has no name field); fixes Debug/Release compile error




















































































## 1.15.0 (2026-06-23)

### Features

**Market research — page reading** — Jina AI now reads full listing pages for better price estimates:
* top comparable results opened via Jina Reader (r.jina.ai)
* estimates based on actual listing price, condition, and sold status — not just snippets

**Market research — debug info** — new collapsible panel shows exactly what happened:
* inline "search queries" expander shows the queries sent
* timings for search, page reading, AI synthesis, and total duration
* confidence factors: sold listings found, platforms covered, pages read, price variance

### Improvements

* Settings sections use shared AppSectionLabel (gray uppercase label above each card) — consistent with other TwoBits apps

**AI configuration** — Jina AI and Brave Search now have independent toggles:
* both can be active simultaneously for broader search coverage
* Jina searches and reads listing pages; Brave adds an independent search index
* with both on, results are merged and top pages are read via Jina

### Fixes

* AI config: Pro row "Not subscribed" badge no longer wraps to two lines on narrow screens





















































































## 1.14.0 (2026-06-22)

### Features

### Improvements

**AI Config key panels** — Jina and Brave key fields now use the shared credential card:
* consistent Save, Test, and Clear buttons with inline success/error feedback

* listing tips label now shows the platform name ("eBay listing tips") instead of generic "Tips"

* README: updated provider setup section with current model names and Jina/Brave key requirements

### Fixes

* Item Detail: "GPT-4o analysis" label now shows the actual model name used (tracked in UI state)





















































































## 1.13.0 (2026-06-22)

### Features

### Improvements

**Inventory** — sort and updated filter chips:
* Sort button now opens a bottom sheet with 5 options: Newest first, Oldest first, Value (high/low), A → Z
* filter chips updated to All · Drafts · Listed · Sold (replacing the Unlisted chip)
* Sold filter shows only items with at least one platform listing in Sold status

**Listing URL tracker** — track live listing URLs per platform:
* active listing rows show an "Paste listing URL after publishing…" text field when no URL is set
* saving a URL replaces the field with a tappable link chip that opens the listing in the browser
* `PlatformListing.listingUrl` persisted in the item's JSON listings field

### Fixes

* MarketTab: comp status chip fixed to use status_listed (filter_unlisted was removed)





















































































## 1.12.0 (2026-06-21)

### Features

### Improvements

### Fixes

* ktlint formatting fixes across source and test source files (trailing commas, multiline expressions, blank lines at class body start, parameter formatting in ItemThumb and PlatformUi components)
* ktlint formatting fixes in CameraScreen, CameraViewModel, AppModule, BillingProviderModule, LocalModelManager, Migrations, Condition, Item, DraftItemResult, and WebSearchResolver
* ktlint formatting fixes in AppDatabase, Converters, ItemDao, and ItemEntity (trailing commas, blank lines, multiline expressions)





















































































## 1.11.0 (2026-06-19)

### Features

### Improvements

* migrated to shared `gradle/libs.versions.toml` version catalog across all three apps; upgraded Compose BOM to 2024.12.01, coreKtx to 1.15.0, lifecycleRuntimeKtx to 2.8.7, and navigationCompose to 2.8.5

### Fixes





















































































## 1.10.0 (2026-06-19)

### Features

**Pro managed API** — vision, pricing, and web search route through api.twobits.app for Pro subscribers:
* vision analysis and item identification call the Worker proxy (no OpenAI key required)
* price research LLM synthesis calls the Worker proxy
* web search for market research uses managed Jina AI via `/v1/shelfsnap/search` (no Jina/Brave key required)
* AI config web search section shows a managed info card instead of key fields when Pro is active

**Pro** — standalone subscription screen:
* tier comparison: Try it / Pro / BYOK side-by-side
* plan picker: annual ($4.99/mo) or monthly ($5.99/mo)
* usage dashboard when Pro is active (vision analyses, price searches, coupon lookups, listing generations)

**Market Research** — promoted to standalone full-screen view:
* access from the Market tab in Item Detail
* all price analysis, comparable listings, and citations

**Listing Summary** — promoted to standalone full-screen view:
* access from the List tab in Item Detail
* all platform listing management in one dedicated view

### Improvements

* purchase/restore logic now runs through a shared `PurchaseDelegate` in the shared billing module, removing duplicated billing orchestration across the apps

### Fixes

* plan picker now correctly passes the selected plan (Annual / Monthly) to the purchase flow — previously always initiated a monthly purchase regardless of selection
* Market and List tabs now switch in-place within the item detail screen sharing the same view model, so unsaved edits on the Details tab are preserved and suggested prices apply to the active form
* "Manage subscription" on the active Pro card now opens the Google Play subscriptions page instead of doing nothing





















































































## 1.9.0 (2026-06-17)

### Features

**App Icon** — launcher refresh:
* updated the Android launcher icon to better reflect the app's intent

### Improvements

**Build configuration** — upgraded JVM target to 17:
* bumped JVM target and Java compatibility to 17 across the app and all shared modules to support modern Android libraries and Kotlin 2.0

**License** — dual-licensing setup:
* added standard GPLv3 license to both Scrybe and Shelf Snap apps to establish open source rights while preserving commercial/Pro distribution capability

### Fixes

* model serialization survives R8 minification — added keep rules for app and shared data models to prevent field stripping required by Gson
* `ProScreen` top bar extracted into private composable — satisfies ktlint function-body-expression rules without changing visible behaviour





















































































## 1.8.0 (2026-06-12)

### Features

### Improvements

**Dual search API keys** — store Jina AI and Brave Search keys independently:
* Settings → AI Config now shows separate Save / Clear / Test panels for Jina AI Search and Brave Search regardless of which provider is selected
* switching providers no longer wipes the previously saved key — both are retained in DataStore
* existing `search_api_key` value migrated automatically to `jina_search_api_key` on first read
* Test button now available for both providers (Brave Search included)

**Listing integration** — platform-specific text, Share Sheet, Mark Sold, and tips:
* listing text is now formatted per-platform: eBay gets an Item Specifics block with brand/model/condition/size/color and a title capped at 80 characters; Mercari is casual with price at end; Facebook Marketplace puts the price at top with no hashtags; OfferUp uses a short title with bulleted condition notes; Craigslist uses a classic classified format with email footer
* Share button added next to "Copy listing text" — opens the Android Share Sheet with listing text and up to 3 item photos; uses the system chooser so the user can send directly to the eBay/Mercari app, Messages, email, etc.
* "Mark sold" button appears on each active listing row — tapping it flips the listing status to Sold and persists the change
* collapsible "Tips ▼" row added below each platform checkbox with 3–4 platform-specific listing tips (title length limits, tone guidance, pricing strategy)

**Market research search** — targeted queries and stricter evidence filtering:
* search queries now wrap brand + model in quotes for exact-phrase matching (e.g. `"IKEA Ektorp"`)
* added platform-specific queries: `site:ebay.com/itm`, `site:ebay.com sold`, and `mercari.com sold` before the generic fallback
* tag-augmented fallback query added when the item has keyword tags
* early-stop threshold raised from 3 → 5 results so more evidence is gathered per research run
* LLM synthesis prompt now instructs the model to ignore blog posts and buying guides — only snippets with a real price and sold transaction count; confidence capped at ≤ 30 when fewer than 3 real listings are present
* Jina AI Search requests now include `X-Return-Format: text` for cleaner content extraction from listing pages

**Re-analysis** — richer descriptions and inline model picker:
* vision prompt now requests a 3–5 sentence description covering condition, features, visible defects, material, and best use — replacing the previous one-liner
* tags expanded from 3–6 to 6–10 keywords including style, material, color, use case, and condition descriptor for better search matching
* image detail level raised from "low" to "auto" so the model sees full-resolution context when re-analysing
* model picker dropdown appears above the Re-analyze button (BYOK mode) — choose any available GPT-5 family model for a single analysis without changing your default in Settings

### Fixes

* photo viewer next/previous navigation compiles correctly — missing `mutableIntStateOf` import restored
* clearing the Jina AI Search key now takes effect immediately — previously an explicit clear saved an empty string that the migration fallback treated as absent, silently restoring the legacy key
* price research LLM prompt no longer fails to compile — `$XX.XX` example string now escapes the dollar sign correctly
* model picker dropdown compiles correctly — removed invalid import of `ExposedDropdownMenu` which is a scope-only composable accessed through `ExposedDropdownMenuBox`





















































































## 1.7.0 (2026-06-11)

### Features

### Improvements

**Market research search** — platform-targeted queries for better comp evidence:
* price research now sends up to two platform-specific search queries (eBay sold listings, Mercari) before falling back to the generic query
* condition is included in the query string ("like new", "good condition", "used", "parts or repair")
* results from multiple queries are de-duplicated by URL and capped at 12
* LLM synthesis prompt now instructs the model to prefer snippets with a price and "sold", and to lower confidence to ≤ 40 when no actual marketplace listings are present in the evidence

### Fixes





















































































## 1.6.0 (2026-06-11)

### Features

### Improvements

**Jina AI Search** — key setup and validation:
* settings show step-by-step instructions for creating a free Jina API key when no key is configured
* Test button validates the key against the live Jina AI Search service immediately
* Save / Clear / Test buttons replace the single Save button in the web search section
* test result (connected or error message) shown inline below the buttons

### Fixes





















































































## 1.5.0 (2026-06-11)

### Features

**AI models** — GPT-5 and GPT-5.4 families:
* vision analysis models: GPT-5 (default), GPT-5 mini, GPT-5.4, GPT-5.4 mini
* pricing & description models: GPT-5 mini (default), GPT-5.4 nano, GPT-5.4 mini, GPT-5
* GPT-5-family requests routed through the OpenAI Responses API for vision and pricing

### Improvements

**Market research** — search status visibility:
* Market tab shows where each estimate came from: "Based on N web results via …", a search-failure notice, or AI-only
* search status persists with the item instead of resetting on app restart
* Jina AI search authenticates with an API key (free at jina.ai) — fixes silently empty results
* search provider and API key settings moved into the AI configuration screen

**What's New dialog** — structured release notes:
* update popup shows bold item titles with plain descriptions instead of raw flat bullets
* markdown code ticks and bold markers no longer leak into parsed release notes

### Fixes

* GPT-5 mini and nano price-research requests no longer sent to the Chat Completions endpoint they reject

* price research reads the Responses API message item instead of the first output entry, which is usually reasoning

* model selection rows clamp long subtitles to two lines so the cost label stays aligned

* changelog parser unit tests cover markdown backtick and bold-marker stripping

* missing FilterChip import in MarketTab restored after wildcard-import replacement





















































































## 1.4.0 (2026-06-08)

### Improvements

**Settings** — privacy policy link in About section:
* new "Privacy policy" row opens the policy page in the browser

**AI configuration** — redesigned screen with shared design components:
* credentials panel now shows Save, Clear, and Test buttons side-by-side in the BYOK key field
* masked API key subtitle displayed in monospace when a key is set
* Pro/BYOK/Local source tabs added for Vision and Pricing sections
* local vision support: import Moondream 2 (.gguf) for on-device item identification
* local LLM support: import Gemma 3 1B or 4B (.gguf) for on-device descriptions and price estimates
* cloud model lists trimmed to the 3 models in the design (GPT-4o, GPT-4o mini, GPT-4.1 mini)
* Analysis section now shows AI condition detection, Auto price estimate, and Multi-photo analysis toggles

**Market research** — live web evidence:
* updated to use OpenAI Responses API for gpt-5.4 and gpt-5.4-mini models
* DuckDuckGo Instant Answer replaced with Jina AI Search for real pricing results
* Market tab shows a banner when prices are estimated from AI training data rather than live web search
* comparable listing rows and source citations are tappable links that open the source URL in the browser

### Fixes

* CI now builds assembleRelease so R8 minification runs on every PR, catching ProGuard stripping issues before they reach the release workflow

* CI sets android/verified commit status so branch protection can block merges when the build fails

* CHANGELOG asset now generated at build time — in-app "What's New" screen always reflects the latest release notes on a fresh clone

* What's New dialog now accumulates bullets from recent versions rather than showing only the most-recent hotfix section

* HTTP 404 from OpenAI pricing service now shows "Selected model isn't available" instead of a generic unavailable message





















































































## 1.3.1 (2026-06-06)

### Improvements

* release workflow no longer fires on PR CI completions — `branches: [main]` filter added to `workflow_run` trigger so it only activates when CI runs against `main`





















































































## 1.3.0 (2026-06-06)

### Improvements

* CI no longer fires duplicate runs — `push` trigger now restricted to `main` only; feature branches trigger CI exclusively via the `pull_request` event





















































































## 1.2.0 (2026-06-05)

### Features

**Camera** — viewfinder redesign:
* close and flash controls overlaid directly on the viewfinder surface
* teal L-bracket corner guides frame the subject at each corner
* AI tip pill with contextual shooting hints
* dark bottom panel: white-ring shutter button, Analyse pill showing photo count, gallery thumbnail
* full-screen animated AnalysingView replaces the capture overlay with a 5-step progress indicator

**Settings** — AI configuration navigation card:
* prominent `primaryContainer` card at the top of the Settings screen
* links to API key, vision model selection, and Pro subscription settings
* subtitle: "Vision model · pricing · local models · API key"

**Inventory** — screen refresh:
* app name as TopAppBar title with Sort button action
* SummaryBanner between filter chips and list showing item count and total estimated value
* InventoryItemCard: category chip as title, brand/model as bodySmall, confidence badge right-aligned

### Improvements

**Item Detail** — visual polish:
* brand · model subtitle uses middle-dot separator (was space-separated)
* AI confidence badge replaced with a `primaryContainer` pill + "GPT-4o analysis" annotation

* fail release workflow before commit/tag if keystore secret is invalid — early `Validate keystore secret` step and `rebuild_for_tag` dispatch input added to Shelf Snap release workflow





















































































## 1.1.3 (2026-06-05)

### Improvements

* fail release workflow before commit/tag if keystore secret is invalid — early `Validate keystore secret` step and `rebuild_for_tag` dispatch input added to Shelf Snap release workflow





















































































## 1.1.2 (2026-06-04)

### Improvements

* add duplicate release prevention — both release workflows now use `has-new-unreleased-since-tag` to skip when all `## Unreleased` bullets are already present at the last tag





















































































## 1.1.1 (2026-06-04)

### Improvements

* align settings page visual style — wrap each settings section in a card with icon + title header, matching the Scrybe settings design pattern; spacing standardised to 14dp between sections
* consolidate CI/CD — `shelf-snap-build.yml` renamed to `shelf-snap-ci.yml`; `shelf-snap-release.yml` and `shelf-snap-tag-release.yml` merged into single `shelf-snap-release.yml` with `workflow_run` trigger; version computation upgraded to `mathieudutour/github-tag-action` matching Scrybe; signing secrets standardised to `SIGNING_*` convention





















































































## 1.1.0 (2026-06-04)

### Improvements

* align settings page visual style — wrap each settings section in a card with icon + title header, matching the Scrybe settings design pattern; spacing standardised to 14dp between sections
* consolidate CI/CD — `shelf-snap-build.yml` renamed to `shelf-snap-ci.yml`; `shelf-snap-release.yml` and `shelf-snap-tag-release.yml` merged into single `shelf-snap-release.yml` with `workflow_run` trigger; version computation upgraded to `mathieudutour/github-tag-action` matching Scrybe; signing secrets standardised to `SIGNING_*` convention





















































































## 1.0.2 (2026-06-03)

### Features

* add vision model selector for BYOK users — choose from GPT-4o, GPT-4o mini, GPT-5.4, GPT-5.4 mini, or GPT-4.1 mini for item photo analysis; selection persists across sessions; Pro users use the managed API default





















































































## 1.0.1 (2026-06-03)

### Features

* add Shelf-Snap product page to twobits GitHub Pages site — shelf-snap.html with phone mockup, "Snap. Analyze. List or donate." how-it-works steps, tabbed item detail (Details/Market/List), feature grid, cross-listing platform chips, market research price example, and Google Play store listing mockup





















































































## 1.0.0 (2026-06-02)

_Maintenance release._





















































































## 1.0.0 (2026-06-01)

### Features

* Shared `ItemThumb` puts each item's photo front-and-center with a category-specific icon fallback (clothing, appliances, games, furniture, books, electronics).
* Photo thumbnails on every inventory and donation-summary row.
* Item detail: numbered photo gallery with an Add photo slot, a color-coded condition selector, a market price-range bar with platform filter chips, and an AI listing-preview card.
* Camera: numbered photo strip, framing grid + reticle, capture flash, dynamic hint text, and a working flash toggle.
* Settings: auto-analyze-on-capture and keep-original-photos toggles, a storage breakdown, an about/version footer, and this What's new screen.
* Automated releases: merging to main auto-tags the next patch version, updates this changelog, and publishes a GitHub Release.

### Improvements

* Listed/Sold status pills now carry icons; inventory cards use a larger radius.
