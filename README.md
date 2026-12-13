# Reflectia

> *A thought-taking and philosophical self-reflection Android app designed to cultivate self-awareness, introspection, and personal growth.*

<p align="center">
  <img src="public/assets/aistudio/10313329_14_e0446558.png" alt="Reflectia App Snapshot" width="820" />
</p>

---

## Overview

**Reflectia** offers a quiet, minimalist space to capture daily thoughts, emotions, and experiences—then examine them through timeless philosophical traditions. Rooted in **ancient Greek philosophy** (Stoicism, Socratic inquiry, Aristotelian virtue ethics), **existentialism**, **phenomenology**, **critical thinking**, **mindfulness**, and **humanistic psychology**, Reflectia pairs distraction-free editorial journaling with AI-guided reflection and optional anonymous community connection.

---

## Features

- **Thought Capture & Editorial Notebook**
  - Distraction-free writing canvas with custom topic tags (`# mind`, `# work`, `# home`, `# purpose`, `# heart`) and optional emotional tone markers.
  - Numbered editorial feed (`01 /`, `02 /`, ...) with tag filtering and live search across headlines, reflections, and philosophical lenses.
- **Gemini Philosophical Analysis & Socratic Dialogue**
  - Powered by **Firebase AI Logic** (`gemini-4-hydrogen` with automatic failover to `gemini-3.5-flash-lite`), each reflection can be analyzed into structured insights:
    - Guiding **philosophical tradition**
    - Compassionate narrative **insight**
    - Open-ended **Socratic inquiry** prompt
    - Actionable **mindful practice**
    - Tailored **further reading** suggestions
  - Multi-turn **Socratic dialogue** on any thought to explore deeper questions interactively.
- **Personalized Growth Plans**
  - Synthesizes patterns across your recent thoughts into a focused growth theme, narrative synthesis, interactive daily/weekly practice checklist, and curated philosophical resources.
- **Optional Anonymous Commons**
  - Thoughts remain strictly private by default. When you explicitly choose to share anonymously, Reflectia publishes under your customizable philosophical alias (e.g., *Quiet Observer*) with zero personal identifiers, allowing community members to resonate and exchange thoughtful reflections.
- **Adaptive Obsidian & Alabaster Design**
  - Deep obsidian dark editorial theme (with optional light alabaster mode), bundled **Plus Jakarta Sans** and **Newsreader** typography, edge-to-edge layout, and responsive `NavigationBar` / `NavigationRail` support for phones, foldables, and tablets.

---

## Tech Stack

| Layer | Technology |
| :--- | :--- |
| **Language & UI** | Kotlin, Jetpack Compose, Material Design 3 |
| **Navigation & State** | Navigation Compose, `ViewModel`, `StateFlow`, Kotlin Coroutines |
| **Authentication** | Firebase Auth + Google Sign-In via Jetpack `CredentialManager` |
| **Cloud Database** | Cloud Firestore (custom named database, zero-trust security rules) |
| **Generative AI** | Firebase AI Logic (`Firebase.ai`) + Firebase App Check |
| **Typography & Media** | Bundled `Plus Jakarta Sans` & `Newsreader` fonts, Coil |
| **CI/CD** | GitHub Actions automated signed APK & AAB releases |

---

## Project Structure

```text
├── .github/workflows/release.yml       # Automated signed APK/AAB & GitHub Release workflow
├── app/
│   ├── build.gradle.kts                # App module config, dependencies, signingConfigs
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── java/com/example/
│       │   ├── MainActivity.kt         # App Check wiring, edge-to-edge, theme host
│       │   ├── core/                   # AppCheckConfig, FirestoreErrorHandler, UiState
│       │   ├── data/                   # AuthHelper, ReflectiaRepository, GeminiReflectionService
│       │   ├── model/                  # Firestore models & Gemini structured DTOs
│       │   ├── viewmodel/              # ReflectiaViewModel
│       │   └── ui/
│       │       ├── ReflectiaApp.kt     # Auth-gated root & adaptive navigation shell
│       │       ├── components/         # Editorial components, chips, profile settings sheet
│       │       ├── screens/            # Auth, Thoughts, Compose, Detail, Growth, Commons
│       │       └── theme/              # Color tokens, bundled typography, M3 theme
│       └── res/                        # Adaptive launcher icon, bundled .ttf fonts, strings
├── firebase-blueprint.json             # Firestore schema blueprint
├── firestore.rules                     # Zero-trust Firestore security rules
├── firestore.test.js                   # Local emulator security rules test suite
└── firebase.json                       # Single-database Firestore emulator config
```

---

## Data Model & Security Rules

Firestore access is governed by strict zero-trust rules in `firestore.rules`:

- **`/users/{userId}`** — Private user profile and customizable anonymous alias (owner-only read/write).
- **`/users/{userId}/thoughts/{thoughtId}`** — Private reflections and Gemini analyses (strictly isolated to `request.auth.uid == userId`).
- **`/users/{userId}/growth_plans/{planId}`** — Personalized growth plans and practice completion state (owner-only).
- **`/community_posts/{postId}`** — Anonymized reflections explicitly shared to Commons (`visibility == "public"`), with subcollections for `comments` and `resonances`. Authors can delete their own posts and comments; no email or real name is exposed.

---

## Local Development & Verification

### Build & Unit Tests

```bash
./gradlew :app:compileDebugKotlin
./gradlew :app:testDebugUnitTest
```

### Firestore Security Rules Tests

Start the local Firestore emulator on port `8085` and run the JavaScript rules test suite:

```bash
firebase emulators:start --only firestore --project demo-no-project
FIRESTORE_EMULATOR_HOST="127.0.0.1:8085" node --test firestore.test.js
```

---

## Automated Releases (GitHub Actions)

`.github/workflows/release.yml` runs unit tests, builds a signed release **APK** and **AAB**, and publishes a **GitHub Release** whenever a version tag (`v*.*.*`) is pushed or the workflow is triggered manually.

### Required Repository Secrets

Add these secrets under **Settings → Secrets and variables → Actions → Repository secrets**:

| Secret | Description |
| :--- | :--- |
| `UPLOAD_KEYSTORE_BASE64` | Base64-encoded contents of your `my-upload-key.jks` (key alias `upload`) |
| `STORE_PASSWORD` | Keystore password (`-storepass`) |
| `KEY_PASSWORD` | Key password (`-keypass`) |

### Trigger a Release

```bash
git tag v1.0.0
git push origin v1.0.0
```
