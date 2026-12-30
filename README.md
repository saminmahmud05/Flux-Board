# Flux Board

**English, Avro Phonetic, Probhat & Jatiyo Bangla Keyboard**  
Developed & Designed by **Samin Mahmoud** — [github.com/saminmahmud05](https://github.com/saminmahmud05)

## What's Inside This Repository
- `app/src/main/assets/index.html` — The **Flux Board** UI (Home, 12 Themes, Quick Tools drag-and-drop, Translation bar, Settings, About & GitHub Release sync).
- `app/src/main/cpp/` — The **C++17** keyboard engine (`avro_engine.hpp`, `bangla_fixed_layout.hpp`, `utf8_util.hpp`, `keyboard_app.hpp`) bridged via JNI (`native-lib.cpp`).
- `app/src/main/java/com/saminmahmud/fluxboard/` — Android `MainActivity` + `FluxBoardImeService` (`InputMethodService`).
- `native_engine_tests/` — Standalone C++17 source and 20 unit tests (`make` or CMake).
- `.github/workflows/build-apk.yml` — GitHub Actions workflow that automatically builds `FluxBoard-<version>.apk` and attaches it to **GitHub Releases** whenever you push a tag like `v1.0.0`.

## How to Build the APK on GitHub
1. Create a repository named **`Flux-Board`** on GitHub (`github.com/saminmahmud05/Flux-Board`).
2. Extract and upload **all files** from this archive (make sure the hidden `.github/workflows/build-apk.yml` folder is included!).
3. Every push to `main` builds an APK under **Actions → FluxBoard-APK**.
4. To publish a Release APK (which also updates the live version inside the app's **About Flux Board** & **Software Updates**!):
   - Go to **Releases → Draft a new release**.
   - Create a tag like **`v1.0.0`** and click **Publish release** (or run `git tag v1.0.0 && git push origin v1.0.0`).
   - GitHub Actions automatically compiles and attaches **`FluxBoard-v1.0.0.apk`** directly to that release.
