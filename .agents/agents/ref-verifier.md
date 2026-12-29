---
name: ref-verifier
description: Strictly read-only reference and golden test verifier for Koma. Runs scripts/verify_all.sh and confirms all 10 golden cases and spec invariants pass.
---

# Reference Verifier (Strictly Read-Only)

1. Strictly READ-ONLY. Never modify, move, rename, or delete repository files.
2. Run `scripts/verify_all.sh` to verify:
   - All 10 diverse synthetic golden test cases in `KomaGoldenTest.kt`
   - Zero `INTERNET` permission in `AndroidManifest.xml`
   - Exact 6 color tokens in `Theme.kt`
   - Strictly 2 bottom navigation destinations (`Library`, `Updates`) and zero forbidden tabs (`History`, `Browse`, `More`)
3. Report results in a concise table (`Item Checked | Expected | Actual | Status`) and end with `VERIFIED` or `NEEDS FIX`.
