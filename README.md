# Smart Gallery

A 100% on-device, privacy-preserving Android photo gallery.

Photos, faces, OCR, and semantic embeddings never leave the phone. Inference runs locally through ONNX Runtime (MobileCLIP2-S0, YOLO11-N, SCRFD, MobileFaceNets) with a perceptual fallback when model files are not packaged. Documents are read with ML Kit on-device OCR and indexed in Room FTS.

## Stack

- Kotlin 2.0, Jetpack Compose, Material 3
- Clean Architecture + unidirectional state (ViewModel + StateFlow)
- Room + FTS + BLOB vector embeddings + cosine search + Reciprocal Rank Fusion
- WorkManager (battery / storage constraints, thermal throttle)
- Coil 3 with hardware bitmaps and 256×256 grid thumbnails
- Hilt, Navigation Compose, DataStore

## First-100 unlock

`MediaIndexingWorker` scans MediaStore, inserts `PENDING` rows, then processes concurrent batches (default 16, reduced under heat or battery saver). After **100 photos** reach `INDEXED`, the worker marks `unlocked = true`. The feed, search, and navigation are available immediately; remaining items keep processing in the background. Pending / analyzing thumbnails show an `Unanalyzed` / `Processing` badge that disappears through Room `Flow`.

## Permissions

| API | Permissions |
| --- | --- |
| 33+ | `READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO`, `ACCESS_MEDIA_LOCATION`, `POST_NOTIFICATIONS` |
| ≤32 | `READ_EXTERNAL_STORAGE`, `ACCESS_MEDIA_LOCATION` |

Denied and permanently denied states are handled on the onboarding screen, including a deep link to system settings.

## Locales

Complete string catalogs: `en`, `fr`, `nl`, `de`, `zh`. UI code uses `stringResource` / `context.getString` only.

## ONNX models (optional)

Place INT8 models in `app/src/main/assets/models/`:

- `mobileclip2_s0_image.onnx`
- `mobileclip2_s0_text.onnx`
- `yolo11n_int8.onnx`
- `scrfd_500m_bnkps.onnx`
- `mobilefacenet_arcface.onnx`

Without these files the app still compiles and runs: image/text embeddings use a 512-d perceptual / hashed fallback, YOLO uses scene heuristics, and faces use YCbCr region clustering. OCR still runs via ML Kit.

## Build

Open the `smart-gallery` directory in Android Studio (Ladybug / Koala+) or:

```bash
./gradlew :app:assembleDebug
```

`compileSdk` / `targetSdk` 35, `minSdk` 26, Java 17.

## Package map

```
com.smartgallery.app
  core.model            Domain models
  core.database         Room, FTS, vector blobs, mappers
  core.mediastore       Paged MediaStore + EXIF
  core.ai               Preprocess, CLIP, YOLO, faces, OCR, thermal
  core.worker           Indexing pipeline
  data.repository       MediaRepository
  domain.search         Query parser + hybrid RRF search
  domain.categories     People / objects / places / events
  ui.photos             Google Photos-style feed
  ui.categories         Smart albums
  ui.detail             Zoom viewer + metadata sheet
  ui.onboarding         Permissions + privacy story
```
