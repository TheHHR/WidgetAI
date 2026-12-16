# WidgetAI roadmap

## Phase 1 — Foundation

- [x] Android Studio project, native Compose navigation, Material 3 Expressive light/dark appearance.
- [x] Local library and API settings with encrypted secrets.
- [ ] Device smoke test: save/reopen/duplicate/delete, restart persistence, theme, provider settings, TalkBack.
- [ ] General settings: localized language support, data management, export/import.

## Phase 2 — Renderer

- [x] Versioned, bounded V1 JSON validation and native Canvas preview for absolute-positioned text and rectangles.
- [ ] Expand to a recursive component tree, responsive variants, reusable nodes, stacks, grids, and alignment.
- [x] Ovals and two-color linear fills for shape layers in preview and launcher.
- [ ] Add radial gradients, shadows, transparency, typography, asset constraints, and isolated data/action bindings.
- [ ] Golden-image and accessibility tests across aspect ratios and densities.

## Phase 3 — AI

- [x] First Chat Completions client: V1 structured output, bounded validation/correction, optional token usage, generate and refine before saving.
- [ ] Streaming, advanced generation controls, broader provider compatibility testing.
- [ ] Device smoke test with a real provider: configure, generate, refine, save, reopen, pin. Verify offline, timeout, rejection, and cancellation UX.
- [ ] Local version history, undo/redo, and regeneration; protect credentials in every path.

## Phase 4 — Launcher widgets

- [x] Initial `AppWidgetProvider` and `RemoteViews` Canvas rendering from the Android widget picker.
- [ ] Verify launcher picker, placement, resizing, and multi-instance behavior on real devices.
- [ ] Render bounded bitmap for complex visuals, use native controls and allowlisted `PendingIntent` targets for interactions.
- [ ] Resize, remove, edit, update, and test multiple instances on API 26+ and different launchers.

## Phase 5 — Data and polish

- [x] Native live clock and allowlisted media controls without polling or notification access.
- [x] Optional media-session access for locally published album art, artist and title.
- [ ] Device matrix: enable/revoke notification access during playback; verify cover, resize, player handoff and denied fallback across launchers. Add battery, date, weather and online connectors with offline cache.
- [ ] Coil asset loading and bounded caching, fonts, charts, supported controls, and generated artwork.
- [x] Persistent release signing and stable-update checks in CI.
- [ ] Export/import without secrets; app localization and device tests.
