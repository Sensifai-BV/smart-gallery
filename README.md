# Smart Gallery — Privacy-First AI Media Gallery

[![License](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](LICENSE)
[![Platform](https://img.shields.io/badge/Platform-Android-green.svg)](https://developer.android.com)
[![API](https://img.shields.io/badge/API-26%2B-brightgreen.svg)](https://android-arsenal.com/api?level=26)
[![Release](https://img.shields.io/github/v/release/Sensifai-BV/smart-gallery)](https://github.com/Sensifai-BV/smart-gallery/releases/tag/v1.0.0)
[![Website](https://img.shields.io/badge/Website-sensifai.com-blue)](https://sensifai.com)

**Smart Gallery** is an open-source, 100% on-device AI-powered media gallery for Android. It uses machine learning to automatically analyze, recognize, categorize, and tag all photos and videos directly on the device — with zero data sent to external cloud servers.

---

## 📥 Download APK (v1.0.0 Release)

Download the signed APK release that best matches your Android device architecture:

| Package | Architecture | Size | SHA-256 Checksum | Download |
|---|---|---|---|---|
| `SmartGallery-v1.0.0-arm64-v8a-release.apk` | **arm64-v8a** *(Recommended)* | 32.8 MB | `18bd538695094c017a26d55892c83be64b7ebecee9ec19f1330d4a01f5087c39` | [Download](https://github.com/Sensifai-BV/smart-gallery/releases/download/v1.0.0/SmartGallery-v1.0.0-arm64-v8a-release.apk) |
| `SmartGallery-v1.0.0-universal-release.apk` | **Universal** *(All devices)* | 83.1 MB | `dd54a0fe1be0c85617e1825303e2a054850fa16e382b6539c2f382892f67bc3e` | [Download](https://github.com/Sensifai-BV/smart-gallery/releases/download/v1.0.0/SmartGallery-v1.0.0-universal-release.apk) |
| `SmartGallery-v1.0.0-armeabi-v7a-release.apk` | **armeabi-v7a** *(32-bit)* | 23.6 MB | `6a65fc566de7374f33cd2e6046f5556e59f32966028a403b507921c8ac6f915a` | [Download](https://github.com/Sensifai-BV/smart-gallery/releases/download/v1.0.0/SmartGallery-v1.0.0-armeabi-v7a-release.apk) |
| `SmartGallery-v1.0.0-x86_64-release.apk` | **x86_64** *(Emulators/PC)* | 35.9 MB | `c7b73c5ce64c39344d6f669634da8998664f5f667274e58a105c6c78d72ae0eb` | [Download](https://github.com/Sensifai-BV/smart-gallery/releases/download/v1.0.0/SmartGallery-v1.0.0-x86_64-release.apk) |
| `SmartGallery-v1.0.0-universal-debug.apk` | **Universal Debug** | 102.0 MB | `24c1057dafcdbcbe9f8458ee959b76df29a84f1f021cb6f5b0354ef833246069` | [Download](https://github.com/Sensifai-BV/smart-gallery/releases/download/v1.0.0/SmartGallery-v1.0.0-universal-debug.apk) |

---

## 🎯 About SensifAI & The Project Mission

### AI-Driven Image Tagging for Private Media

Billions of users manually upload their captured videos and images to cloud storages such as Dropbox, Google Drive, and Apple iCloud straight from their camera or phone. Their private pictures and video material are subsequently stored unprotected on remote computers, in many cases in jurisdictions with vastly different data protection legislation.

Users depend on the proprietary tools from these service providers to browse archives of thousands of photos and videos. The direct result of this is continuous exposure to cyber threats, automated surveillance, and an intrinsic loss of privacy.

There is a user-centric approach possible: **encrypt everything before uploading anything to the internet**. However, traditional encryption makes it difficult to search and locate specific images or videos.

**Smart Gallery solves this dilemma**: It uses advanced on-device machine learning to recognize and tag all visual material automatically on the phone. The user retains complete agency over their data:
1. **Local Search & Navigation:** Fast natural language and semantic search without transmitting any metadata.
2. **Zero-Knowledge Encrypted Offload:** Users can encrypt their collection with AES-256-GCM before offloading to remote WebDAV storage while maintaining indexed local searchability.

Project website: [https://sensifai.com](https://sensifai.com)

---

### Why Does This Matter to End Users?

Our smartphones and tablets are filled to the brim with photographs and videos of our daily lives. When we reach device memory limits, we put vacation pictures, family photos, and personal memories somewhere we can access them. Many users rely on cloud storage as their "personal vault," but cloud service providers rarely explain where data is kept, what local laws apply, and what automated inspection systems scan your private memories.

Encrypting photos before saving them online protects privacy, but users do not want to end up with a massive vault of unrecognizable, unsearchable data.

This project combines **uncompromising privacy protection** and **intuitive searchability**:
* Visual recognition algorithms accurately recognize objects, scenes, text, and faces directly on your device.
* You decide where to store content, keep it encrypted, and search through it effortlessly.
* You no longer have to surrender private photos to service providers just to enjoy smart gallery features.

---

## 🌟 Core Features

- 🧠 **100% On-Device Neural Inference:**
  - **MobileCLIP2-S0:** Zero-shot image and text embeddings for natural language search.
  - **YOLO11-N:** Real-time object and scene detection across 80+ visual categories.
  - **SCRFD 500M:** Ultra-fast face and landmark detection.
  - **MobileFaceNet / ArcFace:** 512-dimensional face recognition embeddings for automated clustering.
  - **On-Device OCR:** ML Kit text extraction for documents, receipts, passports, and notes.
- 🔍 **Hybrid Multi-Modal Search:** Combines semantic vector similarity, OCR full-text search (Room FTS), EXIF metadata, and location tags using **Reciprocal Rank Fusion (RRF)**.
- 👥 **Private Face Clustering:** Groups people automatically without sending facial biometrics to external APIs.
- 🔐 **Encrypted Vault & Cloud Offload:** AES-256-GCM encrypted container (`.sgvault`) export/import with optional WebDAV remote synchronization.
- ⚡ **High-Performance UI:** Built with Jetpack Compose, Material 3, and Coil 3 hardware bitmap caching for zero-flicker scrolling and zoom gestures.
- 🌐 **Full Multi-Language Localization:** English, German, French, Dutch, and Chinese (`en`, `de`, `fr`, `nl`, `zh`).

---

## 🏗️ Architecture & Technology Stack

```
com.smartgallery.app
├── core.ai               # ONNX Runtime inference, MobileCLIP2, YOLO11, SCRFD, ArcFace, OCR
├── core.database         # Room DB, FTS4 full-text search, vector BLOBs, cosine distance
├── core.mediastore       # Paged MediaStore scanner & EXIF parser
├── core.worker           # Battery/thermal-aware WorkManager indexing pipeline
├── data.repository       # MediaRepository & UserPreferences
├── domain.search         # Hybrid Reciprocal Rank Fusion query engine
├── domain.categories     # Smart albums (People, Documents, Scenes, Favorites)
├── domain.vault          # AES-256-GCM encrypted vault manager & WebDAV sync
├── ui.photos             # Photo timeline feed & detail zoom viewer
├── ui.categories         # Category browser & face cluster manager
├── ui.search             # Natural language search UI
├── ui.settings           # Vault management, AI preferences, About Sensifai
└── ui.onboarding         # Privacy-first permission flow
```

---

## 🚀 Building from Source

### Prerequisites
- **Android Studio:** Ladybug (2024.2+) or newer
- **JDK:** Java 17
- **Android SDK:** Compile SDK 35, Min SDK 26

### Build Steps
```bash
# Clone the repository
git clone https://github.com/Sensifai-BV/smart-gallery.git
cd smart-gallery

# Run unit tests
./gradlew testDebugUnitTest

# Assemble Release APKs (Universal + ABI splits)
./gradlew assembleRelease
```

Output APK files are located in `app/build/outputs/apk/release/`.

---

## 🇪🇺 Funding & Acknowledgements

Run by **SensifAI bvba** ([https://sensifai.com](https://sensifai.com)).

This project was funded through the **NGI0 Discovery Fund**, a fund established by **NLnet** with financial support from the European Commission's Next Generation Internet programme, under the aegis of DG Communications Networks, Content and Technology under grant agreement No **825322**.

* **NLnet Foundation:** [https://nlnet.nl](https://nlnet.nl)
* **NGI Zero:** [https://nlnet.nl/discovery](https://nlnet.nl/discovery)

---

## 📄 License

This project is licensed under the Apache License 2.0. See the [LICENSE](LICENSE) file for details.

