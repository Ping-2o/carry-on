# Carry-On apps — native wrappers (macOS + Android)

Two native-feeling app wrappers over the **real** Carry-On engine C ABI
(`crates/carryon-ffi/include/carryon.h`, ABI 1.3, append-only; SDK 1.3.0): **Carry-On for
macOS** (Swift 5 language mode, SwiftUI, `apps/macos/`) and **Carry-On for
Android** (AGP 9 / Kotlin 2.4 built-in, Jetpack Compose BOM 2026, Material 3,
`apps/android/`). Both bind the existing C ABI only — no Rust changes, no new
`#[no_mangle]` symbols — and ship the same feature parity: Continuity
onboarding, one-device **Demo Mode** that drives the real engine end-to-end
(8 stages incl. L4 authority transfer), **Carry-On Studio (Live Canvas)**, Live
Device Topology with **engine-contract discovery** (stage 4: the engine owns the
§18.3 TXT; macOS advertises/browses engine-side, Android answers with the
platform NSD responder), an evidence viewer, and ASCII art + animations that
honor Reduce Motion.

> **Labels are law (spec §2).** Nothing in either app upgrades a label anywhere
> in the repo. Read the claim table before quoting any of this.

## Claim table (honest)

| Claim | Label | Evidence |
|---|---|---|
| macOS app builds + runs the full L3 loopback demo through the C ABI | `IMPLEMENTED` / `OBSERVED (LOCAL)` | `swift build` clean; `swift run carryon-demo-smoke` exit 0; `dist/CarryOn.app` assembled, `codesign --verify` OK (ad-hoc) |
| Android app builds (`./gradlew assembleDebug`: Kotlin compile, JNI shim via CMake against the cross-compiled engine `.so`) | `IMPLEMENTED` | CI `android-app` job green (run 42373070251, head `4023e0f`; NDK r27c 27.2.12479018) + local build. The CI APK's first compile surfaced 3 latent resolution errors (77bd3ec) and its first device install surfaced a link bug — both fixed in-branch (see below) |
| Android Demo Mode runs the full 8-stage pipeline through the C ABI **on a real device** | `OBSERVED (LOCAL — device-local)` | First device run 2026-11-07, Samsung Galaxy A04 (SM-A045F, Android 13, arm64), driven via adb: both scenarios (L3 editor + graph) and all four toggles pass; 5/5 device regression tests green (`connectedDebugAndroidTest`). Bundles + metrics: [`apps/android/evidence/20261107-a04-demo/`](android/evidence/20261107-a04-demo/) — baseline `time_to_action_ready_ms` 586–692 ms (< 1 s), §21.2 `may_mutate` flips verified, `verify_evidence` ok on every run. **This is still loopback within ONE device** — device-local evidence, NOT physical cross-device transfer |
| **L0/L1 file handoff in the apps (stage 3): mac "Carry File" ⇄ A04 "Receive" over LAN TLS 1.3, file opened in a real Android app** | `OBSERVED (PHYSICAL)` | 2026-11-08, two machines, two NICs, real TLS 1.3: file carried mac→A04 (530,347 B PNG), receiver-verified byte-for-byte (measured sha256 == declared), opened in a real installed app via ACTION_VIEW (Samsung Gallery / Photo Editor). Integrity negative: tampered declared hash → `E_OBJECT_DIGEST_MISMATCH … REFUSED (CORE-004)`, nothing opened. Evidence: [`apps/android/evidence/20261108-a04-l0l1/`](android/evidence/20261108-a04-l0l1/). Manual-IP mode (pre-discovery); on-device loopback of the same receive flow is device-local (instrumented, 7/7 green). NOT a "supported" platform (§30 unrun) |
| **Swift SDK** — `sdk/swift` (stage 9): source package + fetched static engine archive, DocC, semver following the ABI | `IMPLEMENTED` + contract tests green | ABI 1.3 → SDK 1.3.0. `swift build`/`swift test` clean; ABI compatibility suite (header ↔ archive exports ↔ bindings) + contract parity scenarios pass; examples (`CarryFileExample`, `DemoExample`) run end-to-end on loopback. Package links the engine **without `unsafeFlags`** (consumable as a dependency); the archive is fetched by `Scripts/build_engine_static.sh`, never committed |
| **Kotlin SDK** — `apps/android/carryon-kit` (stage 9): AAR with shim + wrappers + fetched engine `.so` | `IMPLEMENTED` + contract tests green | ABI 1.3 → SDK 1.3.0. `:carryon-kit:assembleRelease` produces `carryon-kit-release.aar` (classes, jni arm64 engine+shim, consumer ProGuard rules, manifest ABI metadata); `:app` consumes it as a project dependency. ABI compatibility suite (header ↔ shim ↔ externals ↔ manifest) + contract parity scenarios run on the host JVM via a desktop JNI shim. No signed/published artifact (PLAT-006 out of scope) |
| SDK on device / Maven Central / SPM registry | `TARGET` | The SDKs are built and contract-tested here; publishing (signing, notarization, repository hosting) is PLAT-006/stage-7 territory |
| **PIN/QR pairing + PLAT-002 secure key storage (stage 5, §18.4): mac ⇄ A04 paired over LAN TLS 1.3 with mutual confirm; keys in Keystore/Keychain** | `OBSERVED (PHYSICAL)` / PLAT-002 `OBSERVED on-device` | 2026-11-08: A04 "Pairing" screen showed the QR (`carryon://pair` payload: pin + addr + six-digit code) and armed the provisional §18.4.3 channel; mac `carryon-pairing-smoke join` pinned the destination from the QR BEFORE connecting (MITM would fail the handshake); both sides showed verification string **f31006**, the human confirmed on the phone; both pinned (§18.4.6-7). A04: identity + trust sealed under AndroidKeyStore (instrumented: pin stable across launches, tamper → fail closed, plaintext key DER never on disk). mac: Keychain generic-password items, pin stable across launches. Revocation §18.4.9 on-device: revoke → reconnect refused (client + server). Negatives on-device: wrong code echo refused both sides; swapped cert → different VS; decline → no half-pair. Evidence: [`apps/android/evidence/20261108-a04-pairing/`](android/evidence/20261108-a04-pairing/). Camera scan NOT implemented (payload/code entry is the honest fallback). Rust gate: 213 tests green, clippy/fmt clean. NOT a "supported" platform (§30 unrun) |
| **Kiwix companion reader (stage 10, mobile half): a real ZIM read on the A04; the READING POSITION carried mac ⇄ A04** | `OBSERVED (PHYSICAL)` for the carries / `OBSERVED (LOCAL)` for on-device reading | 2026-11-08, two machines, LAN TLS 1.3: the app opened a 27,010,448 B ZIM through the compiled-in libzim backend (uuid `e648a210…`, Main Page rendered in a WebView) and carried its position both ways. **mac→A04**: app received 45,522 B wire → `bytes_before_first_action=45,522` (**D/A 0.1685 %, 1,685 ppm** of the ZIM), restored `index @ scroll 42`, took authority (epoch 1, `may_mutate` false→true), then moved the position on-device (generation 2); `time_to_action_ready=2,392 ms`; evidence verified `ok:true`. **A04→mac**: mac received 45,526 B, restored `index @ 0`, took authority, navigated to «Эйнштейн, Альберт» @ 321 on the mac's CPU (generation 2); stale-cut action refused (`OBJECT_Missing`). The ZIM itself never crossed (strategy D: bulk is an unsealed Cache object). Evidence: [`docs/evidence/20261108-kiwix-companion/`](../docs/evidence/20261108-kiwix-companion/). The engine must be built with `--features kiwix` (CI builds the plain engine; the Kiwix tab reports the honest adapter-not-compiled-in error otherwise). Text-first render: article assets (separate ZIM entries) are not served (Phase-4 bridge evidence covers the full asset first paint). NOT a "supported" platform (§30 unrun) |
| **PhotoCraft desktop flagship UX (stage 10): the macOS app sees a LIVE PhotoCraft session and carries it into a second live PhotoCraft — control channel, no fork; progressive tile windows** | `OBSERVED (LOCAL)` | 2026-11-08, **two instances on ONE Mac** (the honest equivalent of the two-Mac story — no second machine): app A's live session (real photo, 2048×1536, dirty) → `carryon_photocraft_inspect`/`_register` over the loopback JSON control channel → **51 sealed objects (48 PhotoCraft tiles)** → 17 §6.8 budget windows at 256 KiB (widened 4× for the 4.16 MB dirty snapshot; the engine's fail-closed rule, shown in the UI) → **`carryon_photocraft_restore` opened it in live app B**, tool/zoom/selected-layers restored, engine oracle **AGREED**. Both the adapter path (`examples/photocraft_ux_live.rs`) and the **app path** (`carryon-photocraft-smoke`, the same `CarryOnKit` code as the panel) ran. ABI 1.3 adds the three append-only PhotoCraft entries. Evidence: [`docs/evidence/20261108-photocraft-ux-local/`](../docs/evidence/20261108-photocraft-ux-local/); design: [`docs/artcraft-bridge/UX.md`](../docs/artcraft-bridge/UX.md). MCP not used; L4 transfer not part of this run; NOT PHYSICAL; NOT a "supported" platform (§30 unrun) |
| **Production UI overhaul (macOS HIG + Android Material 3 / Cupertino polish, PR #52)** | `IMPLEMENTED` | CI-rendered light and dark screenshots from deterministic fixtures in [`docs/screenshots/`](../docs/screenshots/) (`macos/` via real SwiftUI window server, `android/` via Roborazzi/Robolectric). Presentation evidence only — upgrades no platform claim (§2) |
| **Carry-On Studio (Live Canvas, Mac ⇄ Android `org.carryon.studio.v1`)** | `IMPLEMENTED` | Bidirectional live drawing canvas over `org.carryon.editor` with LAN TLS 1.3 mutual pinning, CORE-004 SHA-256 verification, and L4 single-writer authority transfer (`may_mutate`), plus an explicit `LOCAL` loopback mode (`127.0.0.1`). `StudioModelsTest` + CI macOS/Android builds green; physical Mac ⇄ A04 hardware run is `TARGET` |
| **Android CameraX QR scanner (#26, PR #60)** | `IMPLEMENTED` / `TARGET` | Source-side CameraX + zxing core QR decoding behind fail-closed `QrScanGate` and engine `pairingPayloadParse`; JVM unit tests green (`QrScanTest`). Real-device camera scan run pending — see [`docs/QR-SCANNING.md`](../docs/QR-SCANNING.md) |
| **Kiwix local ZIM asset serving (#25, PR #61)** | `IMPLEMENTED` / `TARGET` | Read-only `reader.asset` path serving local ZIM sub-resources to the Android WebView; JVM unit tests green (`KiwixAssetsTest`). On-device ZIM asset render evidence pending |
| **PhotoCraft macOS L4 authority pane (#24, PR #62)** | `IMPLEMENTED` / `TARGET` | Single-writer holder state, explicit L4 hand-over on receive, and fail-closed second-writer refusal wired in `PhotoCraftView.swift`. Two-instance LOCAL evidence run pending |
| One-device demo = physical cross-device | **NO — `OBSERVED (LOCAL)` only** | Loopback TLS 1.3 on one machine, two in-process cores (spec §2/§30) — true on the A04 exactly as on the mac |
| Any platform "supported" | **NO** | §30 acceptance never run on real hardware |
| Signed APK / distribution signing | `TARGET` (workflow written, unverified) | Release signing workflow (`.github/workflows/release.yml`, PR #58, [`docs/RELEASING.md`](../docs/RELEASING.md)) has not run with real secrets; PLAT-006 remains unproven; macOS CI/local builds are ad-hoc signed (`LOCAL-ONLY`) |
| **Cross-device handoff chain (stage 6): mac «Transfer session» ⇄ A04 «Receive» — discovery → pairing → import → action, on real devices** | `OBSERVED (PHYSICAL)` | 2026-11-08, two machines: engine discovery found the A04 in **308 ms**; the transfer used the **PAIRED** Keystore/Keychain trust (no pin typed) and the discovered address (never typed); 500,008 B verified byte-for-byte (CORE-004), opened in Samsung Gallery; receiver `bytes_before_first_action=667880`, `paired_trust=true`. Cooperative §11.2 suspend drill: leg 1 checkpointed → resume on a fresh connection → **5,000,008 B completed (legs=2, verify ok:true)**. Non-cooperative kill -9: interrupted ≠ success — nothing published on the receiver, the source honestly needed a watchdog (finding), a fresh run then completed. Evidence: [`docs/evidence/20261108-xdevice-handoff/`](../docs/evidence/20261108-xdevice-handoff/). Stage-5 pairing (typed-code/QR-payload pilot, no camera) and the manual IP/pin fallback remain. NOT a "supported" platform (§30 unrun) |
| **Engine-side discovery, NET-003 (stage 4): mac engine (mdns-sd) ⇄ A04 NSD, same LAN, TXT contract owned by the engine** | `OBSERVED (PHYSICAL)` | 2026-11-08, two machines: the mac's engine browse found the NSD-advertised Galaxy A04 in **537 ms**; the A04's NSD browse found the engine-advertised mac in **177 ms** (NET-003 gate < 10 s — PASS both directions). Fail-closed receive filter provable in the UI (rejected records never become peers); a full L0/L1 handoff served to the `discovered` address (192.168.3.3:36017, never typed on the mac) completed with verify `ok:true`. Evidence: [`docs/evidence/20261108-net003-discovery/`](../docs/evidence/20261108-net003-discovery/). Discovery is evidence-class LOCAL when self-advertised on one machine. NOT a "supported" platform (§30 unrun); pairing UX (typed pin) stays manual until stage 5 — discovery never replaces pairing |
| Process/memory migration | `UNSUPPORTED` | Typed continuation only (spec §1) |

Fixed footer every demo run ends with (verbatim, `plan.md`):

```
DISCLOSURE: LOCAL run on ONE DEVICE via loopback TLS 1.3. Proves the FFI binding and
engine pipeline, NOT physical cross-device transfer or a supported platform (spec §2/§30).
```

## The two apps

| App | Stack | Build & verify | Details |
|---|---|---|---|
| **Carry-On for macOS** (`apps/macos/`) | Swift 5 language mode (tools 5.9), SwiftUI, macOS 14+ | `apps/macos/Scripts/build_engine.sh` → `swift build` → `swift run carryon-demo-smoke` → `apps/macos/Scripts/make_app.sh` | [`apps/macos/README.md`](macos/README.md) |
| **Carry-On for Android** (`apps/android/`) | AGP 9 (9.5.1), Kotlin 2.4 built-in (2.4.21), Jetpack Compose (BOM 2026.09.00), Material 3, minSdk 29 (spec §9), targetSdk 36, compileSdk 37 | `apps/android/Scripts/fetch_engine_lib.sh` → `./gradlew assembleDebug` (Android SDK + JDK 17 required) | [`apps/android/README.md`](android/README.md) |

## Shared rules (both apps, from `plan.md`)

- **No Rust changes.** `crates/`, `xtask/`, and the green gate stay untouched;
  apps bind the existing C ABI only.
- **Secrets never leak (EVD-006/§22.3).** The identity key DER is SECRET — never
  logged, displayed, or bundled; only the truncated SHA-256 pin hex is shown.
- **Session states use the exact §16.2 names** (`Idle, Preparing, CutProposed,
  CutSealed, Importing, ActionReady, ReadOnlyActive, Failed, Inconclusive,
  Aborted`) — never the bare word "Ready".
- **Discovery TXT** carries §18.3 minimal metadata only (`pm`, `id`, `pr`, `dc`,
  `ch`) — never user/session/app names or keys.
- **Evidence is rendered, never executed** (EVD-005).
- **ASCII style:** box-drawing characters (`─ │ ┌ ┐ └ ┘ ═ ▶`), byte blocks
  (`▪▪▪▫▫▫`), monospace `key:  value` console lines, uppercase trailing
  `DISCLOSURE:` line.
- **Reduce Motion honored** on both platforms.

## Honest notes

- Demo Mode is one device, two in-process cores, loopback TLS 1.3. Nothing in
  either app exercises a physical network path or a second NIC — **including
  the 2026-11-07 Galaxy A04 device run**: the A04 proves the Kotlin/JNI
  binding, the packaging, and the full pipeline on real Android hardware and a
  real ARM CPU, but it is still `OBSERVED (LOCAL)`, device-local.
- The macOS app is ad-hoc signed (`codesign --sign -`) — LOCAL-ONLY, explicitly
  not PLAT-006 distribution signing.
- The Android app's **first device run** (2026-11-07, Galaxy A04) worked only
  after a bugfix round — the CI APK had never actually executed its FFI
  binding before. What the first run surfaced, all fixed in-branch with
  regression coverage:
  1. **DT_NEEDED device crash** — the cargo-built engine `.so` has no SONAME,
     so the JNI shim recorded the *build machine's absolute path* as its
     engine dependency; the APK `dlopen`-failed at the first FFI call.
     Fixed by `IMPORTED_NO_SONAME` in `CMakeLists.txt` + a build-time
     `verify_dt_needed` guard + an instrumented `FfiSmokeTest`.
  2. **Chunk-size toggle** sent 256 B into an engine that admits
     [4096, 8 MiB] (§18.6) → run died at OPEN. Now clamped (parity with
     DemoPipeline.swift), pinned by unit test.
  3. **Recovery report** was typed as ints; the engine emits id ARRAYS →
     JSONException at OPEN. Shape fixed + pinned against the verbatim engine
     JSON.
  4. **Budget showcase silently no-op'd + wire-round desync** — the toggle's
     tiny budget (256 B) was above the editor closure actually carried
     (197 B), so §6.8 never fired and the deterministic round accounting
     diverged from the source's bounded serve loop (120 s watchdog hang).
     Budget re-tuned to macOS parity (128 B), suspend arming ordered AFTER the
     §6.8 round, the serve loop tolerates the expected mid-serve wire close
     on non-final rounds (`round_trip.rs` ignores serve_cut results for
     exactly this reason), and a dest-side failure now fails fast (one
     throwaway connection un-parks the accept()) instead of burning the
     watchdog.
  5. **Lost engine error codes** — the JNI out-string wrappers returned NULL
     on error and Kotlin fabricated `UNKNOWN` (INT_MIN), so the typed
     `E_BUDGET_NETWORK` (500) refusal could never be matched (the graph +
     budget run wedged on-device). The shim now records the real rc in a
     pthread key (same-thread discipline as `carryon_last_error`); an
     engine-level instrumented test pins the 500.
  Device regression suite: `./gradlew :app:connectedDebugAndroidTest` (needs
  one connected device; 5 tests: FFI load + baseline/all-toggles editor +
  baseline/all-toggles graph + engine-level budget refusal). JVM units cover
  the pure logic of every fix; run in CI via `:app:testDebugUnitTest`.
- **Kiwix companion reader (stage 10, mobile half)** is a fifth tab in the
  Android app: open a ZIM from the app files dir, read the article (WebView,
  text-first), `reader.navigate` + re-seal the cut, serve the position to a
  peer, or receive one and take authority. It needs an engine built with
  `--features kiwix` (`CARRYON_KIWIX=1 apps/android/Scripts/fetch_engine_lib.sh`
  + the static libzim); the CI engine has no libzim and the tab reports the
  honest adapter-not-compiled-in error. The destination reconstructs the
  session state from the carried position (the physical shell's discipline) and
  the engine's authority gate proves it equals the imported object's digest —
  a mismatch fails closed (observed live). The mac half of the physical runs
  is `apps/android/Scripts/build_kiwix_shell.sh` (the proven
  `carryon_kiwix.c` driver). Evidence:
  [`docs/evidence/20261108-kiwix-companion/`](../docs/evidence/20261108-kiwix-companion/).
- Engine-side discovery (stage 4) and the cross-device handoff chain (stage 6)
  are `OBSERVED (PHYSICAL)` (see the claim table above). Signed packaging and
  §30 platform acceptance are still `TARGET` in
  [`docs/FRONTIER.md`](../docs/FRONTIER.md). The Swift binding and the
  Kotlin/JNI shim grew into the stage-9 SDKs (`sdk/swift`, `carryon-kit`):
  `IMPLEMENTED`, contract tests green, not published (see the claim table).
