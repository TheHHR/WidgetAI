# WidgetAI roadmap

## Phase 1 — Foundation

- [x] Android Studio project, native Compose navigation, Material 3 Expressive light/dark appearance.
- [x] Local library and API settings with encrypted secrets.
- [ ] Device smoke test: save/reopen/duplicate/delete, restart persistence, theme, provider settings, TalkBack.
- [ ] General settings: localized language support, data management, export/import.

## Phase 2 — Renderer

- [x] Versioned, bounded V1 JSON validation and native Canvas preview for absolute-positioned text and rectangles.
- [ ] Expand to a recursive component tree, responsive variants, reusable nodes, stacks, grids, and alignment.
- [ ] Add gradients, shadows, transparency, typography, asset constraints, and isolated data/action bindings.
- [ ] Golden-image and accessibility tests across aspect ratios and densities.

## Phase 3 — AI

- [ ] OpenAI-compatible Chat Completions; provider capability negotiation, structured output, bounded correction/retry, streaming, token usage.
- [ ] Initial prompts, generation, variations, conversational edits that preserve unrelated fields.
- [ ] Local version history, undo/redo, and regeneration; protect credentials in every path.

## Phase 4 — Launcher widgets

- [x] Initial `AppWidgetProvider` and `RemoteViews` Canvas rendering from the Android widget picker.
- [ ] Verify launcher picker, placement, resizing, and multi-instance behavior on real devices.
- [ ] Render bounded bitmap for complex visuals, use native controls and allowlisted `PendingIntent` targets for interactions.
- [ ] Resize, remove, edit, update, and test multiple instances on API 26+ and different launchers.

## Phase 5 — Data and polish

- [ ] Time/date, battery, static data, weather and online connectors with offline cache and WorkManager.
- [ ] Coil asset loading and bounded caching, fonts, charts, supported controls, and generated artwork.
- [ ] Export/import without secrets; app localization, device tests, and release signing.
