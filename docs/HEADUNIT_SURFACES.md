# Head-unit surfaces

> **Current contract.** `GearslipActivity` installs the bundled `WebSurface` at `onCreate` as the
> trusted in-process renderer. It declares input capabilities and drives the phone's renderer
> preview from the live `SurfaceContext.snapshot`, but no frame capability, so the car still sees
> `PlaceholderFrameSource`. `installSurfaceIfAbsent` never clobbers a renderer registered earlier.
> The remaining gaps are recorded in [PLUGIN_MIGRATION.md](PLUGIN_MIGRATION.md); the design target
> is in [PLUGIN_ARCHITECTURE.md](PLUGIN_ARCHITECTURE.md).

Gearslip's Android Auto Protocol (AAP) core owns the car connection, the frame clock and input
decoding. It does **not** own any pixels. A head-unit UI is a plug-in: implement
`app.seb3thehacker.gearslip.surface.HeadunitSurface`, register it once in the phone app, and the
session will drive it. The core contains no Compose, View or drawing code.

## The contract

`HeadunitSurface` declares:

- `id` — used in session logs.
- `capabilities` — `TOUCH`, `KEYS`, `PROVIDES_FRAMES`, `PROVIDES_PIXELS`. The core forwards input
  only when the surface declares it can handle it.
- `attach(context: SurfaceContext, spec: VideoSpec): FrameSource?` — called once per session with
  the negotiated frame size/density and a read-only view of session state. Return a `FrameSource`
  only when `PROVIDES_FRAMES` is declared.
- `pixelLeaseProvider(): PixelLeaseProvider?` — a pixel-mode renderer supplies the Surface the core
  lends to hosted car apps; the default null keeps the placeholder headless.
- `detach()` — called when the session ends; release everything here.
- `onFocus(projected: Boolean)` — the car took its screen back, or handed it over again.
- `onTouch(action, actionIndex, points)` / `onRotate(delta)` — head-unit touch and knob input in
  frame coordinates. `onKey(keyCode, down, longPress): Boolean` returns true to consume the key and
  stop core handling (trusted surfaces only); false preserves it. Callbacks may arrive off the main
  thread; a UI implementation must dispatch to its own main thread. `keyMap(): KeyMap?` optionally
  declares per-key routing: `CONSUME` lets a trusted renderer suppress core handling, `CORE` keeps a
  key away from the renderer, and unbound keys keep the default rule.

`SurfaceContext` exposes read-only `StateFlow`s for connection phase, frame geometry, crop insets,
day/night, decoded vehicle data and the matched vehicle profile. Nothing can be pushed back into
the protocol through it.

## Frames

The session always owns the H.264 byte stream sent to the car. By default it uses
`PlaceholderFrameSource`, which generates colour bars. A surface that declares `PROVIDES_FRAMES`
returns its own `FrameSource` from `attach`; the session starts it, routes codec config and encoded
frames to the AAP media channel, and stops it on detach. The frames themselves still travel over
the protocol's `FrameOutput` — a surface never writes to the car transport directly.

## Registering a surface

In the phone app's composition root (today `GearslipActivity`), before a session starts:

```kotlin
HeadunitSurfaces.install({ context -> MyHeadunitSurface(context.applicationContext) }, SurfaceTrust.TRUSTED)
```

The factory is invoked for each session, so a surface instance never outlives the car connection.
`installSurface(surface, trust)` installs a pre-built instance; `clear()` restores the headless mode.
`select(context)` returns a `SurfaceSelection` with the surface, generation and trust captured
together. No reflection or service loading is involved: a surface is a compile-time dependency plus
one line of wiring.

> **Current status:** `GearslipActivity` installs `WebSurface` at `onCreate` only when nothing is
> registered, through `installSurfaceIfAbsent(surface, trust)`; an existing factory or instance wins
> and the generation is untouched. Selection goes through the fail-closed `selectSurface()` wrapper,
> which calls `select(this)`. The page is a compile-time dependency, loaded from bundled assets and
> version-checked by `WebUiContract`; it observes `SurfaceContext.snapshot` and submits commands via
> `commandSink`. It declares no frame capability, so the car still sees the placeholder.

## Known gaps

This contract is a first step, not a complete plug-in system. `SurfaceContract` refuses mismatched
versions, additional surfaces share one pinned generation, `HeadunitSurfaces.generation()` detects
a swap and `SurfaceGuard` isolates plug-in callbacks. `SurfaceContext.snapshot` now exposes
hosted-app templates, alerts, toasts, media and calls. `PROVIDES_PIXELS` and `PixelLeaseProvider`
let a trusted renderer lend a Surface to `attachSurface()`, and `SurfaceFrameSource` can encode a
renderer's pixels for the car; device pacing validation is still a release gate. See
[PLUGIN_MIGRATION.md](PLUGIN_MIGRATION.md) for the findings and the plan.

## Rules

- `surface/` is the only package the session uses for UI concerns; core files must not import
  `androidx.compose`, Android `View`s, or a concrete UI package.
- A surface must not open its own car connection or send protocol messages. It renders state and
  forwards input; the session remains the single owner of the transport.
- Pure-JVM tests for source selection and input routing live under
  `gearslip/src/test/.../surface/` and must not need Android stubs.
