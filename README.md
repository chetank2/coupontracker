# CouponTracker

CouponTracker is an Android app for keeping offers, redeem codes and expiry dates in a local Vault. It reads coupon images on the device. You can check the extracted details against the original screenshot before saving.

[Download the signed Android APK · v1.1.30](https://github.com/chetank2/coupontracker/releases/download/v1.1.30/CouponTracker-1.1.30-10130-Indus-16KB-universal.apk) · [SHA-256 checksum](https://github.com/chetank2/coupontracker/releases/download/v1.1.30/CouponTracker-1.1.30-10130-Indus-16KB-universal.apk.sha256) · [Release notes](https://github.com/chetank2/coupontracker/releases/tag/v1.1.30)

Build 10130 works without a login or model download. [Browse the Android commit used for this APK](https://github.com/chetank2/coupontracker/commit/a300227695745de6e8e333f00a711b578cab3b94) or [download its source ZIP](https://github.com/chetank2/coupontracker/archive/a300227695745de6e8e333f00a711b578cab3b94.zip). The automatic source archives on the release page point to a different commit.

## Why run a language model on a phone?

I wanted my phone to read a redeem code without sending the screenshot to a cloud service or paying for every scan. In April 2025 I started with local OCR. By September I was testing MiniCPM on Android, then Qwen2.5 in October. The small models could read a discount and still pair it with the code on the next card.

I changed the job I gave the model. The app isolates each coupon and checks its text first. Optional Gemma Vision can help with an uncertain field, and you can compare the suggestion with the original. That keeps recognition on the phone without a per-request API fee. The model still takes download data, storage and processing time. [Follow the experiments in the changelog](https://chetank2.github.io/coupontracker/#changelog).

## From screenshot to Vault

[![From screenshot to Vault. Each crop passes through text recognition, evidence checks and user review before local saving. Optional AI suggestions return for validation.](docs/assets/coupon-pipeline.svg)](docs/assets/coupon-pipeline.svg)

Track uploads in the queue. If the app can’t isolate a coupon, retry or enter it manually. ML Kit and Tesseract read each crop. The app checks each field against its position in the image, including suggestions from optional on-device AI.

Review each coupon against the image and correct mistakes. Tap **Save coupon** to store it locally in Room. Used or expired coupons go to History. Other saved coupons stay in Active.

## Add a screenshot

1. Open **Vault → Add coupon → Upload screenshot** and choose an image. The app locates coupons automatically. You can also use **Scan with camera** or **Enter manually**.
2. **Reading coupon** shows progress. When **Back to Vault** appears, you can leave and find the upload under **In queue**. The same tab lists work in progress, reviews and failed uploads. Use **Retry** when offered.
3. Open **Review coupon** and check **Store**, **Offer**, **Redeem code** and **Expiry date**. For multiple coupons, check each result separately. Expand the screenshot or switch between the whole image and a scrollable width view. These controls only change the preview.
4. If a code is uncertain, cycle through the readings when available. Tap the check mark to confirm, type a correction, or tap **×** to clear the suggestion and enter a code. Save is disabled while a suggestion awaits a decision. If a blank code needs clarification on Save, choose **Code not visible** or **No code needed**.
5. Tap **Save coupon**. Find saved offers under **Active** or **History**, depending on their status. Open a saved coupon to edit it or mark it used.

Check the offer terms with the issuing merchant before redeeming. A saved coupon may have expired or have restrictions.

## Support and privacy

Visit the [project website](https://chetank2.github.io/coupontracker/) or read the [privacy policy](https://chetank2.github.io/coupontracker/privacy.html).

Report bugs in [GitHub Issues](https://github.com/chetank2/coupontracker/issues). Keep personal details and redeem codes out of public reports. For support, privacy questions or grievances, email the developer and grievance officer, Chetan K (chetank2), at [mymailchetan25@gmail.com](mailto:mymailchetan25@gmail.com).

## Optional on-device models

Open **Settings → Coupon models** to set up Gemma Vision for image checks or add a compatible MediaPipe instruction model for text suggestions. Use a trusted `.task` or `.bin` file. The app tests compatibility before switching. Text suggestions still require review. Model downloads require network access.

## Build the Android app

Use JDK 17, Android SDK Platform 36, the Android NDK and CMake 3.22.1. Set `JAVA_HOME` to your JDK and configure the SDK with `ANDROID_HOME` or `sdk.dir` in local.properties. The app declares minimum API 24, targets API 36 and builds for ARM64 by default. The native bridge targets API 26. See [Android build configuration](app/build.gradle.kts).

**Native libraries are local build inputs.** A fresh checkout needs compatible ARM64 llama.cpp libraries in `app/src/main/jniLibs/arm64-v8a/`. [CMake](app/src/main/cpp/CMakeLists.txt) requires `libllama.so`, `libggml-base.so` and `libggml-cpu.so`. Include the matching runtime dependencies. The [native build script](scripts/build_llama_cpp.sh) uses Git, CMake, Make and the NDK to fetch and build llama.cpp. It tracks upstream and can replace local libraries. Check compatibility with the repository headers before using its output.

From the repository root, run the Gradle wrapper. The first build needs access to the configured [dependency repositories](settings.gradle.kts).

```sh
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
./gradlew :app:testDebugUnitTest
python3 scripts/check_candidate_pipeline_invariants.py
git diff --check
```

Debug APKs are under `app/build/outputs/apk/debug/`. Building the Android test APK does not run the device tests.

**Gallery automatic saving** is off by default in debug builds. The explicit experiment `./gradlew :app:assembleDebug -PgalleryAutoSave=true` enables it only for eligible uploads. Release builds always disable it. See the [gallery workflow and acceptance criteria](docs/superpowers/specs/2026-12-13-gallery-auto-save.md).

## Contributor references

- [Project guide](AGENTS.md)
- [Extraction architecture and save rules](docs/agents/extraction-architecture-contract.md)
- [Testing and acceptance](docs/agents/testing-acceptance-contract.md)
- [Archived training workflow](docs/archive/coupon-training_README_STANDARDIZED_PROCESS.md)
- [MIT license](LICENSE)
