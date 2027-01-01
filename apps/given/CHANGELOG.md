# Changelog

## Unreleased

### Features

### Improvements

* Under the hood: the AI, Pro and on-device model code is now shared with Hoardr, Given and Ruled; nothing changes here

### Fixes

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
