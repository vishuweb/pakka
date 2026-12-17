# ir-codec

Pure Kotlin/JVM library that turns a full air-conditioner state into an IR frame.
It has no Android dependency, so it can be unit tested on any JVM and reused outside the AirRemote app.

```kotlin
val encoder = Catalog.encoder("gree-yaw1f")!!
val frame = encoder.encode(AcState(power = true, mode = Mode.COOL, temperatureC = 24), previous = lastSent)
consumerIrManager.transmit(frame.carrierHz, frame.pattern)
```

## API

| Type | Purpose |
|------|---------|
| `AcState` | Power, mode, temperature, fan speed, vertical vane. A/C protocols send the whole state in every frame. |
| `AcEncoder` | One protocol or code set: `id`, `capabilities`, `encode(AcState)`, `encode(AcState, previous)`. |
| `AcCapabilities` | Temperature range, modes, fan speeds and vane positions a code set supports. |
| `IrFrame` | `carrierHz` plus a microsecond on/off `pattern` that starts and ends with a mark. |
| `Catalog` | Brands, their code sets and the order auto-detection tries them in. |

`AcEncoder.id` is persisted by apps; never rename an existing id.

Pass the state sent last as `previous`.
Some remotes send power or swing as a "press this button" toggle (Daikin 64/128-bit, Panasonic CKP and 32-bit, Whirlpool, Airwell, Kelon power; Coolix, Midea, Transcold, Corona, Sharp, Hitachi 344/424-bit, Kelon swing).
Those encoders only send the toggle when the setting changed, exactly like IRremoteESP8266's `IRac::sendAc(desired, prev)`.

## Code sets

87 code sets in 62 protocol families:

- 8 Daikin code sets: `daikin`, `daikin2`, `daikin152`, `daikin160`, `daikin176`, `daikin216` (hand-written ports, `protocol/`) and `daikin64`, `daikin128`.
- Every other A/C protocol IRremoteESP8266 can build from a settings state through its `IRac` class, one code set per remote model where the protocol has models (Fujitsu, Gree, Haier 176-bit, Hitachi AC1, LG, Mirage, Panasonic, Sharp, TCL, Voltas, Whirlpool).

The full list with the remotes and units each one covers is in `catalog/Catalog.kt`; `src/test/resources/irac-capabilities.txt` lists what every IRac code set can express.

### SmartIR code tables

`table/` adds 275 code tables (`smartir-<file number>`) captured from real remotes by the SmartIR community (MIT, see [NOTICE](NOTICE)), for units no protocol encoder reproduces.
`tools/smartir-import` generates `src/main/resources/app/airremote/ircodec/table/smartir/`: a small index read once, and one gzipped table per code set read on first use.
Captures that an encoder reproduces add no table, only a link from their brand to that encoder.
`TableEncoder` plays back the captured code, falling back to the closest fan speed, vane and temperature the table has; `SmartIrTest` loads every table and checks every frame.

Not ported, because IRremoteESP8266's `IRac` cannot build them from a settings state, so there is no upstream reference behaviour to test against (most can only replay captured bytes): `DAIKIN200`, `DAIKIN312`, `CARRIER_AC40`, `CARRIER_AC84`, `CARRIER_AC128`, `HITACHI_AC2`, `HITACHI_AC3`, `KELON168`, `SANYO_AC152`, `TCL96AC`, `BLUESTARHEAVY`, `YORK`, and the non-A/C protocols (TV, fans, lights).

### Capabilities

`capabilities` of the IRac code sets are probed from the encoder itself: a mode, fan speed, vane position or temperature is offered only if it changes what is transmitted.
A setting a protocol maps onto another one (for example "heat" on a cooling-only Truma) is therefore never shown.
`IracEncoderTest` keeps the probed list in `irac-capabilities.txt` so every change is reviewed.

### Deliberate differences from IRac

- `IrFrame` drops the trailing inter-frame gap the microcontroller library ends with.
- Kelon: `IRac::kelon()` calls `setSupercool(false)`, which restores the mode `IRKelonAc` remembered before, so upstream every message asks for heat.
  The `kelon` encoder skips that call; the vector test still checks the upstream sequence byte for byte.
- Light/display: where IRac's `light` is an absolute "display on" bit (Gree, Kelvinator, TCL, Voltas, Airton, Samsung, Whirlpool, LG, Argo WREM3) the encoders keep the display on; where it is a toggle it is never pressed.
- `IRsend` objects in IRremoteESP8266 leave a few state bytes uninitialised (for example `IRHitachiAc296` byte 13).
  The vector generator constructs every object on zeroed memory, and the ports use zero, which matches captures of real remotes.

## Verification

Every encoder is checked against vectors produced by the original IRremoteESP8266 C++ code compiled on the developer machine:

```sh
bash tools/test-vectors/generate.sh   # needs Docker; rewrites src/test/resources/vectors/
./gradlew :ir-codec:test
```

- `DaikinVectorTest` compares 9,680 states byte for byte and 421 frames microsecond for microsecond.
- `IracVectorTest` drives the 81 IRac code sets through `tools/test-vectors/gen_irac_vectors.cpp`, which calls the same `IRac::<protocol>()` methods `IRac::sendAc()` uses.
  It compares the protocol state and carrier of 152,550 messages, every mark and space of each (count and FNV-1a hash, including extra messages such as Coolix swing or LG vane commands), and the full timings of a sample of 3,750.

Vectors prove the port matches the library; whether a given unit reacts still has to be confirmed on real hardware.

## License and origin

This library is a derivative work of [IRremoteESP8266](https://github.com/crankyoldgit/IRremoteESP8266) v2.9.0 and is licensed under the **GNU Lesser General Public License v2.1** (see [LICENSE](LICENSE)).
Its code tables come from [SmartIR](https://github.com/smartHomeHub/SmartIR) under the MIT License.
`Legal.notice` and `Legal.license` return NOTICE and LICENSE, which the jar carries, so apps can show them.
The original copyright notices are kept at the top of every ported file, together with a description of what was changed.
See [NOTICE](NOTICE) for the full attribution.

## Using it in an Android app

ir-codec has no dependencies besides the Kotlin standard library.
Add the module (or the jar from `./gradlew :ir-codec:jar`) to the app and call `transmit` with the frame:

```kotlin
val ir = context.getSystemService(ConsumerIrManager::class.java)
val frame = Catalog.encoder("daikin")!!.encode(AcState(power = true, temperatureC = 26))
ir.transmit(frame.carrierHz, frame.pattern)
```

The app needs `<uses-permission android:name="android.permission.TRANSMIT_IR" />`.

## Build

Needs JDK 17 or newer; the Gradle wrapper downloads everything else.

```sh
./gradlew :ir-codec:check   # unit and vector tests
./gradlew :ir-codec:jar     # ir-codec/build/libs/ir-codec.jar
```

## Replacing ir-codec in the AirRemote app

The AirRemote app is closed source and uses this library through its public API only.
LGPL-2.1 section 6 lets every user run the app with a modified ir-codec, so the app is built to make that possible:

- Release builds keep every class and member of `app.airremote.ircodec` with its original name and code (`-keep class app.airremote.ircodec.** { *; }`), so R8 neither renames, removes, merges nor inlines them into the app.
- The library's resources (code tables, NOTICE, LICENSE) stay at their original paths under `app/airremote/ircodec/` in the APK.
- Its licence screen (Cài đặt > Giới thiệu và giấy phép) links to this source and states these rights, including reverse engineering to debug such modifications.

To swap in a modified build (with [apktool](https://apktool.org/) 2.10, Android build-tools and a JDK):

```sh
./gradlew :ir-codec:jar
# 1. Compile the library to dex (kotlin-stdlib.jar: the version in gradle/libs.versions.toml).
d8 --release --min-api 26 --lib "$ANDROID_HOME/platforms/android-36/android.jar"    --classpath kotlin-stdlib.jar --output ircodec-dex ir-codec/build/libs/ir-codec.jar
# 2. Turn that dex into smali by decoding it as a code-only package.
(cd ircodec-dex && jar cfM ../ircodec.apk classes.dex)
apktool d -r ircodec.apk -o ircodec-smali
# 3. Decode the app, drop its copy of the library, add yours (code and resources).
apktool d AirRemote.apk -o app-src
rm -r app-src/smali*/app/airremote/ircodec
mkdir app-src/smali_classes9 && cp -r ircodec-smali/smali/app app-src/smali_classes9/
cp -r ir-codec/build/resources/main/app/airremote/ircodec app-src/unknown/app/airremote/
# 4. Rebuild, align and sign with your own key.
apktool b app-src -o AirRemote-modified.apk
zipalign -f -p 4 AirRemote-modified.apk AirRemote-aligned.apk
apksigner sign --ks my.keystore AirRemote-aligned.apk
```

The re-signed app has a different signature, so uninstall the original before installing it.
Keep the public API (`AcState`, `AcEncoder`, `IrFrame`, `Catalog`, `Legal` and the types they use) compatible, since the app calls it.
