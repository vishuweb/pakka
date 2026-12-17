# Vendored IR codec

Source: https://github.com/jscaothe/airremote-ir-codec, directory `ir-codec/`, commit `94b7f6424b309fb7656269d2ec5f38cae0e3a879` (30 Nov 2026).
Licence: LGPL-2.1 (see `LICENSE`, `NOTICE`). A derivative work of IRremoteESP8266 v2.9.0.

Changes made when vendoring:
- `build.gradle.kts` rewritten to use this build's plugin and JUnit versions (no version catalog, no formatter plugin).
- `LICENSE` copied from the repository root.
- Added `src/test/kotlin/app/airremote/ircodec/pakka/GoldenTimingsTest.kt` and `src/test/resources/golden/`: our check of the codec against the upstream library's own `outputStr()` test strings.

No other file is edited. To update, replace the directory from a newer pinned commit and re-run `:ir-codec:check`.
