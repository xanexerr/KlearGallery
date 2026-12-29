# KlearGallery

[![CI](https://github.com/xanexerr/KlearGallery/actions/workflows/ci.yml/badge.svg)](https://github.com/xanexerr/KlearGallery/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-teal.svg)](LICENSE)

An offline Android gallery manager built with Kotlin, Jetpack Compose, Room, and a small Rust core for photo analysis.

I built this because stock phone galleries make it tedious to clean up thousands of burst shots, screenshots, and blurry photos without uploading everything to the cloud.

## Screenshots

<p align="center">
  <img src="docs/screenshots/settings.png" alt="KlearGallery Settings" width="240" />
  &nbsp;
  <img src="docs/screenshots/vault.png" alt="KlearGallery Private Vault" width="240" />
</p>

## What it does

- **Gallery & Albums**
  - Fast local Room index synced incrementally from `MediaStore` (`GENERATION_MODIFIED`)
  - Date section headers, right-edge fast scroller with month/year bubble, pinch-to-resize grid (2 to 5 columns), and quick filters (All, Favorites, Videos, custom `#tags`)
  - Long-press and drag multi-select across all photo grids
  - Full-screen swipeable viewer with pinch/double-tap zoom, inline Media3 video playback, EXIF info sheet, non-destructive quick editor (crop/rotate/flip), and share options (original, strip EXIF/GPS, or compact 1920px without EXIF)
  - Sort menu (newest, oldest, largest, name A–Z) and Settings (Light/Dark/System theme, Material You Dynamic Color, default columns, blur threshold slider, cache cleanup)
  - Copy or move photos between albums and create new albums using Scoped Storage
- **Swipe Clean**
  - Review photos by All, Month, or Album with a progress bar and session summary card
  - Swipe left to queue for recycle bin, right to keep, up to move/copy to an album, plus undo
  - Inline muted video preview on video cards with play/pause and mute controls
  - Recycle Bin sheet with multi-select restore and single-prompt batch clear (`MediaStore.createTrashRequest`)
- **Smart Clean**
  - On-device perceptual hashing (`dHash`) and Laplacian blur scoring running in Rust (`rayon` + `zune-jpeg`)
  - Finds similar/duplicate groups with an auto-picked sharpest photo, full-screen swipe comparison view, and Strict/Balanced/Loose similarity threshold
  - Lists blurry photos, screenshots, and large videos (>20 MB)
  - Optional background auto-scan via WorkManager while charging
- **Private Vault**
  - Biometric/PIN lock (`BiometricPrompt`) that auto-locks when backgrounded
  - Encrypts hidden files and thumbnails with Android Keystore AES-256-GCM in app-private storage, supporting both in-memory photo viewing and temporary decrypted video playback

## Project structure

```text
app/                  App entry point, navigation, permissions, R8 & baseline profile
core/model/           Domain models
core/data/            Room DB, MediaStore sync, album ops, vault, safe share, WorkManager
core/rust-bridge/     UniFFI Kotlin bindings + Kotlin fallback engine
core/ui/              Material 3 theme, drag multi-select, fast scroller, shared sheets
feature/gallery/      Gallery grid, albums, swipeable photo/video viewer
feature/clean/        Swipe clean flow and recycle bin
feature/smart/        Duplicates compare, blurry, screenshots, large videos
feature/vault/        Biometric-locked encrypted vault
rust-core/            Cargo workspace (`gallery-core` crate)
scripts/              Helper script to cross-compile Rust `.so` libs for Android
```

## Building locally

Requirements: Android SDK (API 36), JDK 17.

1. Open the folder in Android Studio or run:
   ```powershell
   .\gradlew.bat testDebugUnitTest assembleDebug
   ```
   If the native `.so` binaries have not been built yet, the app falls back to the Kotlin implementation automatically.

2. To build the native Rust engine (`arm64-v8a` and `x86_64`), install Rust + `cargo-ndk` and Android NDK, then run:
   ```powershell
   rustup target add aarch64-linux-android x86_64-linux-android
   cargo install cargo-ndk
   .\scripts\build-rust.ps1
   .\gradlew.bat assembleRelease
   ```
