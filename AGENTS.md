# AGENTS.md

Guidance for AI coding agents working in the **GPSTest** Android repository.

## Project Overview

GPSTest is an open-source Android GNSS (GPS, GLONASS, QZSS, BeiDou, Galileo, IRNSS/NavIC, SBAS) testing app licensed under Apache 2.0.

### Gradle Modules

- **`:GPSTest`** — Main phone/tablet application (`minSdk 24`, `compileSdk`/`targetSdk 37`). Contains `MainActivity`, `ForegroundOnlyLocationService`, Compose screens (`ui/status/`), XML/View screens (`ui/sky/`, `ui/share/`, `Preferences`), file loggers (`io/`), and flavor-specific implementations.
- **`:library`** — Shared Android library (`com.android.gpstest.library`, `minSdk 24`, `compileSdk`/`targetSdk 37`). Houses GNSS data managers (`data/Shared*Manager`), repositories (`LocationRepository`, `OsnmaRepository`), `SignalInfoViewModel`, Hilt `DataModule`, Galileo OSNMA engine (`osnma/`), models, utilities, and shared resources/strings.
- **`:wear`** — Wear OS companion app (`com.android.gpstest.wear`, `minSdk 25`, `compileSdk`/`targetSdk 37`) using Wear Compose.

### Product Flavors (`:GPSTest`)

`:GPSTest` defines a `"map"` flavor dimension with two flavors that **must remain in parity**:

| Flavor | Application ID | Distribution | Map / Services |
| :--- | :--- | :--- | :--- |
| `google` | `com.android.gpstest` | Google Play | Google Play Services Maps & TrustedTime API |
| `osmdroid` | `com.android.gpstest.osmdroid` | F-Droid (FOSS) | OSMDroid; **zero** Google Play Services / proprietary dependencies |

- Flavor-specific code lives in `GPSTest/src/google/` and `GPSTest/src/osmdroid/` (e.g., `MapFragment`, `MapUtils`, `BuildUtils`, `OsnmaTimeSources`).
- **FOSS rule**: Never add Google Play Services or other proprietary dependencies to `:library` or the `:GPSTest` `osmdroid` flavor. In `:GPSTest`, scope GMS dependencies strictly to `googleImplementation` and `GPSTest/src/google/`, and provide a matching `osmdroid` implementation whenever a flavor-specific API is added or changed. The `:wear` module has no product flavors and may use Wear-specific GMS dependencies (such as `play-services-wearable`).

## Build, Lint, and Test Commands

Requires **JDK 17** (matching `compileOptions` and CI) and Android SDK with API 37. Always verify **both** `google` and `osmdroid` flavors when modifying `:GPSTest` or `:library`.

```bash
# Build all debug APKs (GPSTest google + osmdroid, wear)
./gradlew assembleDebug

# Run lint and all JVM unit tests across all modules/flavors (matches CI)
./gradlew check

# Targeted JVM unit tests
./gradlew :library:testDebugUnitTest
./gradlew :GPSTest:testGoogleDebugUnitTest :GPSTest:testOsmdroidDebugUnitTest

# Install debug build on a connected device/emulator
./gradlew installGoogleDebug
./gradlew installOsmdroidDebug

# Run instrumented tests (requires connected device/emulator)
./gradlew connectedGoogleDebugAndroidTest
./gradlew connectedOsmdroidDebugAndroidTest
```

## Architecture & Tech Stack Conventions

- **Languages (Kotlin-first)**: Mixed Kotlin (`2.1.0`) and legacy Java (JVM 17). The app is **Kotlin-first** going forward—write all new code in idiomatic Kotlin. Keep edits to existing Java files consistent with surrounding style, and perform any Java-to-Kotlin refactors in **small, easily reviewable pull requests** (ideally separate from unrelated feature or bug-fix changes).
- **UI Toolkit (Hybrid)**:
  - Jetpack Compose **Material 2** (`androidx.compose.material`, *not* Material 3) is used for phone screens (`StatusScreen`, `LocationCard`, `OsnmaCard`).
  - Wear OS (`:wear`) uses **Wear Compose Material** (`androidx.wear.compose.material` and the Wear `MaterialTheme` via `GpstestTheme`), not the phone Material theme.
  - Do not introduce Material 3 (or Wear Material 3) dependencies/APIs unless explicitly requested.
  - XML layouts + ViewBinding/DataBinding + custom Views (`GpsSkyView`) are used for `MainActivity`, `NavigationDrawerFragment`, `SkyFragment`, `MapFragment`, `Preferences`, and share dialogs.
- **Themes**: Chosen in Settings (light, dark, black, night, or like the phone). Use `ThemeUtils.current()` (`ColorTheme`: `isDark`, `isBlack`) and Compose `AppTheme { }`, not `isSystemInDarkTheme()` directly. Compose cards use `ui.components.Card`, which draws an outline in the black theme; toolbars use the attributes `appBarColor` and `appPopupOverlay`. The night theme is the black theme under a red filter (`NightFilter`); Google Maps has a style per theme (`MapStyles`), as the filter doesn't reach it if it draws on a surface of its own. Verify UI changes in **both Light and Dark themes**, and in Black if you set colors yourself. When changing theme/dialog XML styles, run `DarkThemeDialogStyleTest` in `:library`.
- **Dependency Injection**: Hilt (`@HiltAndroidApp`, `@AndroidEntryPoint`, `DataModule` in `:library`) using KSP.
- **State & Concurrency**: Kotlin Coroutines & `Flow`/`callbackFlow` in `:library`'s `Shared*Manager` classes, surfaced through `LocationRepository`, `OsnmaRepository`, and `SignalInfoViewModel` (`LiveData` / `StateFlow`).
- **Resources & Translations**:
  - Put new translatable UI strings in `library/src/main/res/values/strings.xml` (and `arrays.xml`). Translations are managed via Transifex (`transifex.yml`); do **not** manually edit `library/src/main/res/values-<lang>/` files unless specifically asked.
  - Put non-translatable strings (preference keys, technical identifiers, GNSS codes) in `library/src/main/res/values/do_not_translate.xml`.
- **Code Style & Licensing**:
  - Follow AOSP code style (`AndroidStyle.xml` in repo root).
  - Include the Apache License 2.0 header in newly created source files.
- **Versioning**: `versionCode` in `GPSTest/build.gradle` uses `<minSdk><3-digit build number>` (e.g., `24101`). F-Droid release notes live in `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`.

## Testing Guidelines

- Add or update unit tests for bug fixes and new logic:
  - `:library` JVM tests (`library/src/test/`) cover Galileo OSNMA crypto/engine/replay logs (`library/src/test/resources/osnma/`) and theme/style checks (`DarkThemeDialogStyleTest`).
  - `:GPSTest` JVM tests (`GPSTest/src/test/`) cover utilities (`DateTimeUtils`, `IOUtils`, `MathUtil`, `NmeaUtils`, `UIUtils`).
  - `:GPSTest` instrumented tests (`GPSTest/src/androidTest/`) cover Android-dependent utilities and `SignalInfoViewModel`.
- Run `./gradlew check` and `./gradlew assembleDebug` before finishing any code change.

## Pull Request & UI Change Requirements

1. **Before and After Screenshots (Required for UI Changes)**:
   - **All changes that impact the UI MUST include before and after screenshots in the pull request description.**
   - Capture both **Light and Dark themes** whenever styling, colors, contrast, or layouts change.
   - If the change affects flavor-specific UI (e.g., `MapFragment` or OSNMA time source messaging), include screenshots for both `google` and `osmdroid` flavors; if it affects `:wear`, include Wear OS screenshots.
   - Present before/after screenshots clearly (e.g., in a side-by-side Markdown table) so reviewers can quickly inspect visual regressions.
2. **PR Description & Hygiene** (see `.github/CONTRIBUTING.md` and `.github/PULL_REQUEST_TEMPLATE.md`):
   - Explain the motivation for the change and the approach taken, and link any related GitHub issues.
   - Keep PRs focused on a single issue or feature.
   - Complete the PR template checklist (Apache v2.0 license acknowledgment, `AndroidStyle.xml` formatting, and before/after screenshots for UI changes).
   - Ensure all automated checks pass and squash commits cleanly if requested before merge.

## Domain Reference Docs

Consult these repository docs before modifying their respective subsystems:

- `OSNMA.md` — Galileo OSNMA navigation message authentication design and test vectors
- `LOGGING.md` / `LOGGING-v3.md` — CSV/JSON GNSS file logging formats
- `ACCURACY.md` — Ground-truth location accuracy benchmarking
- `BUILD.MD` — Local/release signing setup and Gradle build details
- `TRANSLATIONS.md` — Transifex localization workflow
- `.github/CONTRIBUTING.md` — Full contributor and PR guidelines
