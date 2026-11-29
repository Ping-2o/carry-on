# Frontier system (ecosystem) — roadmap & progress

Living document. The **frontier target** is a continuity ecosystem: the Carry-On
engine + zero-config discovery + signed apps + an open SDK + flagship application
integrations. **Owner decision 2026-10-29: the scope is TWO platforms — macOS and
Android.** iOS is dropped from scope ("Android↔Mac and back is enough"); it may
return later, and the dropped iOS work is inventoried in the branches, but no iOS
claim exists anywhere.

Claim labels are law (spec §2, [`CROSS-PLATFORM-ENGINE-SPEC.md`](../CROSS-PLATFORM-ENGINE-SPEC.md)): everything on this page is
**TARGET** unless a status row cites evidence. No platform is "supported" until §30
passes on real hardware; loopback evidence is LOCAL, not physical. When a phase
completes, its rows move to `docs/TARGETS.md` with real evidence — not before.

## 1. Foundation (already real — evidence-backed)

| Milestone | Label | Evidence |
|---|---|---|
| Typed continuation engine, L0–L4, two-phase publish, crash recovery | PROVED (invariants) / IMPLEMENTED | `crates/carryon-core`; green gate (`cargo test --workspace --features carryon-ffi/test-panic`, clippy `-D warnings`, fmt) |
| L4 single-writer authority transfer + split-brain recovery, physical | OBSERVED (physical) | `xdev_handoff.sh`, `unsaved_continue.sh` (mac→Galaxy A04, `kill -9` source) |
| Real external-app continuation (L0 launcher) | OBSERVED (physical) | `appcont_handoff.sh` (file carried, opened in Samsung Gallery) |
| L3 structured session continuation | OBSERVED (physical) | `l3_handoff.sh` (document + unsaved + cursor/selection/viewport/tab + meta) |
| Machine-checked authority protocol | MODEL-level (not implementation proof) | `prototype/authority-model`: Kani 11/11 loop-free harnesses (exhaustive), stateright exhaustive interleavings (§19.3.6 crash windows, loss, duplication, §21.3 flagged recovery) — commit `e8f47af` |
| Statistical preparation-strategy benchmarks | OBSERVED | `xtask bench` (mac 88×30 loopback; Galaxy A04 14×8 on-device), `bench_xdev.sh` (real cross-device campaign) |
| Endpoint-Hamming dilation theorem + application benchmark | PROVED (paper) | `main.tex` — arXiv-ready: PET/FEC related work, terminology map, acknowledgments, Kani/stateright section (paper kept outside the repo by design) |
| Block-sum checkpoint index in the engine (stage 11) | IMPLEMENTED (research feature) + OBSERVED (LOCAL measurement) | `crates/carryon-core/src/checkpoint.rs`, opt-in `blocksum-checkpoint` feature — `carryon-ffi` (and both apps) never enable it. `xtask bench-blocksum` over the **real** 60-tile PhotoCraft pyramid (10×6 grid, 5,914,711 tile bytes): q=4, bound q+1=**5**, measured single-update max **5** (attained), min 1, mean **3.466**, every checkpoint view equal to the independent reference. **Update-cost, not delivery** — no transfer path consumes the index. Evidence: [`docs/evidence/20261108-blocksum-checkpoint/`](../docs/evidence/20261108-blocksum-checkpoint/) |

## 2. Frontier phases

### Phase 1 — iOS bring-up · **DROPPED by owner (2026-10-29)**

~~iOS bring-up~~ — out of scope by owner decision. The transport-role analysis
stays relevant if iOS ever returns; the artcraft engine and libzim already
cross-compile for aarch64-apple-ios (compile-level only, OBSERVED labels dropped
with the scope).

### Phase 2 — Real discovery + pairing · `OBSERVED` (2026-11-08, stages 4–6)

- [x] **Engine-side mDNS advertise/browse on macOS** — `mdns-sd` in `carryon-net`
      behind the C ABI (TXT contract owned + fail-closed-filtered by the engine);
      Local Network permission keys already in the bundle Info.plist.
      OBSERVED (PHYSICAL): the mac's engine browse found the NSD-advertised
      Galaxy A04 in **537 ms** (NET-003 gate < 10 s).
- [x] **NSD discovery on Android** — the platform NSD responder registers/browses
      in the app layer, but the §18.3 TXT is built by the engine
      (`carryon_discovery_txt_encode`) and every received record validated by it
      (`carryon_discovery_txt_validate`, fail closed; foreign keys ignored).
      OBSERVED (PHYSICAL): the A04's NSD browse found the engine-advertised mac in
      **177 ms**. Evidence: `docs/evidence/20261108-net003-discovery/`.
- [x] **PIN/QR pairing (stage 5)** — QR payload (text paste; no camera scanner in
      the pilot) or the six-digit code; provisional channel; mutual verification
      string; Keystore/Keychain-sealed identities + trust (PLAT-002).
      OBSERVED (PHYSICAL): fresh pair mac⇄A04, verification string matched on
      both screens. Evidence: `apps/android/evidence/20261108-a04-pairing/`.
- [x] **Cross-device handoff in the UI (stage 6)** — mac «Transfer session»
      (prepare a CutSealed session → discovery → paired trust → serve) ⇄ A04
      «Receive» (durable identity → NSD advertise → paired accept → import →
      CORE-004 → ACTION_VIEW), §16.2 states, bytes_before_first_action,
      cooperative suspend/resume (§11.2) with source resume legs.
      OBSERVED (PHYSICAL): discovery 308 ms, paired transfer 989 ms (500 KB),
      suspend drill legs=2 (5 MB), kill -9 = interrupted ≠ success; evidence
      `docs/evidence/20261108-xdevice-handoff/`. Zero-config timing: NET-003
      **PASS** both directions (177 ms / 537 ms — stage-4 bundle).

### Phase 3 — Packaging + §30 × 2 platforms (macOS, Android) · partially `OBSERVED`

- [x] PLAT-002 secure storage: Android Keystore + macOS Keychain for device
      credentials and the trust store (stage 5, OBSERVED on the A04 + mac).

- [ ] Signed APK, identities recorded (PLAT-006).
- [ ] §30 acceptance harness, run on both platforms on real hardware →
      only then may a platform be called "supported".

### Phase 4 — SDK + flagship integrations · partially `IMPLEMENTED` / `OBSERVED` (SDKs built + contract-tested in stage 9; both flagships merged and in the apps in stage 10)

> **App wrapper pilots (branch `apps/native-wrappers`, merged from `security-fix`
> 2026-11-07):** both native app wrappers exist and are CI-compiled — macOS
> (SwiftUI; `swift build` clean, full L3 loopback demo through the C ABI,
> `swift run carryon-demo-smoke` exit 0 incl. graph/chunk/budget/suspend
> scenarios, `CarryOn.app` assembled + ad-hoc codesigned) and Android (Gradle
> Kotlin-DSL + Compose; **first-ever compile in CI 2026-11-07** —
> `assembleDebug` green, debug APK artifact; the first compile surfaced and
> fixed 3 latent resolution errors; JVM unit tests for the state-machine
> guard). GitHub Actions CI runs the rust green gate + both app builds on
> every PR. All demo evidence is OBSERVED (LOCAL) — one device, loopback TLS
> 1.3. *Update 2026-11-08:* the Android Demo Mode has since run on a real
> device (Galaxy A04, first run 2026-11-07, `OBSERVED (LOCAL — device-local)`),
> and the Swift binding + Kotlin/JNI shim grew into the stage-9 SDKs checked
> below (`IMPLEMENTED`, not published). No platform is "supported" (§30
> unrun). Claim table: `apps/README.md`.

- [x] Swift Package over the C ABI (macOS; iOS dropped) — `sdk/swift`, stage 9
      ([#11](https://github.com/Ping-2o/carry-on/pull/11)): **IMPLEMENTED** — ABI 1.3 → SDK 1.3.0, ABI + contract-parity
      suites green in CI. Publishing to an SPM registry is `TARGET`.
- [x] Kotlin/JNI bindings (Android) — `apps/android/carryon-kit` AAR, stage 9
      ([#11](https://github.com/Ping-2o/carry-on/pull/11)): **IMPLEMENTED** — contract-parity tests green on the host JVM
      in CI. Publishing to Maven Central is `TARGET`.
- [ ] `carryon-adapter-photocraft`:
  - [x] Phase 1 — research, adapter design, skeleton (16 tests, orchestrator-verified green) on branch `artcraft-bridge` (unmerged). Engine + CLI cross-builds **OBSERVED (LOCAL cross-compile, no device)**: aarch64-linux-android (NDK r27c) and aarch64-apple-ios, exit 0, logs in-repo. Native mobile GUI verdict: not realistic in months; realistic mobile editor path = the shipped WASM build (usability untested); adapter path = the headless engine.
  - [x] Phase 2 — ControlChannelDriver: **live L3 carry OBSERVED (LOCAL)** (live app → loopback TLS 57,659 B / 0.199 s → second live app, GUI-verified zoom/rotation/tool/selection restore); InProcessDriver: journal-mode carry + fail-closed authorize + composite-pixel replay oracle (IMPLEMENTED); journal-vs-snapshot measurement **OBSERVED (LOCAL)**: journal = 19–36% of snapshot across the tested grid (target #4 <50% holds on every document); unsaved object 90 B vs 7,419,132 B in the photo case. `app.save`-destroys-state finding recorded; EVD-006 verified (bearer tokens absent from all evidence).
  - [x] Phase 3 — photo journal replay (397 B journal vs 7,022,517 B snapshot, composite oracle match); **L4 + source-off proof with two LIVE apps (21/21 checks, OBSERVED, LOCAL — kill -9 source, dest keeps editing, restarted source reports AUTH_ReadOnly)**; **PHYSICAL mac→Galaxy A04 carry (OBSERVED, physical — 57,663 B LAN TLS, on-device composite render hash MATCH)**; edit-stream: journal ~117 B/step, no crossover < ~100k steps (extrapolation, labeled).
  - [x] Phase 4 tile-splitting (on branch, unmerged) — core budget admission cumulative + progressive (§6.8, `ImportOutcome::PartialBudget`, ABI minor 0→1 append-only — **a pre-existing per-object budget hole found and fixed**: an N-object closure whose sum exceeded the budget admitted entirely; with tiles this would have been a live bug); tile-split document encoding — manifest object + parent-linked BLAKE3 tile/blob objects (two-phase publish per tile); real-photo measurement (OBSERVED, LOCAL): split carry 5,930,649 B vs monolithic 6,868,017 B (delta = embedded previews the split doesn't carry), re-carry dedup moves **222,413 B wire vs 5.9 MB** (6 of 67 objects changed).
  - [x] Phase 4 physical L4 (**OBSERVED, PHYSICAL** — two machines, two NICs, LAN TLS): live mac app → split cut over the wire → **Galaxy A04 imports 50,391 B**, re-hashes everything from its own store, renders (composite `ef8c0c13…` identical mac↔device); §21.2 on-device: epoch 0→1, **device owns**; mac source-off (SIGKILL → reopened core `may_mutate=false`, relaunched app read-only-paired); **device FRESH-PROCESS continuation** — `document.edit` steps_ran=2, still owns. Stretch: `cargo xtask demo` live-harness registry (7 bundles on disk). Agent gate: 69 suites green, clippy/fmt clean; orchestrator re-verification on an isolated target dir in flight.
  - [x] Phase 5 (desktop half, stage 10) — **the flagship is in the product**: the
      macOS app's **PhotoCraft** pane sees a LIVE session over the app's loopback
      JSON control channel (chosen over MCP — same verbs, one tested surface),
      cuts it through `carryon-adapter-photocraft` (split carry: PhotoCraft's own
      stored ZIP entries → tiles), streams it in visible §6.8 budget windows, and
      restores it into a second live PhotoCraft (engine oracle AGREED; viewport/
      tool/selection reapplied). `carryon_photocraft_inspect/_register/_restore`
      (ABI 1.3, append-only); no fork, no MCP, no linked PhotoCraft runtime.
      **OBSERVED (LOCAL)** — two instances on ONE Mac; evidence
      `docs/evidence/20261108-photocraft-ux-local/`; design
      `docs/artcraft-bridge/UX.md`. Remaining Phase-5 candidates: physical
      many-tile run to the A04, L4 authority transfer in the pane, >16 MiB scale,
      artcraft↔kiwix object-model reconciliation (through the orchestrator).
- [ ] `carryon-adapter-kiwix`:
  - [x] Phase 1 — research, adapter design, skeleton (8 tests, orchestrator-verified green) on branch `kiwix-bridge` (unmerged). Sources pinned: libzim 9.8.2 `ad888b4`, libkiwix 14.3.0 `c8a4b8a`, kiwix-android `8fd5b93`, kiwix-apple `f410135`. Session models mapped (Android DataStore/Room, iOS CoreData `Tab.interactionState`); libzim chunk API confirmed (`getData(offset,size)` + direct access) → progressive bulk feasible. Builds **IMPLEMENTED**: libzim/libkiwix macOS, libzim→Android arm64, libzim→iOS staticlib via kiwix-build (SSD sparse image `/Volumes/kbwork`). libkiwix→Android **UNSUPPORTED** (Linux-host-only per kiwix-build) — honest negative, non-blocking (reading needs only libzim). Surface: standalone companion reader, no fork.
  - [x] Phase 2 — libzim C-ABI backend (C++ shim → C ABI → Rust FFI) **IMPLEMENTED** (host 12/12 tests incl. 4 real-ZIM; Android arm64 static link; iOS compile); **on-device probe + real session capture OBSERVED (physical)** on the Galaxy A04 — real Kiwix app session (27 MB ZIM, uuid cross-check passed), Chromium bundle carried but DROPPED-labeled; flagship measurement **OBSERVED (LOCAL, real bytes)**: A = 27,041,691 B vs D = 31,205 B → **D/A = 0.1154% (866.6×)** — target #4 passes by ~434×.
  - [x] Phase 3 — **physical LAN carry of the real session (45,522 B, OBSERVED, physical)**; **L4 over the reading position ON HARDWARE + reader.navigate on device after transfer (physical)**; **progressive ZIM materialization: article readable at 23.787% (physical)**; portable authority hash (uuid+size+sha256, cross-path regression); GB-scale math on WikiMed 1.86 GB: D/A = 0.0007% (138,769×, LOCAL); ZIM bulk correctly lives as L1 outside the cut.
  - [x] Phase 4 (partial, on branch, session cancelled + respawned) — **sparse lazy-index materialization: 0.0138% of the 1.7 GB WikiMed before first read (OBSERVED, physical)** — two orders past the planned ~3% target; **companion-shell first paint renders the carried article on-device (OBSERVED, physical)**. Gates 14/14 green on the branch.
  - [x] ~~iOS simulator run~~ — **DROPPED by owner (2026-10-29)** with the whole iOS scope; the respawned session is winding down (no iOS artifacts committed; leftovers inventoried for the record). Engine decision points (partial-fetch API, tiered caps) remain REPORT-ONLY.
  - [x] Phase 5 (mobile half, stage 10, [#14](https://github.com/Ping-2o/carry-on/pull/14)) — **companion reader in the
      Android app**: a real ZIM opened on the A04 through the compiled-in libzim
      backend, the reading position carried mac ⇄ A04 (**OBSERVED, PHYSICAL** for
      the carries; on-device reading `OBSERVED (LOCAL)`). Evidence
      `docs/evidence/20261108-kiwix-companion/`. Remaining: ZIM assets are not
      served yet (text-first render).

### Phase 5 — Theorem into the engine · `RESEARCH` (implemented, LOCAL measurement)

Make the `main.tex` block-sum theorem load-bearing instead of parallel:

- [x] **Encoding site: the sealed cut.** Coordinate `i` is the served size
      (`logical_size`) of authoritative object `i` of a sealed cut, in cut
      ordinal order. Rejected: the hash-chained journal (append-only — endpoint
      Hamming is the wrong cost model) and the store layout (content-addressed
      paths — a byte prefix is payload, not a block-sum view). The cut is the
      engine's immutable handoff boundary (§6.2), so a tile whose served size
      changes is one source-coordinate update (the view is a size summary, not a
      content digest).
- [x] **View-pure encoding attaining `q+1`**: `crates/carryon-core/src/checkpoint.rs`
      instantiates the proved all-but-one-child construction
      (`carryon-math-core`) over a tile-pyramid plan (whole → row bands → rows →
      half-rows → cells). Behind the opt-in `blocksum-checkpoint` feature; the
      C ABI / both apps never enable it, and the index is derived, never persisted.
- [x] **Measured on a real hierarchy**: the real PhotoCraft demo document
      (2400×1500, 256 px tiles → 10×6 = 60 tiles, 5,914,711 tile bytes) saved by
      the pinned engine. q=4, bound **5**; across all 60 single-tile updates
      measured max **5** (attained), min 1, mean **3.466**
      (histogram 1:1, 2:8, 3:21, 4:22, 5:8); every checkpoint view equals the
      block sums computed independently from the source. A six-tile update
      measures 12 — reported as a multi-coordinate change, **not** bounded by
      `q+1`. Raw identity storage changes 1 symbol but is **not view-pure**.
- [x] **Recorded honestly (update-cost theorem ≠ delivery)**: the theorem bounds
      persistent symbols, not wire bytes, latency, or probes. The engine index is
      a research view; no delivery win is claimed and no transfer path consumes
      it. `main.tex` §benchmark gained the same boundary note; the Kani harnesses
      are model-level (4/4, `prototype/math-core/src/verification.rs`).
      OBSERVED (LOCAL): `xtask bench-blocksum` → evidence bundle.

## 3. Flagship application candidates (researched 2026-10-27; status column updated 2026-11-08)

| Candidate | Role | Integration path | Platforms | License | Status | Main risks |
|---|---|---|---|---|---|---|
| **PhotoCraft** (`storytold/photocraft`, 74k★) — ArtCraft suite of 13 pure-Rust apps | **primary L3/L4 desktop flagship** | same-language: crate-level or via their JSON control channel + MCP (no fork); layered doc = prerequisites (layers) / optional (pixels) / immediate (selection+tool) | macOS/Win/Linux + Web (WASM); **no native mobile** | Apache-2.0 | **merged** ([#3](https://github.com/Ping-2o/carry-on/pull/3)) and **in the macOS app** (stage 10, [#13](https://github.com/Ping-2o/carry-on/pull/13); `OBSERVED (LOCAL)`) | early alpha, API churn; WASM-in-browser is not a §30 platform |
| **Kiwix** (libkiwix) | **mobile mass flagship** | adapter: ZIM path (L1) + current article + position (L3); giant content vs tiny "needed now" shows `bytes_before_first_action` | **macOS/iOS/Android**/Win/Linux | open source | **merged** ([#2](https://github.com/Ping-2o/carry-on/pull/2)) and **companion reader in the Android app** (stage 10, [#14](https://github.com/Ping-2o/carry-on/pull/14); carries `OBSERVED (PHYSICAL)`) | libkiwix→Android UNSUPPORTED (reading needs only libzim) |
| **Delta Chat** (Rust core, C-FFI) | backup L4 candidate | patch core (Rust) or wrap C FFI; session = draft + chat + scroll | iOS/Android/desktop | open source | reserve | someone else's core; messenger UX expectations |
| **Zotero** (open-source iOS app) | academic alternative | Swift-side adapter: PDF + annotations + reading position | iOS/Android/desktop | open source | reserve | desktop app is JS; narrow audience |
| **Godot / KiCad** | optional desktop "wow" | editor session adapter (scene/PCB + unsaved edits) | desktop only | MIT | reserve | no mobile; large codebases |
| **KOReader** | reserve | position + highlights session | Android/desktop (no iOS) | AGPL | reserve | breaks 3-platform story |
| **Logseq / Joplin** | reserve | notes + draft | all 3 | open source | reserve | TS/RN integration; small files (nothing progressive to shine) |

L0/L1 works with **any** file-based app today (no integration) — physically
demonstrated via Samsung Gallery (`appcont_handoff.sh`).

Flagship pairing rationale: **PhotoCraft shows depth** (L4 authority, Rust-native
integration, theorem-adjacent domain), **Kiwix shows breadth** (native iOS+Android,
massive content, mass audience).

## 4. Progress log

| Date | Entry |
|---|---|
| 2026-10-27 | Machine-checked authority protocol landed: `prototype/authority-model` — Kani 11/11 exhaustive harnesses + stateright exhaustive interleavings (commit `e8f47af`). MODEL-level evidence added to TARGETS.md #3. |
| 2026-10-27 | Paper (`main.tex`) updated to arXiv-ready: PET/FEC related work (Albanese et al. 1996; Lin & Costello) per A. Rudra's pointer, terminology map per M. Wootters' feedback, acknowledgments (non-endorsing), Kani/stateright verification note (§9). Uncommitted by design. |
| 2026-10-27 | Flagship candidate research completed (table above); frontier direction + phases fixed in the maintainer notes + this file (public references: the spec and `CONTRIBUTING.md`). |
| 2026-10-28 | **ArtCraft Phase 1 complete** (`artcraft-bridge`, unmerged, orchestrator-verified): RESEARCH/ADAPTER-DESIGN/MOBILE-FEASIBILITY + `carryon-adapter-photocraft` skeleton (16 tests green). Engine + CLI cross-compile OBSERVED (LOCAL) for Android + iOS; native mobile GUI verdict: not in months (realistic mobile path: WASM build). Integration rec: in-process engine + control channel. |
| 2026-10-28 | **Kiwix Phase 1 complete** (`kiwix-bridge`, unmerged, orchestrator-verified): RESEARCH/BUILD-EVIDENCE/ADAPTER-DESIGN + `carryon-adapter-kiwix` skeleton (8 tests green, fail-closed libzim backend). libzim builds IMPLEMENTED (macOS/Android/iOS); libkiwix→Android UNSUPPORTED (honest negative). Session models mapped on both apps; surface rec: companion reader, no fork. |
| 2026-10-28 | **Phase 2 dispatched** to both sessions: artcraft → ControlChannelDriver + InProcessDriver + journal-vs-snapshot measurement; kiwix → libzim C-ABI backend + real Android capture (Galaxy A04) + first real-ZIM D/A measurement. |
| 2026-10-28 | **ArtCraft Phase 2 complete** (`artcraft-bridge`, orchestrator-verified where checked): first LIVE L3 carry with GUI-verified restore (OBSERVED, LOCAL); InProcessDriver + replay oracle (IMPLEMENTED); journal-vs-snapshot: journal 19–36% of snapshot, target #4 holds on the grid. `app.save` state-destruction finding + non-destructive duplicate-snapshot workaround. Pending: 16 MiB cap — owner decision. |
| 2026-10-28 | **Kiwix Phase 2 complete** (`kiwix-bridge`, orchestrator-verified 12/12): libzim backend real on host + Android static link + on-device probe (OBSERVED, physical, Galaxy A04); real session capture from the real app (physical); D/A = 0.1154% (866.6×) on a 27 MB ZIM. libkiwix→Android UNSUPPORTED stands. |
| 2026-10-28 | **Phase 3 dispatched** to both sessions: artcraft → photo journal replay + live-app L4 + source-off proof + physical LAN carry + real-edit-stream; kiwix → physical LAN carry + on-device L4 + progressive ZIM materialization + iOS link + GB-scale measurement. |
| 2026-10-28 | **Owner decision: 16 MiB core object cap → option B (per-tile splitting)** — manifest as one object, BLAKE3 tiles as parent-linked content-addressed objects. Queued into the artcraft session after its Phase 3 scope. |
| 2026-10-29 | **ArtCraft Phase 3 complete** (`artcraft-bridge` 4585ec5, orchestrator-verified 32/32): photo journal replay (oracle match); LIVE L4 + source-off proof with the real app (OBSERVED, LOCAL); **PHYSICAL mac→Galaxy carry with on-device composite render match (OBSERVED, physical)**; edit-stream journal ~117 B/step, crossover ≈100k steps away (extrapolation). |
| 2026-10-29 | **Kiwix Phase 3 complete** (`kiwix-bridge`, orchestrator-verified 14/14): physical LAN carry (45,522 B) + on-device L4 navigate (OBSERVED, physical); progressive materialization readable at 23.787% (physical); portable authority-hash fix; WikiMed GB-scale: D/A = 0.0007% (LOCAL). iOS simulator cut from scope — compile-level only, honestly labeled. |
| 2026-10-29 | **Context handoff**: Phase 4 dispatched to two FRESH sessions in the same worktrees/branches (artcraft → tile-splitting + physical L4; kiwix → iOS sim + first paint + scale-up). Engine decision points from kiwix (partial-fetch API, tiered caps) routed REPORT-ONLY to avoid two branches editing core concurrently. |
| 2026-10-29 | Kiwix Phase 4 partial landed before its session was cancelled (respawned fresh): **lazy-index materialization 0.0138% of the 1.7 GB WikiMed before first read (physical)** + **rendered first paint on-device (physical)** — 14/14 verified on the branch; iOS simulator delegated to a fresh session. ArtCraft: tile-splitting core series committed (progressive §6.8 budgets, parent-linked tiles, `tile_progressive` on the real photo); physical L4 in flight (Android cross-build of the destination). |
| 2026-10-29 | **Owner decision: iOS DROPPED from scope** — two-platform frontier (macOS + Android; "Android↔Mac and back is enough"). Phase 1 struck out; Phase 3 is now §30 × 2; the iOS sim session wound down without committing iOS artifacts (inventory kept in the worktree). iOS may return later; nothing is lost. |
| 2026-10-29 | Kiwix iOS scope-out clean: branch verified 14/14, zero iOS runtime claims anywhere (Phase-3 evidence explicitly records the sim run NOT DONE); the untracked `shell/ios/` bridge layer inventoried for the record. Phase-1-era compile-level iOS cross-compile evidence **kept** as honest history (orchestrator decision — labeled cross-compile-only, no runtime claim). |
| 2026-10-29 | **Kiwix branch pushed → draft PR [#2](https://github.com/Ping-2o/carry-on/pull/2) opened** (Kiwix flagship bridge: adapter, physical carry, progressive ZIM materialization), linked to the orchestration session. Full workspace gate running on the branch before ready-for-review. ArtCraft physical L4 still in flight. |
| 2026-10-29 | **Infra incident + fix**: the first full workspace gate on kiwix-bridge failed with a phantom `PartialBudget` non-exhaustive match — a `carryon-core` rmeta cached from the parallel artcraft worktree leaked through the SHARED `CARGO_TARGET_DIR` on the SSD. Not a branch defect; kiwix sources have no such variant (verified). Fix: per-checkout target dirs (`target-kiwix`, `target-artcraft`; convention now in `CONTRIBUTING.md` → Build notes); clean kiwix workspace gate re-running on its own dir. PR #2 stays draft until it passes. |
| 2026-10-29 | Kiwix fmt fix on branch (`1138079`): workspace-wide `cargo fmt` — `factory.rs` formatting was missed by per-crate checks (the agent edited ffi outside its crate). Branch pushed; PR #2 updates. |
| 2026-10-29 | **ArtCraft Phase 4 complete** (`artcraft-bridge`, agent gate 69 suites green): tile-splitting in core (cumulative+progressive §6.8 budget admission — a **pre-existing core budget hole found and fixed**; `ImportOutcome::PartialBudget`; ABI minor 0→1), real-photo split carry (5.93 MB vs 6.87 MB monolith; re-carry dedup 222,413 B wire vs 5.9 MB), and **PHYSICAL L4 — the flagship proof on hardware**: live app → split cut → Galaxy A04 (50,391 B), §21.2 ownership on device, mac source-off + read-only refusal, device fresh-process continuation. |
| 2026-10-29 | **M1 CLOSED — both flagship bridges merged to main.** #2 (kiwix, `74a3afd`) then #3 (artcraft, `7cd1690`, rebased cleanly 20/20). Merged-tree gate: **202 tests / 0 failures, fmt clean, clippy -D warnings clean** on an isolated target dir. main now carries: both L3/L4 flagship adapters, tile-splitting core (cumulative §6.8 budgets + `ImportOutcome::PartialBudget`, ABI minor 1), physical L4 on hardware for both flagships, all evidence bundles. Next frontier: discovery → APK/signing → §30 × 2 (macOS + Android; iOS dropped by owner). |
| 2026-11-05 | **App wrapper pilots landed** (branch `apps/native-wrappers`, unmerged): macOS SwiftUI app drives the full L3 demo pipeline through the C ABI (OBSERVED, LOCAL — one device, loopback TLS 1.3); Android Compose app build-ready `TARGET` (no SDK on the authoring machine; JNI shim NDK-syntax-checked, 49/49 Kotlin↔C symbols cross-checked, engine `.so` fetched). First slices of the Phase-4 SDK items — the SDK checkboxes remain unchecked. See `apps/README.md`. |
| 2026-11-07 | **Review rounds on the app wrappers closed** (PR #5, merged into `apps/native-wrappers` as `faf48f5`): concurrent session polling removed (counters sampled between wire ops only), honest graph-authority skip, real source-off (source engine closes), UTC + NSD `pr` fixes, dest-only evidence metrics, Android timeout watchdog + zombie-pipeline isolation (generation guard + JVM unit tests, `testDebugUnitTest` in CI). Photocraft dependency pin now resolves via the canonical GitHub URL (workspace reproducible off the authoring machine). |
| 2026-11-07 | **CI (GitHub Actions) + first-ever Android compile**: rust green gate + macOS smoke + Android `assembleDebug` on every PR; the first `compileDebugKotlin` found 3 latent resolution errors (fixed); Android build claim upgraded to `IMPLEMENTED` (CI compile) in `apps/README.md` — the app has still never RUN on a device. Merged-tree gate green (run 42371949597). |
| 2026-11-08 | **Stage 3 — L0/L1 onboarding ladder in the apps** ([#6](https://github.com/Ping-2o/carry-on/pull/6)): mac «Carry File» ⇄ A04 «Receive» over LAN TLS 1.3, the file opened in a real Android app — `OBSERVED (PHYSICAL)`. Claim row: `apps/README.md`. |
| 2026-11-08 | **Stage 4 — engine-side discovery, NET-003** ([#7](https://github.com/Ping-2o/carry-on/pull/7)): the §18.3 TXT contract is owned and validated by the engine; mac `mdns-sd` ⇄ A04 NSD — **PASS** both directions (537 ms / 177 ms, gate < 10 s), `OBSERVED (PHYSICAL)`. Evidence: `docs/evidence/20261108-net003-discovery/`. |
| 2026-11-08 | **Stage 5 — PIN/QR pairing (§18.4) + PLAT-002** ([#8](https://github.com/Ping-2o/carry-on/pull/8)): fresh pair mac ⇄ A04, verification string matched on both screens; identities + trust sealed in Keystore/Keychain — `OBSERVED (PHYSICAL)`. Evidence: `apps/android/evidence/20261108-a04-pairing/`. |
| 2026-11-08 | **Stage 6 — cross-device handoff in the UI** ([#10](https://github.com/Ping-2o/carry-on/pull/10)): discovery → pairing → import → action on real devices; discovery 308 ms, paired transfer 989 ms (500 KB) — `OBSERVED (PHYSICAL)`. Evidence: `docs/evidence/20261108-xdevice-handoff/`. |
| 2026-11-08 | **Stage 8 — §30 acceptance harness** ([#9](https://github.com/Ping-2o/carry-on/pull/9)): engine-scope harness, LOCAL, with an honest DEFERRED matrix. The real-hardware §30 run on both platforms is still `TARGET`; no platform is "supported". |
| 2026-11-08 | **Stage 11 (RESEARCH) — block-sum theorem in the engine**: the sealed cut's authoritative sizes are encoded by the proved all-but-one-child construction (`crates/carryon-core/src/checkpoint.rs`, opt-in `blocksum-checkpoint`; the C ABI/apps never enable it). Real 60-tile PhotoCraft pyramid: q=4, bound q+1=**5**, measured single-tile-update max **5**, min 1, mean **3.466**; views match the independent reference; a 6-tile change is 12 (not the theorem's unit). Kani model harnesses 4/4. Honest boundary: update cost ≠ delivery — no transfer path consumes the index. Evidence: `docs/evidence/20261108-blocksum-checkpoint/`. |
| 2026-11-08 | **Stage 9 — distributable SDKs** ([#11](https://github.com/Ping-2o/carry-on/pull/11)): Swift Package (`sdk/swift`) + Kotlin AAR (`apps/android/carryon-kit`), SDK semver follows the ABI (now ABI 1.3 → SDK 1.3.0); ABI + contract-parity suites green in CI — `IMPLEMENTED`. Publishing is `TARGET`. |
| 2026-11-08 | **Stage 10 desktop flagship (PhotoCraft) in the product** (branch `flagship/photocraft-ux`): the macOS app's PhotoCraft pane drives a LIVE PhotoCraft over its loopback **JSON control channel** (not MCP), captures the session into the adapter, and carries it into a second live PhotoCraft — **OBSERVED (LOCAL)**, two instances on ONE Mac. 51 sealed objects (48 PhotoCraft tiles) moved in 17 §6.8 budget windows (256 KiB, widened for the 4.16 MB dirty snapshot); destination engine oracle AGREED; tool/zoom/selected layers restored. ABI 1.3 (`carryon_photocraft_inspect/_register/_restore`, append-only). No fork; no physical/§30 claim. Evidence: `docs/evidence/20261108-photocraft-ux-local/`. |
| 2026-11-08 | **Kiwix companion reader — mobile half (stage 10) — PHYSICAL mac⇄A04.** The Android app's Kiwix tab opens a real 27 MB ZIM through the compiled-in libzim backend (rendered Main Page), and the reading position carried both ways over LAN TLS 1.3: mac→A04 recv 45,522 B → `bytes_before_first_action=45,522` (D/A 0.1685 % of 27,010,448 B), restore `index @ 42`, authority epoch 1, on-device navigate; A04→mac recv 45,526 B, restore `index @ 0`, authority, mac navigates to «Эйнштейн, Альберт» @ 321. `time_to_action_ready` 2,392 ms (app side). The ZIM itself never crossed (strategy D). Evidence: `docs/evidence/20261108-kiwix-companion/`. Engine needs `--features kiwix`; text-first render (assets not served). NOT "supported" (§30 unrun). |
| 2026-11-29 | **PRs #52–#62 merged + Carry-On Studio (Live Canvas) + CI app artifacts.** Merged Android toolchain modernization (AGP 9.5.1, Kotlin 2.4 built-in, compileSdk 37 / targetSdk 36, Compose BOM 2026), Production UI overhaul (macOS HIG + Android Material 3 with CI-rendered deterministic light/dark screenshots in `docs/screenshots/`), `AGENTS.md` reference cleanup, release signing workflow (`.github/workflows/release.yml`, `docs/RELEASING.md`) and SDK publish workflow (`.github/workflows/sdk-release.yml`, `docs/SDK-VERSIONING.md`), Android CameraX QR scanner (`docs/QR-SCANNING.md`), Kiwix local ZIM asset serving (`reader.asset`), PhotoCraft macOS L4 authority pane, and design/licensing docs (`docs/LARGE-SESSIONS.md`, `docs/ADAPTER-OBJECT-MODEL.md`, `docs/kiwix-bridge/LICENSING.md`). Added **Carry-On Studio (Live Canvas)** bidirectional Mac ⇄ Android continuation (`org.carryon.studio.v1` over `org.carryon.editor`, LAN TLS 1.3, CORE-004 SHA-256, L4 single-writer authority transfer `may_mutate`, plus `LOCAL` loopback mode — `IMPLEMENTED`; physical run `TARGET`) and CI artifact uploads (`CarryOn-macos` / `CarryOn-macos.zip`, ad-hoc signed LOCAL-ONLY, and `carryon-debug-apk`). **Claim-label boundary (§2):** no `TARGET` claim was upgraded without hardware or secret-backed evidence — PLAT-006 signing, published SDKs, device QR/Kiwix-asset/PhotoCraft-L4/Studio runs, and §30 platform acceptance remain `TARGET`; no platform is "supported". |

