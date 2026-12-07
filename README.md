# KDUM — KernelSU Dual Userspace Manager

**Initial implementation:** Android APK + KernelSU companion module, using Android DSU (Dynamic System Updates).

## Scope and safety

KDUM is a DSU frontend, not a second-kernel bootloader and not a simultaneous-userspace/container runtime. Switching between the Samsung host and a DSU guest requires a reboot.

DSU is OEM/platform dependent. A rooted device is not automatically DSU-compatible, and root does not bypass DSU's trusted-image verification. KDUM performs read-only checks first and does not flash `system`, `vendor`, `boot`, `vbmeta`, or other physical partitions.

The first version intentionally does not:
- patch boot images or AVB metadata;
- disable dm-verity / AVB;
- repartition the device;
- force-install an image when DSU support is absent;
- promise that an arbitrary GSI will boot.

## Project layout

- `app/`: Android Studio project (Kotlin, no third-party runtime libraries).
- `kernelsu-module/`: installable KernelSU module with read-only diagnostics.
- `catalog.example.json`: example online catalog schema.
- `docs/DEVICE_CHECKS.md`: device compatibility checklist.

## Build the APK

Open `app/` (the Gradle root containing `settings.gradle.kts`) in Android Studio with JDK 17 and Android SDK 35 installed, then build the `debug` variant.

Alternatively, from the repository root:

```sh
gradle -p app assembleDebug
```

Output: `app/app/build/outputs/apk/debug/app-debug.apk`

## Install

1. Install the APK.
2. Install `kernelsu-module/kdum-ksu-module.zip` in KernelSU Manager.
3. Grant KDUM root access when prompted.
4. Open **Device check** before importing any GSI.

The module only collects basic DSU/device capability information at boot. It does not alter boot configuration.

## GSI inputs

For local import, select:
- an unsparsed raw Android system image (`.img` / `.raw`), or
- a gzip-compressed raw image (`.gz`).

KDUM checks for Android sparse-image magic and refuses sparse images in this initial build. It compresses raw images to `.raw.gz` itself and computes the uncompressed size. Gzip inputs are decompressed once for size validation, so this can take time and storage bandwidth.

The DSU handoff uses Android's documented `com.android.dynsystem/.VerificationActivity` intent. The device's DSU implementation may reject images that are not signed/trusted by the OEM.

Online catalogs are JSON files. Configure the URL in the app; the catalog format is documented in `catalog.example.json`. Only HTTPS catalog and image URLs are accepted.

## Known limitation for this Samsung target

The target is reported as Samsung ARM64 / MediaTek MT6789 on Android 16 with KernelSU. The exact model/firmware's DSU support has not yet been verified. Samsung firmware may omit/disable DSU, may lack the required DSU service, or may enforce trusted-image restrictions. KDUM will report these conditions rather than attempting unsafe workarounds.

## License

Apache-2.0


## Build with GitHub Actions

The repository includes `.github/workflows/android.yml`.

1. Create a GitHub repository and push this project to its `main` branch.
2. Open **Actions → Build KDUM APK**.
3. The workflow builds `KDUM-debug.apk` and publishes it, the KernelSU module ZIP, and SHA-256 checksums as a workflow artifact.
4. Download the artifact from the completed workflow run.

The workflow runs on pushes to `main`/`master`, pull requests targeting those branches, version tags (`v*`), and manual `workflow_dispatch`. It uses JDK 17, Android SDK setup, and Gradle 8.9. This is a debug APK; a signed release build should be configured separately before public distribution.


### GitHub Actions SDK setup fix

The workflow uses `android-actions/setup-android@v4` and explicitly requests only
`platform-tools`. It then installs `platforms;android-35` and `build-tools;35.0.0`
with `sdkmanager`. This avoids the retired Android SDK `tools` package that caused
older setup-android workflows to fail.


### Gradle project layout fix

The Android application module is `app/app/`, included by `app/settings.gradle.kts`.
The root `app/build.gradle.kts` now declares plugin versions with `apply false`;
the module's own `app/app/build.gradle.kts` applies the Android and Kotlin plugins.
The GitHub Actions command `gradle -p app assembleDebug` builds that module.
