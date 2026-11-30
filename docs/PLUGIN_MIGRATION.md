# Plug-in migration: audit and plan

> **Status: in progress.** This records the findings of a full-tree review of `main` and the
> plan to finish the UI-as-plug-in migration. The design target is in
> [PLUGIN_ARCHITECTURE.md](PLUGIN_ARCHITECTURE.md). Each phase lands as its own small PR; phases
> marked **done** below are implemented, the rest are still planned. The currently shipped contract
> is [HEADUNIT_SURFACES.md](HEADUNIT_SURFACES.md).

## Current state, with evidence

| Area | Today |
| --- | --- |
| Plug-in contract | `gearslip/src/main/java/app/seb3thehacker/gearslip/surface/HeadunitSurface.kt:32` — `id`, four capabilities, `attach/detach/onFocus/onTouch/onKey/onRotate` |
| State exposed | `surface/SurfaceContext.kt:16-34` — six read-only flows: session, frame, insets, night, carData, vehicle |
| Frame production | `surface/FrameSource.kt:25-37` (H.264 bytes into core-owned `FrameOutput`); one production implementation, `PlaceholderFrameSource.kt:19`, which feeds YUV straight into `MediaCodec`; tests add `FakeFrameSource` at `surface/Fixtures.kt:19` |
| Registry | `surface/HeadunitSurfaces.kt:28-92` — one global slot, factory or instance; `install`/`installSurface`/`installSurfaceIfAbsent`/`clear`, and `select` captures surface, generation and trust |
| Runner wiring | `GearslipRunner.kt:1300-1400, 161-195` attaches/starts a source, routes input by capability, releases on stop and EOF |
| App wiring | `GearslipActivity.kt` installs the trusted bundled `WebSurface` at `onCreate` only when nothing is registered, and selects the current registration when a car connects. The page receives state and input but declares no frame capability. |
| Hosted car apps | `host/CarAppConnection.kt` binds templated apps and lends surfaces through `attachSurface()` at `:508`; called for a trusted pixel-mode lease |
| Session state | Process-wide `object`s: `SessionStatus`, `CarEnvironment`, `CarServices`, `CarKeys`, and internal `CarAlerts`/`CarToasts` flows |
| Tests | 26 pure-JVM files (verified with `find gearslip/src/test -name "*.kt"`); `surface/SurfacePluginTest.kt:16-130` has eight plug-in tests, including a focused natural-EOF teardown case, and `surface/ArchitectureTest.kt` guards the core boundary; no instrumentation tests exist |
| Modules | `:core-api` and `:protocol-core` are pure JVM modules; `:gearslip` holds Compose, the car-app host and the app wiring. MapLibre and OkHttp were removed in Phase 0 |

## Findings

1. **The installed renderer proves the core link but draws no car frames.** `GearslipActivity`
   installs the bundled `WebSurface` at the composition root. It declares `TOUCH` and `KEYS`, drives
   the phone's renderer preview from the live `SurfaceContext.snapshot`, and sends page commands
   through the session's validated sink using the pure `WebUiContract` JSON format. It declares no
   frame capability, so every car session still generates the placeholder frame. A renderer that
   draws into `SurfaceFrameSource` is still needed before the old car UI can reach the head unit.

2. **Hosted navigation apps have nowhere to draw.** `CarAppConnection.attachSurface()` (`:508`) is
   now called when an installed renderer declares `PROVIDES_PIXELS` and supplies a lease; no such
   renderer ships yet, so it stays effectively unused. `detachSurface` is released with the lease,
   but `replaceDeadSurface`, `reportAreas` and the gesture methods at `:623-643` still have no
   callers. The host's `template` (`:88`), `trip` (`:692`), `panMode`/`atRoot` (`:465-473`) and
   `surfaceEpoch` have no external reader: templates arrive and are dropped, while
   [BUILDING_APPS.md](BUILDING_APPS.md#drawing-a-map) promises a lent surface nobody supplies.

3. **`SurfaceContext` is not a complete view model.** It exposes six flows, implemented inline in
   `GearslipRunner.kt:1241-1249`. Media playback (`media/CarMediaStatus.kt`), calls
   (`call/CarPhoneStatus.kt`), notifications (`notify/CarNotifications.kt`), navigation turns
   (`notify/PhoneNavigation.kt`), sensor readings (`car/CarSensors.kt`), hosted-app templates and
   status, the car-app catalog (`host/CustomCarApps.kt`) and the alert/toast queues
   (`car/CarAlerts.kt:26`, `car/CarToasts.kt:24`) are all session state a renderer cannot see. Rebuilding the old
   car UI as a plug-in is impossible without widening this boundary.

4. **Plug-in callbacks are failure-isolated.** `SurfaceGuard` wraps every surface and frame-source
   call, including capability reads, `attach`, `detach`, focus, input, keyframe requests, bitrate
   reads and writes, `start` and `stop`; a failure is logged and dropped instead of reaching the
   `run()` catch-all. A reusable throwing-plug-in suite lives in
   `surface/SurfaceFailureIsolationTest.kt`. The remaining gap is `FrameOutput`: the only
   implementation is the anonymous object at `:1254` (no test fake implements it), so a plug-in
   that writes bytes directly into the encoder still has no buffer between it and the transport.
   A plug-in must never be able to end a drive.

5. **Most session state is still process-global, not session-scoped.** `SessionOwner` now owns
   connection phase and focus for one session with a generation; `SessionStatus` and `CarFocus`
   delegate to it and late writes are rejected, including generation-bearing writes made while no
   owner is attached. `CarData` publishes through a `VehicleSessionState`, `CarEnvironment`
   through an `EnvironmentSessionState` and `CarSensors` through a `SensorSessionState`; `CarKeys`
   pins key handling to the attached owner, so a stale renderer's command sink cannot drive the
   car. Session-originated `CarServices` start and teardown are generation-gated too, but its
   other mutators, the alert/toast objects, `CarNotifications`, `PhoneNavigation`,
   `LocationKeepAlive` and the wireless callback holders are still shared across sessions. Their
   mutators remain public, and `CarSettings.setPipeAudio()` still reaches the audio transport.
   Parallel sessions and clean tests remain blocked until those owners move behind a session
   owner too.

6. **The registry has a generation and multi-surface routing.** `HeadunitSurfaces.generation()`
   bumps on every install/clear; a `SessionState` pins it at attach and stops publishing after a
   swap. `SurfaceContract` refuses a renderer whose version differs, and keyed registrations route
   focus and input to every surface in one selection. Only the primary surface feeds the single
   encoder; per-surface frame sources and focus arbitration are still open.

7. **Only encoded frames are accepted by default.** `FrameSource` still requires the plug-in to
   produce H.264 unless it uses the new `SurfaceFrameSource`: the core owns an H.264 encoder, hands
   its input Surface to the renderer and pumps the encoded bytes, with bitrate and keyframe policy
   unchanged. `PROVIDES_PIXELS` and `PixelLeaseProvider` still let a renderer lend a Surface to
   hosted apps. What is missing is a shipping pixel renderer and device frame-pacing validation.

8. **UI policy still lives in the core.** `car/CarKeys.kt:59-100` consumes media and call keys itself
   and publishes `screenKeys` to a flow with no subscriber. `CarFocus.exitToCar()` now goes through
   the session-owned command layer.
   Keycodes are now plain `surface/api/KeyCodes.kt` integers in the core and the plug-in contract;
   `CarMedia` still builds a `KeyEvent` only for the Android media-session Intent it must send.
   `HeadunitSurface.onKey` can now consume a key before core acts on it, and a renderer may return a
   `KeyMap` with `CONSUME`/`CORE` actions per plain key code; the bound key request only grants
   untrusted renderers keys the car advertised or core already wants.

9. **Isolation is not build-enforced.** Everything is in one module;
   `gearslip/build.gradle.kts:239-244` declares Compose alongside protocol dependencies. Phase 0
   added `surface/ArchitectureTest.kt` to fail on View/Compose/renderer imports in core packages,
   but the module split itself is still pending. The unused `maplibre`/`okhttp` dependencies, their
   comments, and the `androidTest` declarations (no source set existed) were removed in Phase 0 and
   the Phase 4 residue cleanup (no `org.maplibre` or `okhttp3` imports ever existed in
   `gearslip/src`). Bitmap work also sits in core helpers — `host/CarModels.kt:76` keeps a global
   `LruCache<String, Bitmap>` and `:85` returns a `Bitmap` — so pure screen models need rasterization
   moved into the renderer.

10. **One test seam is still open.** `SurfacePluginTest` covers selection, basic routing and
    detach; `SurfaceFailureIsolationTest` covers the factory path, throwing plug-ins and generation
    swaps; `SurfaceForwardingTest` covers focus, bitrate forwarding and trusted vs untrusted key
    interception and sync-frame forwarding; `KeyRoutingTest` covers per-renderer key maps;
    `SurfaceAttachGateTest` proves the runner consults the pure stopped/detached decision;
    `SurfaceFactoryRoutingTest` chains a factory-produced selection into the exact frame-source
    choice; and the under-lock attach re-check has its own case. Only the full successful start
    path is untested: it reaches the autostart scope on Android's main looper and needs an
    instrumentation test.

11. **Docs and comments were stale about rendering.** [BUILDING_APPS.md](BUILDING_APPS.md#drawing-a-map)
    described a virtual display and chrome overlays that no longer exist, said Gearslip renders
    third-party screens in Compose, and claimed Gearslip draws its own keyboard and media UI.
    [CONTRIBUTING.md](../CONTRIBUTING.md#pull-requests) now reflects that feature PRs land on
    `main`; it previously directed work to `experimental`. Those sections are corrected here.
    Remaining drift was: `host/CarAppConnection.kt` comments about a Presentation/VirtualDisplay
    stage (corrected here), stale build-script comments, empty car-UI string headings, duplicate
    session text, unused speech `<queries>` and the orphaned log-share `FileProvider` (all removed in
    the earlier Phase 4 residue cleanup). No stale rendering claims remain in those comments.

12. **Most of the phone UI still bypasses the command layer.** `AppCommands`/`SurfaceCommands` now
    route audio choice and renderer commands, but composables still call core globals directly:
    `ui/SettingsScreen.kt:289-351,403-556`, `ui/HomeCarSettings.kt:99-435`,
    `ui/BluetoothAddressCard.kt`, `ui/WirelessButton.kt` and `ui/SetupGuideScreen.kt:335-347` mutate
    `AppSettings`, `CarSettings`, `CarBluetooth`, `WirelessLink` and `AndroidAuto`.
    `GearslipActivity.kt:128` wires `WirelessLink.sessionWaiting` to a `GearslipRunner` field, and
    `:302,356` calls `SessionStatus.failed()` from the UI.

13. **Dead UI state still has an owner but no consumer.** `CarEnvironment`'s unread `phoneDark`,
    `display` and `battery` flows and the battery receiver, and `PermissionActivity.permissionResults`,
    were pruned; the log-share `FileProvider` went with the Phase 4 residue cleanup. `CarSettings`
    still holds roughly 35 flows, many unread (`scale`, `playerTitle`, `navBarMode`, `screensaver`,
    `whatsNew*`, …); `CarSensors`, `CarNotifications`, `PhoneNavigation` and
    `GearslipLog.version/snapshot()` remain live but undrawn. This remaining dead weight belongs in
    a later prune, not in a plug-in SDK.

## State boundary inventory

The renderer must see session state, but it must not own it. The state owners below are currently
process-global; each needs a session-scoped replacement before a plug-in can be trusted. The last
row is an explicit exception: `UpdateChecker`, `WirelessLink` and `PermissionActivity` stay in the
app. Only their callbacks and generation need tightening, not a session-scoped replacement.

| Current owner | State it holds | Destination |
| --- | --- | --- |
| `SessionStatus` | phase (owned by `SessionOwner`), headlines, stuck-on link; generation-gated now | Immutable session snapshot; user-facing text belongs to the renderer |
| `CarEnvironment` | frame, insets, night, vehicle | `EnvironmentSessionState` on `SessionOwner`; stable flows, generation-gated writes |
| `CarData` | decoded vehicle readings | `VehicleSessionState` on `SessionOwner`; stable snapshot flow, generation-gated writes |
| `CarSensors` | raw vehicle readings | `SensorSessionState` on `SessionOwner`; stable flow, generation-gated writes |
| `CarServices`, `CarAppConnection`, `CarModels` | nav/browse/media connections (start/teardown generation-gated), templates, trip state, surface lease, icon bitmaps | Session-scoped host service; pure template models; rasterization in renderer |
| `CarKeys`, `CarFocus` | key policy (generation-gated), screen keys, focus request (focus owned by `SessionOwner`) | Command/intent layer; plain key codes instead of `KeyEvent` constants |
| `CarAlerts`, `CarToasts`, `CarNotifications`, `PhoneNavigation` | queues and overlays waiting for a renderer | Snapshot state; keep timers in core |
| `CarSettings`, `AppSettings`, `CustomCarApps` | persisted preferences, including audio transport toggles | Settings repository; transport-affecting changes go through commands |
| `UpdateChecker`, `WirelessLink`, `PermissionActivity` | channels/generation, wireless callbacks, permission results | Stay in the app; add subscriber checks and mirror generation to renderer swaps |

## Phased plan

Each phase ends with a green `./gradlew :core-api:test :protocol-core:test :gearslip:testDebugUnitTest :gearslip:assembleDebug --no-daemon`
and a docs update. Do not combine phases into one large PR.

### Phase 0 — Freeze the boundary (no behavior change) — **done**

- Introduce a pure-Kotlin `surface/api` package of immutable models and command types.
- Add a JVM architecture test that fails if a core package (`protocol`, `car`, `host`, `media`,
  `call`, `notify`, `update`, `surface/api`) imports `androidx.compose.*`, `android.view.View`,
  `android.view.ViewGroup`, `android.widget.*` or a concrete renderer package. Keep it as a guard,
  not a one-off. Explicitly allow `android.view.Surface`: `host/CarAppConnection.kt:17` needs it for
  the surface lease the target architecture retains, and it is not a UI hierarchy type. Keycodes
  and bitmaps are deliberately out of scope here — `KeyEvent` and `Bitmap` imports stay until
  Phase 1 (finding 8 and the state boundary inventory); a gate that also banned them would fail
  the existing tree.
- Extract `FakeContext`/`FakeSurface`/`FakeFrameSource` into shared test fixtures.
- Remove the dead `maplibre` and `okhttp` dependencies.
- **Exit:** the architecture test fails on a deliberately bad import; all existing tests pass.

### Phase 1 — Complete the session view model

- Extend `SurfaceContext` to cover the whole session: media, call, notifications, navigation turns,
  sensors, hosted-app templates and status, alerts, toasts, catalog, surface leases, and settings.
  Use immutable models; move `Bitmap`/`Drawable` conversion out of `host/CarModels.kt:76-109` into a
  renderer adapter, and replace `KeyEvent` constants in core with plain key codes.
- Move every owner in the inventory above except `UpdateChecker`, `WirelessLink` and
  `PermissionActivity` into a session scope, exposing read-only snapshots. Prune unread flows and
  dead state (finding 13) instead of publishing it. Core keeps alert timeouts and
  transport-affecting rules so a headless session still answers apps.
- Add JVM tests for template/snapshot mapping, state immutability across a session boundary, and
  absence of cross-session state leakage.
- **Exit:** a fake renderer can drive every screen the old car UI had, from flows alone.

### Phase 2 — Plug-in contract v2 and failure isolation

- Version field and capability enum are in place; focus/input routing for more than one surface is
  in place through keyed registrations and one shared generation.
- The command entry point (`AppCommands`/`SurfaceCommands`) is in place and `AudioChoiceDialog` now
  uses it; the rest of the phone UI still calls core singletons directly (finding 12).
- Wrap **every** plug-in call in `runCatching`, log it, and fall back to the placeholder: `attach`,
  `detach`, `onFocus`, `onTouch`, `onKey`, `onRotate`, `requestSyncFrame` and `applyBitRate`. Add the
  same guard to `releaseSurface()` so a bad `detach()` cannot skip cleanup.
- Give the registry a generation counter, re-checked after `attach()` and before publishing any state.
- Write a reusable contract test suite that any plug-in implementation must pass, including a
  plug-in that throws on each callback.
- **Exit:** a deliberately broken plug-in cannot stop a session or publish stale state after a swap.

### Phase 3 — Pixel mode and hosted-app surface lease

- Add a `PROVIDES_PIXELS` mode: the core lends an encoder-backed `Surface`; the plug-in draws into it
  and the core keeps bitrate control, resync and ack handling. The placeholder remains the fallback.
- Make `CarAppConnection` request a lease from the attached plug-in instead of expecting a
  `SurfaceView` that no longer exists; honor `surfaceEpoch` when a dead surface is replaced.
- Keep any virtual-display/Presentation machinery **inside the renderer module**, never in core.
- **Exit:** a small Compose test plug-in renders frames, and a templated navigation app draws into
  the lease; core contains no view code.

### Phase 4 — Split modules

- Done: `:core-api` (pure models and contracts) and `:protocol-core` (wire framing and touch decoding) are JVM modules; remaining candidates: `:car-app-host`,
  `:surface-placeholder`, `:surface-compose`, `:surface-web`, `:app` (phone UI, updater, wiring).
- Keep `applicationId`, shared signing, monotonic `versionCode`, ABI splits and APK naming in the
  app module, per [AGENTS.md](../AGENTS.md). Move the `-keep class androidx.car.app.**` rule with
  the car-app host module.
- **Done:** residue from the Phase 0 dependency removal was cleaned up: the MapLibre ABI-split and
  packaging comments/config, the unused `androidTest` declarations, the Nothing-UI comment, unused
  recognition/TTS `<queries>`, empty car-UI string headings and the orphaned log-share
  `FileProvider` (no screen calls `GearslipLog.shareableFile`). Phase 0 removed the dependencies
  themselves; this phase does not repeat that step.
- Update Gradle task paths in `.github/actions/gearslip-build/action.yml`,
  `.github/workflows/kotlin-checks.yml`, `.github/workflows/codeql.yml`, and the commands in
  `AGENTS.md`, `CI.md`, `README.md` and `CONTRIBUTING.md`.
- **Exit:** a build without `:surface-web` or `:surface-compose` still produces a working app with
  the placeholder; CI and the documented verification commands work unchanged in effect.

### Phase 5 — External plug-ins and a WebView reference renderer

- Implement the binder "Gearslip apps" specification in [BUILDING_APPS.md](BUILDING_APPS.md#gearslip-apps) as
  an external surface provider, with version negotiation, a permission/signing allowlist and the
  same command contract. Keep untrusted plug-ins out of the transport path.
- P1 landed the in-process half of this: `surface/web/WebSurface` loads a bundled, version-pinned
  page, pushes real `SurfaceSnapshot` values as JSON and parses page commands back into
  `SurfaceCommand`. The remaining work is a frame source for the car, hosted-app surface drawing,
  and the external plug-in boundary described below; use the old interactive mocks as design source,
  not as runtime code.
- Measure frame pacing, touch latency and memory with this renderer before treating it as shippable.
- **Exit:** an external plug-in and a WebView plug-in both render and take input with no core changes.

## Remaining gaps and blockers

These items are still open after the incremental phases above. They are recorded here rather than
silently dropped; each names the work that is actually blocking it.

- **Session-owned state (Phase 1 / finding 5).** The renderer gets a session-scoped, redacted
  snapshot, and `SessionStatus`, `CarFocus`, `CarData`, `CarEnvironment`, `CarSensors` and
  `CarKeys` reject stale writes through a session owner and a generation, as do session-originated
  `CarServices` start and teardown. Most of `CarServices`, the alert/toast/notification owners,
  `LocationKeepAlive` and the wireless callback holders are still process-wide. Moving them needs
  the same session-scoped mutation, so parallel sessions and clean tests remain blocked until
  those refactors land.
- **Multi-surface routing (Phase 2).** `SurfaceContract` refuses mismatched versions, additional
  surfaces share one pinned generation, and focus/input/detach reach every registered surface.
  Renderers can declare their own key maps (finding 8). What remains is per-surface frame sources
  and focus arbitration between renderers: only the primary surface feeds the single encoder, and
  choosing which renderer owns the screen needs a product decision.
- **Encoder-backed pixel frames (Phase 3 / finding 7).** `SurfaceFrameSource` now consumes a
  renderer's pixels into H.264 and shares the placeholder's pure encoder defaults. It is not wired
  to a shipping pixel renderer: that needs a renderer that draws into the encoder's input Surface,
  plus frame-pacing measurements on a device, which the pure-JVM suite cannot provide.
- **Module split (Phase 4).** `:core-api` and `:protocol-core` are extracted as pure JVM modules.
  The remaining candidates (`:car-app-host`, `:surface-placeholder`, `:surface-compose`, `:app`)
  must keep one application id, signing key and monotonic version code in the app module and update
  every CI task path in the same change. That coordinated build/CI window is still unscheduled;
  individual extractions that do not move the app identity or CI paths continue as separate PRs.
- **External plug-ins and WebView renderer (Phase 5).** The in-process WebView link is live (P1),
  but the binder wire format in [BUILDING_APPS.md](BUILDING_APPS.md#gearslip-apps) is still specified
  only, blocked on one security decision: which external callers may receive the redacted snapshot
  and submit commands, and what signing digest/package allowlist proves that identity. No external
  caller is trusted today; the registry promotes only compile-time surfaces the app explicitly
  installs as trusted. Until the allowlist is decided, an external binder provider must stay
  untrusted and cannot be given command access. The WebView renderer drawing to the car is blocked
  on the frame-source and device pacing work, not on that trust decision.
- **Remaining test seams (finding 10).** The entry attach decision, the under-lock second guard
  and factory-selected frame-source routing are now covered by pure seams. Only the full
  successful start path still lacks a test: it reaches the autostart scope on Android's main
  looper, so that last case needs an instrumentation test, not another pure-JVM case.

## Risks and gates

- **Performance:** a real renderer pays for composition and pixel copies; the placeholder numbers do
  not predict it. Gate Phase 3 on measured frame deadlines with the slowest intended renderer.
- **Safety:** plug-in failures and plug-in swaps must never reach the installer or transport. Keep
  the updater's generation rules in [AGENTS.md](../AGENTS.md) separate from, but mirrored by, the
  renderer generation counter.
- **Compatibility:** keep one package name, one signing key and one monotonic version-code sequence.
  Do not promote a build made with local pinning flags.

## Docs to keep in sync

[README.md](../README.md) · [HEADUNIT_SURFACES.md](HEADUNIT_SURFACES.md) ·
[BUILDING_APPS.md](BUILDING_APPS.md) · [CONTRIBUTING.md](../CONTRIBUTING.md) ·
[CI.md](../CI.md) · [AGENTS.md](../AGENTS.md) · this file
