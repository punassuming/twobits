# Given

Every donation, counted. Given photographs each donation, itemizes and values it at thrift-store prices with your own AI key, and builds a year-end report you or your tax preparer can use, with the IRS checks for each level (Form 8283, written acknowledgments, appraisals).

Given supports your own filing; it files nothing, gives no tax advice, and every value is an estimate you confirm.

## Build

```bash
cd apps/given
./gradlew ktlintFormat assembleDebug testDebugUnitTest lintDebug ktlintCheck detekt sharedUnitTest
```

Shared code comes from `shared/` (items, network, design, secure-store, common). The item core (`shared/items`) is also what Hoardr builds on.
