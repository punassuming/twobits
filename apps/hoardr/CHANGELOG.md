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

**Bottom bar** — Collection, Boxes, Types and Settings, like the other TwoBits apps:
* the bar shows on those four screens and hides on item, camera and other pushed screens
* snapping new items stays the floating button on Collection

**Look** — Hoardr now matches the rest of the family:
* the family font, rounded corners and top bar on every screen
* violet-tinted surfaces in dark and light, as in the Hoardr design
* settings in the family order, with Appearance in its own card
* reading photos shows in the running-task bar at the bottom; Cancel there stops the read and its request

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
* the APK is now built for phones with 64-bit Arm chips, which is nearly every phone in use, instead of one file that carried the AI engines for four chip types
* older 32-bit phones, Chromebooks and emulators have their own APK beside it on the release page

**Value lookups** — clearer about what they found:
* listings of a close variant, like another edition or size of the same product, can set the value when no listing is the exact item, and the value says so
* when no listing matches, the value line says why, such as a site showing a check or finding nothing
* each lookup's search words and what each site gave go in Debug info
* search results are read before a page's menus and filters, and links that share no word with the search, like ads, are skipped

**Reading photos** — Unsorted items say what they are:
* an item that fits none of your types keeps what the AI saw it as in Looks like, such as "portable speaker", rather than the word "unsorted"
* a new Electronics type, with brand, model, serial number and barcode; its brand and model make the value search

### Fixes




## 0.1.0 (2027-01-01)

### Features

**AI your way** — Pro, your own key, or the phone:
* Hoardr Pro runs the AI for you within a monthly allowance, with no key to set up
* or your own OpenAI, Anthropic or Google key, or a free Gemma model that runs on the phone
* AI settings pick where each job runs: reading photos, looking up values, drafting types, item chat
* the phone's model sees every photo of an item as one grid, not only the first

**Values from listings** — with the listings shown:
* the app's browser reads sold and for-sale listings on eBay and Mercari
* a research agent, as in Shelf Snap, judges which listings are the same item and can search again with other words, like the model number
* the value is worked out from the picked listings' prices; the AI never gives the number
* it runs on Pro, your own key with any of the three, or the phone
* each value shows its range, its listings, and how it changed since the first check
* alert me when a listing-based value passes an amount, checked about weekly while the app is open; tap the alert to open the item

**Tell me more** — chat about an item, as in Shelf Snap:
* say what you know, like the year, the pressing or a chip on the lid, and it goes into the right fields
* ask a question and nothing changes
* every change is listed with Undo, and the chat is kept with the item until the item is deleted

**Crop before reading** — tap a photo on the snap screen or an item to crop it, so a label or a model number is framed before the AI reads it

**Barcode scanning** — hold up case after case:
* music, books and other barcodes looked up in MusicBrainz, Open Library and UPCitemdb
* items you already have are flagged as a second copy; after adding, you choose whether to look up their values, ten at a time

**Moving boxes** — know what's in every box:
* number each box and say which room it goes to; print labels with a barcode as a PDF
* scan a label to open its box, or ask "which box has the kettle?"
* add a photo of what's going in, put an item in a box, and mark a box unpacked

**Rooms** — furniture by room, with what it would cost to replace new beside its used value, and a PDF inventory to share

**Unsorted** — photos that fit none of your types wait in Unsorted, and a new type offers to take the ones that match

**Share photos to Hoardr** — from Given's Keep, the gallery or any app:
* they open ready to read as new items
* only photos from other apps are taken, up to 12 at a time

**Sell with Shelf Snap** — hand an item's photos and name to Shelf Snap to list it

**Settings** — Pro, AI settings, light or dark, What's New, and a debug log; a first-run tour

### Improvements

* undo in Tell me more keeps a field that was changed again since that reply, and says so
* Under the hood: the shared item reader can also value things known only by name, for barcode scans; nothing changes here

### Fixes

* a value lookup no longer undoes an edit, crop or chat change made while it was running
* a listing priced in another currency is left out of a value instead of being counted as dollars





## 0.0.1 (2027-01-01)

### Features

**Hoardr** — everything you own, organized:
* snap one item from several sides, or a shelf of many by their spines
* each item gets a type, its fields, a condition and a value estimate
* values come from sold prices via your own AI key, with where they came from

**Collection** — one search and one total across every type:
* table, cards, or groups by location
* each type groups and sorts its own way, with a total per group

**Item types** — editable definitions, not fixed categories:
* Music, Movies, Collectibles, Furniture and household and Boxes built in
* describe what you collect and the AI drafts a type; it's saved only when you tap Create
* build or edit a type by hand

**Export** — CSV, or an Obsidian vault with a note per item and a .base table per type

### Improvements

### Fixes
