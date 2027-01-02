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

**Bottom bar** — Year, Declutter, Report and Settings, like the other TwoBits apps:
* the bar shows on those four screens and hides on drop-off, receipt and other pushed screens
* Report shows the year you picked on Year, so last year's report is one tap away at tax time
* logging a drop-off stays the floating button on Year

**Look** — Given now matches the rest of the family:
* the family font, rounded corners and top bar on every screen
* rose-tinted surfaces in dark and light, as in the Given design
* settings in the family order, with the tax rules and Appearance in their own cards
* delete confirmations use the family dialog
* reading photos shows in the running-task bar at the bottom; Cancel there stops the read and its request

### Fixes

**Reading photos** — no doubled items after a stop:
* photos already read leave the list as soon as their items are saved
* so a read that's cancelled or fails part-way never adds the same items twice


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
* listings of a close variant, like another edition or size of the same product, can set what it sells for when no listing is the exact item, and the line says so
* when no listing matches, the line says why, such as a site showing a check or finding nothing
* each lookup's search words and what each site gave go in Debug info
* search results are read before a page's menus and filters, and links that share no word with the search, like ads, are skipped

### Fixes




## 0.1.0 (2027-01-01)

### Features

**AI your way** — Pro, your own key, or the phone:
* Given Pro reads donation photos and receipts for you within a monthly allowance, with no key to set up
* or your own OpenAI, Anthropic or Google key, or a free Gemma model that runs on the phone
* AI settings pick where each job runs: reading donations, reading receipts, item chat, resale checks

**Tell me more** — chat about an item, as in Shelf Snap:
* open an item and say what you know; its name, kind, condition, count and value are filled in
* every change is listed with Undo, and deleted with it

**Crop before reading** — photos wait in a row under the bag:
* tap one to crop it, or remove it
* then read them all at once

**Check sold listings** — while decluttering, check what a thing resells for against sold and for-sale listings read in the app's browser, with the listings' summary; the gift value stays on thrift prices

**Barcode scanning** — scan books, CDs, DVDs and games one after another into the current bag:
* each is looked up in MusicBrainz, Open Library or UPCitemdb
* the AI values them at thrift-store prices from their names
* if they can't be valued, they're added for you to value, and Given says why

**Declutter** — go through a closet one thing at a time:
* photograph each thing and see what it would sell for beside its gift value, both from the same read
* keep it (to Hoardr), sell it (to Shelf Snap) or give it
* undo a decision, or skip a thing to leave it out
* finish the session to put everything you're giving in a new drop-off

**Bags** — items are grouped bag by bag:
* each bag shows its count and total
* tap an item's condition to change it
* seal a bag to start the next

**Match a receipt** — scan a charity receipt:
* Given finds the drop-off it belongs to by charity and date
* or pick another drop-off

**Report with photos** — the year-end PDF now has each drop-off's receipt and every item's photo

**Settings** — Pro, AI settings, light or dark, What's New, and a debug log; a first-run tour

### Improvements

* undo in Tell me more keeps a field that was changed again since that reply, and says so

### Fixes

* a Keep, Sell or Give tapped while sold listings are checked now stays
* a listing priced in another currency is left out of a resale check instead of being counted as dollars





## 0.0.1 (2027-01-01)

### Features
**Given** — a donation tracker with a year-end report for taxes:
* log each drop-off: the charity, the date and photos of what you gave
* bag mode reads one item per photo; a shelf or bag photo can hold many
* values are thrift-store prices from your own AI key, never new prices
* worn clothing and household goods count as $0, as the IRS asks

**Year-end report** — totals per charity and date, with the IRS checks:
* Form 8283 over $500, written acknowledgment at $250, appraisal over $5,000
* flags drop-offs still missing the charity's receipt
* export as PDF or CSV to share with a tax preparer

**Receipts** — scan a charity receipt to attach it to its drop-off:
* reads the charity and date to fill in what's blank

### Improvements

### Fixes
