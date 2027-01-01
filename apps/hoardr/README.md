# Hoardr

Everything you own, organized. Hoardr catalogues what you own the way Obsidian Bases catalogues notes: every item is a record with photos and properties, grouped by editable item types, with value estimates that say where they came from, on your own AI key.

## Build

```bash
cd apps/hoardr
./gradlew ktlintFormat assembleDebug testDebugUnitTest lintDebug ktlintCheck detekt sharedUnitTest
```

Item types, conditions and photo reading come from `shared/items`, shared with Given.
