# WidgetAI

Native Android widget design studio. Describe a static design, preview the generated Canvas composition, refine it, then save and pin it to your launcher. Or use the local sample editor without connecting a provider.

[Project site](https://thehhr.github.io/WidgetAI/) · [APK releases](https://github.com/TheHHR/WidgetAI/releases) · [GitHub Actions](https://github.com/TheHHR/WidgetAI/actions)

## Try the alpha

1. Download `WidgetAI-preview-debug.apk` from an alpha release and install it on Android 8.0 or later. GitHub CI signs it with a debug key. The key may change between runs; Android may require removing an older alpha before installing another, which deletes local drafts.
2. For AI generation, open API settings. Save your provider’s HTTPS base URL (e.g. `https://your-gateway.example/v1`), model ID and credentials. Return to Library, tap the AI Studio floating button, and describe a static composition. Try “A deep blue luggage tag with three dots and the words Night Train.” Generate, review the preview, then refine or save. To stay offline, use the sample editor instead.
3. Library is the only main page. Open Settings from its header. No swipe tabs or bottom navigation.
4. Starting with alpha.2, long-press an empty spot on your home screen, open **Widgets**, find **WidgetAI → Canvas**, and drag it into place. Use **Add to home screen** in Library to pin a saved design on supported launchers. Placed designs are independent snapshots; editing a saved draft does not change an existing widget.
5. Optionally configure an OpenAI-compatible HTTPS endpoint and run **Test connection**. The test sends credentials, but no widget JSON or design notes. Not every gateway exposes a model-list endpoint.

### Provider timeout troubleshooting

Generation and connection tests previously defaulted to just 15 seconds. In **v0.2.0-alpha.2**, API settings default to **120 seconds** per request and accept **5–600 seconds**. The old saved default of 15 is treated as 120; other valid custom limits stay unchanged. To keep 15 explicitly, save it again after updating. If a model is slow, try 180 seconds and save before generating. A successful model-list test proves reachability, not that the model can finish a generation request. If the provider itself returns a gateway timeout, increasing the app limit cannot extend the gateway’s deadline. A timed-out generation is not automatically repeated.

## Source and CI

Open the repository root in Android Studio with JDK 17 and Android SDK 36 for code navigation. The Gradle 8.13 wrapper pins the distribution checksum. APK builds run on GitHub-hosted runners, not on the development device. CI runs `testDebugUnitTest lintDebug assembleDebug`; pushes of version tags publish the validated debug APK as a GitHub prerelease. GitHub Pages deploys `site/` from `main`.

## Architecture

- `ui`: Compose Material 3 Expressive screens, navigation, and editor.
- Application-owned dependency container and lifecycle-scoped ViewModel: state and actions; UI does not manage storage or networking directly.
- `data`: Room widget drafts, Preferences DataStore, Android Keystore credential protection, Retrofit connection testing.
- `spec` and renderer: typed versioned definitions, bounded validation, native Canvas drawing. See the [V1 JSON schema](docs/widget-v1.schema.json) and [roadmap](TODO.md). The runtime parser also enforces canvas bounds, nesting and input limits.

## Privacy and current limits

No mandatory accounts or analytics. Drafts are stored locally. Generation sends the instructions you submit and, for refinement, the current design JSON to the HTTPS provider you configured. Providers may retain requests and charge for retries. WidgetAI does not send your entire library. Provider secrets are encrypted locally; app backup is disabled. Do not put secrets in notes, widget JSON, model IDs, or endpoint paths. No AI output is executed as code.

V1 renders layered rectangles, ovals, and single-line text. Shape fills support two-color linear gradients; existing solid-color designs still work. Paste [Night orbit](docs/examples/orbit.json) into the sample editor and refresh the preview to try it without a provider. The launcher widget is static; there are no live data sources, remote assets, or import/export yet. Requests for clocks, weather, and similar designs can only produce static illustrations, not functioning data bindings. Live widgets need launcher-specific sizing and update testing; background jobs cannot guarantee exact-minute refreshes, and a Canvas bitmap alone supplies no interactive regions or accessibility nodes to a launcher.
