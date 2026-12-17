# Indus native compatibility

Restore the previous ARM64, ARMv7 and x86_64 installation targets. Both 64-bit slices must support 16 KiB pages without loader emulation. Keep bundled OCR and manual save usable independently of optional model hardware support. Do not change extraction decisions or enable automatic saves.

Verify the signed universal APK against the previous certificate, the prior negative artifact, ZIP and ELF alignment, native dependencies and disposable Android devices. Keep the previous APK for rollback and report any unavailable device tests. No store submission.

## Reproduction

Use JDK 17, Android NDK 27.0.12077973, Python 3, curl and Android build tools 35 or newer. On the first build Gradle runs scripts/build_indus_tess.py, which caches the verified upstream tess-two source archive in the Gradle user cache. A clean build recompiles the JNI libraries. The upstream Maven Java API and resources stay unchanged.

Build the default configuration without legacy llama.cpp overrides. Run the debug unit tests, assemble debug and the signed release, then run scripts/check_indus_apk.py with the universal release file and ANDROID_HOME set. Reject missing ABI slices, load or RELRO layout errors, missing dependency libraries, incorrect ELF architecture or failed ZIP alignment. Confirm signing identity separately. No claimed 16 KiB support for the explicit legacy GGUF build.
