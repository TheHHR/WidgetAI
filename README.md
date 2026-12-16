# WidgetAI

Native Android widget design studio. Describe → Generate → Preview → Customize → Add to Home Screen is the product goal. This alpha covers the local editor, Canvas renderer, and a first launcher widget. AI generation is not available yet.

[Project site](https://thehhr.github.io/WidgetAI/) · [APK releases](https://github.com/TheHHR/WidgetAI/releases) · [GitHub Actions](https://github.com/TheHHR/WidgetAI/actions)

## Try the alpha

1. Download `WidgetAI-preview-debug.apk` from an alpha release and install it on Android 8.0 or later. GitHub CI signs it with a debug key. The key may change between runs; Android may require removing an older alpha before installing another, which deletes local drafts.
2. Open the sample editor, change its name or JSON, refresh the preview, and save. Use Library to reopen, duplicate, or delete it.
3. Swipe left or right on a main page to switch between Home, Library, and Settings. Bottom tab buttons still work.
4. Starting with alpha.2, long-press an empty spot on your home screen, open **Widgets**, find **WidgetAI → Canvas**, and drag it into place. Use **Add to home screen** in Library to pin a saved design on supported launchers. Placed designs are independent snapshots; editing a saved draft does not change an existing widget.
5. Optionally configure an OpenAI-compatible HTTPS endpoint and run **Test connection**. The test sends credentials, but no widget JSON or design notes. Not every gateway exposes a model-list endpoint.

## Source and CI

Open the repository root in Android Studio with JDK 17 and Android SDK 36 for code navigation. The Gradle 8.13 wrapper pins the distribution checksum. APK builds run on GitHub-hosted runners, not on the development device. CI runs `testDebugUnitTest lintDebug assembleDebug`; pushes of version tags publish the validated debug APK as a GitHub prerelease. GitHub Pages deploys `site/` from `main`.

## Architecture

- `ui`: Compose Material 3 Expressive screens, navigation, and editor.
- Application-owned dependency container and lifecycle-scoped ViewModel: state and actions; UI does not manage storage or networking directly.
- `data`: Room widget drafts, Preferences DataStore, Android Keystore credential protection, Retrofit connection testing.
- `spec` and renderer: typed versioned definitions, bounded validation, native Canvas drawing. See the [V1 JSON schema](docs/widget-v1.schema.json) and [roadmap](TODO.md). The runtime parser also enforces canvas bounds, nesting and input limits.

## Privacy and current limits

No accounts or analytics. Drafts and preferences stay on this device. Provider secrets are encrypted locally; app backup is disabled. The connection test is opt-in and contacts only the configured endpoint. Do not put secrets in notes, widget JSON, model IDs, or endpoint paths. No AI text is executed as code.

V1 renders layered rectangles and single-line text. The launcher widget is static; there are no live data sources, AI generation, remote assets, or import/export yet. Live widgets need launcher-specific sizing and update testing; background jobs cannot guarantee exact-minute refreshes, and a Canvas bitmap alone supplies no interactive regions or accessibility nodes to a launcher.
