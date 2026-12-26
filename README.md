# WidgetAI

Describe any Android home-screen widget and get one that works. Your AI provider writes a small program; WidgetAI tries it at every size, sends problems back to be fixed, and runs it on your home screen: tappable, scrolling, live, and able to use the phone when you allow it. Seven working widgets are included, no provider needed.

[Project site](https://thehhr.github.io/WidgetAI/) · [APK releases](https://github.com/TheHHR/WidgetAI/releases) · [GitHub Actions](https://github.com/TheHHR/WidgetAI/actions)

## Install and update

1. Download the signed APK from [the latest stable release](https://github.com/TheHHR/WidgetAI/releases/latest). Android 8.0 or later. Install future stable APKs over this one. **Moving from a debug alpha?** Open each draft in the editor and copy the JSON somewhere safe before uninstalling. Android will reject an in-place update signed by another certificate. Uninstall removes all local settings, drafts and placed widgets; recreate them after installing stable.
2. For AI generation, open API settings. Save your provider’s HTTPS base URL (e.g. `https://your-gateway.example/v1`), model ID and credentials. Return to Library, tap the AI Studio floating button, and ask for any widget: what it shows, what a tap does, how it looks. Try “A habit tracker for reading with a streak, a big check button and the last 7 days.” The preview is live, so tap it before you save. To stay offline, open one of the included widgets instead.
3. Library is the only main page. Open Settings from its header. No swipe tabs or bottom navigation.
4. Use **Add to home screen** in Library. Or long-press the home screen, open **Widgets**, drag in **WidgetAI → Any widget** and choose one. A placed widget keeps its own copy and data; editing the library does not change it. To swap in a newer version, long-press the widget and tap its edit button (this starts its data over).
5. Optionally configure an OpenAI-compatible HTTPS endpoint and run **Test connection**. The test sends credentials, but no widget code or design notes. Not every gateway exposes a model-list endpoint.

### Provider timeout troubleshooting

Generation and connection tests previously defaulted to just 15 seconds. In **v0.2.0-alpha.2**, API settings default to **120 seconds** per request and accept **5–600 seconds**. The old saved default of 15 is treated as 120; other valid custom limits stay unchanged. To keep 15 explicitly, save it again after updating. If a model is slow, try 180 seconds and save before generating. A successful model-list test proves reachability, not that the model can finish a generation request. If the provider itself returns a gateway timeout, increasing the app limit cannot extend the gateway’s deadline. A timed-out generation is not automatically repeated.

## Source and CI

Open the repository root in Android Studio with JDK 17 and Android SDK 36 for code navigation. The Gradle 8.13 wrapper pins the distribution checksum. APK builds run on GitHub-hosted runners, not on the development device. CI runs unit tests and lint. Stable version tags build the release variant with a persistent signing key. CI verifies the APK signer, application ID, non-debuggable flag and version, and compares signer and versionCode with the previous stable APK before publishing. Release certificate SHA-256: `e2be70cc2f95f4810299f0dac5277fa2a52af5c3eddad1fcfe4f38e992737f77`. GitHub Pages deploys `site/` from `main`.

## Architecture

- `ui`: Compose Material 3 Expressive screens, navigation, and editor.
- Application-owned dependency container and lifecycle-scoped ViewModel: state and actions; UI does not manage storage or networking directly.
- `data`: Room widget drafts, Preferences DataStore, Android Keystore credential protection, Retrofit connection testing.
- `assets/widget-runtime.js` and `runtime`: each widget is a `widget({state, load, actions, render})` program. It runs in a fresh QuickJS sandbox with time and memory limits; `DeviceHost` is its only way out. `WidgetCheck` tries new widgets with made-up device data and real GET requests.
- `renderer`: turns the component tree into Android views. The home screen gets a picture plus native tap areas, a scrolling list and ticking clocks. Text contrast is corrected and layouts tighten themselves when they do not fit.
- `launcher`: placed widgets, taps, typing, inexact refresh alarms.

See the [roadmap](TODO.md).

## Widget guide

[widget-guide.md](app/src/main/assets/widget-guide.md) is the complete reference and design guide, and the exact system prompt the app sends (with three of the [included widgets](app/src/main/assets/starters) as examples). It is written so that small models follow it. You can also paste it into any other AI and put the code it writes into **More → Edit code**.

Unit tests run every included widget through the real engine. `./gradlew :app:connectedDebugAndroidTest` also checks their layout at every size on a device.

## Access and privacy

No accounts or analytics. Widgets, their data and settings stay on the device; app backup is disabled and provider secrets are encrypted.

- **A widget gets only what it lists** in `access`, and only after Android's own permission is granted. The preview shows the list. Until you allow it, previews use made-up data. Android grants permissions to the app as a whole, so once allowed, another widget that lists the same access gets it too.
- **Changing or sending anything needs a tap**: texts, calls, calendar entries, flashlight, and web requests other than GET are refused while a widget refreshes on its own.
- **Any widget can use the internet**, including plain HTTP for devices on your home network. One that reads your calendar could therefore send it somewhere. Read the code of widgets you did not ask for.
- **Your AI provider receives** your request, the widget's code when refining, and what went wrong when the app tried it, including the start of the last web reply. Creating a widget can take up to four requests. Widgets that use `ai()` send it what their code says, at most 50 times a day in total. Providers may keep requests and charge for them.
- Notification access lets widgets read current notifications and playback. They are not stored unless a widget's own code saves them.

## Limits

Android widgets cannot animate, take drags or hold a text field, so typing opens a small dialog. Refresh is inexact (every 5 minutes at most, usually later while the phone sleeps). Background location needs “Allow all the time”. Designs from versions before 0.5 still open and draw.
