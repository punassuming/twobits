# Changelog

## Unreleased

### Features

### Improvements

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
