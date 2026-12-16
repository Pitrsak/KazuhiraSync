# Kazuhira Sync
### Tactical AI Nutrition Tracker // iDroid OS

[![Android CI](https://github.com/Pitrsak/KazuhiraSync/actions/workflows/android.yml/badge.svg)](https://github.com/Pitrsak/KazuhiraSync/actions/workflows/android.yml)
[![Platform](https://img.shields.io/badge/Platform-Android%209.0%2B%20(API%2028%2B)-blue.svg)](https://android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-1.9.0-purple.svg)](https://kotlinlang.org)
[![Health Connect](https://img.shields.io/badge/Health%20Connect-Integrated-brightgreen.svg)](https://developer.android.com/health-and-fitness/guides/health-connect)

> *"Kaz... I'm already a nutritionist."*

**Kazuhira Sync** is a client-side Android application modeled after the iconic **iDroid** interface from *Metal Gear Solid V: The Phantom Pain*. It uses multimodal Vision AI APIs (Google Gemini and OpenRouter) to evaluate food images and automatically log macronutrients and calories into **Android Health Connect** and **Samsung Health**.

There is no intermediate backend, proxy server, or account registration required. All API calls are made directly from your device to the configured AI provider using your personal API key, and your meal logs are stored locally on your device.

---

## Key Features

### Authentic MGSV iDroid Holographic Interface
- **Optical Background Feed:** Runs CameraX continuously behind the holographic UI, providing the appearance of an augmented-reality projection over your surroundings.
- **Hardware-Accelerated HUD Shader:**
  - Camera feed colour-graded into the iDroid teal projection (Android 12+), with a lighter wash fallback on older devices
  - Projector light band, procedural scanlines and CRT grain
  - Darkened header / footer zones and vignette calibrated for legibility over food plates
- **Three real tabs, like the in-game iDroid:**
  - **SCAN:** today's calories and macros above a clear viewfinder; the reticle locks onto the plate.
  - **LOG:** rations grouped by day. Tap one and it turns into the white selection bar and opens in place, showing each macro's share of the calories, Kaz's notes and its Health Connect state.
  - **CONFIG:** provider, model, API key, the last scan's speed, Health Connect and Samsung Health, as an options list that opens each choice underneath its row.
- **Prompt bar:** the iDroid's button-prompt strip, but every prompt is a real action for what is on screen (Capture, Import photo, Edit, Log again, Delete, Sync, Save changes).
- **Colour with a meaning:** white and pale aqua over teal; orange only appears when something needs you (a ration not in Health Connect yet, a missing API key).
- **HUD Motion, calm and projector-like:** on launch and on every tab switch a soft light edge sweeps down the panel and draws it in, the way the iDroid projects a new page. Opened rations and options, freshly logged rations and the tab highlight fade in briefly; nothing blinks. An interference line keeps buzzing up the projection, status messages type themselves out, the calorie readout rolls to its new value, and a scan line sweeps the feed while Kaz analyses a meal. Light haptics on capture, tabs and delete. Everything follows the system animation setting.
- **Rounded to fit the phone:** corners soften by rank (windows, panels, controls, tags). On Android 12 and newer the prompt bar's outer bottom corners take the screen's own corner radius, so they run parallel to the bezel on any phone.
- **Gyroscope Parallax Reactivity:** the whole HUD tilts with the phone over the fixed camera feed, creating depth perspective.
- **MGSV Typography:** mixed-case Rajdhani labels with Share Tech Mono numerals, as in the in-game iDroid.

### Multimodal Vision AI Providers
- **Google Gemini (Direct):** Google AI Studio with `gemini-4-hydrogen` (default, most accurate), `gemini-3.5-flash-lite` (fastest), `gemini-3.8-flash`, or any custom model ID. Thinking is kept at the lowest level each model accepts, images are sent at 768 px (one Gemini tile), and if the chosen model errors, is rate limited or times out, the scan falls back to Flash-Lite, then 3.8 Flash. CONFIG shows how long the last scan took and which model answered.
- **OpenRouter Support:** the same Gemini models through OpenRouter (`google/gemini-4-hydrogen` and so on), or any other vision model ID.
- **Not supported:** Gemini Decision models (e.g. `gemini-decision-2`). They only score answers supplied in advance, so they cannot name a meal or estimate its macros.
- **Bring Your Own Key:** API keys are stored solely in Android private app preferences (`SharedPreferences`), encrypted by OS-level sandbox boundaries.

### Nutrition Tracking Workflow
1. **Target Acquisition:** On the **SCAN** tab, point the camera at a meal and tap **Capture**, or tap **Import photo** to pick one from the gallery. You can also share a photo to Kazuhira Sync from any app.
2. **AI Estimation:** The vision model analyzes portion sizes, identifies ingredients, and estimates total calories (kcal), protein (g), carbohydrates (g), and fat (g).
3. **Intel Verification:** An inspection dialog allows manual review and adjustments before saving:
   - Meal name, calories, and macros, plus a **portion multiplier** (×0.25–×3) that scales everything at once.
   - **Mission time** and **meal type** (breakfast / lunch / dinner / snack), inferred from the time and editable, for logging meals after the fact.
   - **Brief Kaz:** add context the camera can't see (e.g. "2 portions, fried in butter") and re-scan for a better estimate. The model also reports its confidence.
4. **Health Connect Sync:** Saves the entry to local history and commits a `NutritionRecord` to **Android Health Connect**, where Samsung Health and other apps pick it up.

### Ration Log
- Grouped by day with daily calorie totals.
- Tap a ration to open it, then use the prompt bar to **Edit**, **Log again** (no AI call) or **Delete** it (tap twice to confirm). Edits and deletions are mirrored to Health Connect.
- Rations that could not reach Health Connect (offline, no permission) say **not in Health Connect yet** and are retried automatically, or with the **Sync** prompt.

---

## Configuration

1. Launch **Kazuhira Sync**.
2. Open the **CONFIG** tab.
3. Tap **AI provider** and choose one:
   - **Google Gemini (Direct):** Generate an API key at [Google AI Studio](https://aistudio.google.com/app/apikey).
   - **OpenRouter:** Generate an API key at [OpenRouter](https://openrouter.ai/keys).
4. Tap **API key** and paste your key, then tap **Model** to pick a preset or enter a custom model ID.
5. Tap **Save changes** in the prompt bar.

---

## Samsung Health

Kazuhira Sync reaches Samsung Health through **Health Connect**: it writes rations there, and Samsung Health reads them.

1. Log a ration in Kazuhira Sync and grant **Health Connect** write access for Nutrition when prompted (or via **CONFIG › Health Connect**).
2. In **Samsung Health**, open **Settings › Health Connect** and allow Samsung Health to **read Nutrition**.
3. Rations appear in the Samsung Health food diary under the matching meal (breakfast, lunch, dinner, snacks) after its next sync, which is usually when Samsung Health is opened.

Rations logged before v2.2.0 were written without a stable record ID, so editing or deleting them in Kazuhira Sync only changes the local log.

---

## Download and Installation

### Pre-built APK Releases
1. Go to [Releases](https://github.com/Pitrsak/KazuhiraSync/releases/latest) on your Android device.
2. Download `KazuhiraSync.apk` from the latest release assets.
3. Open the downloaded file to install or update (enable "Install unknown apps" in system settings if prompted).
4. Launch the application and grant the requested Camera and Health Connect permissions.

---

## Building from Source

To build the APK locally:

1. Clone the repository:
   ```bash
   git clone https://github.com/Pitrsak/KazuhiraSync.git
   cd KazuhiraSync
   ```
2. Build the release APK using Gradle:
   ```bash
   ./gradlew assembleRelease
   ```
3. The resulting APK will be located at:
   ```
   app/build/outputs/apk/release/app-release.apk
   ```

---

## Permissions and Privacy

Kazuhira Sync requests the following permissions:
- `android.permission.CAMERA`: Renders the live optical background feed and captures photos for analysis.
- `android.permission.health.WRITE_NUTRITION`: Writes, updates, and deletes the meal records this app created in Android Health Connect.
- `android.permission.INTERNET`: Sends meal images directly to your chosen AI provider (Google Gemini or OpenRouter).

No analytics, ads, tracking libraries, or intermediary servers are included. Communications happen exclusively between your device and the AI endpoints you explicitly configure.

---

## License

Distributed under the MIT License. See `LICENSE` for details.
Aesthetic references and HUD styling are inspired by Konami's *Metal Gear Solid V: The Phantom Pain*.
