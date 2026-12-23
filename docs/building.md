# Building Yomitori

The build runs in podman, so the Android SDK never touches the host (see `Containerfile.android`). It runs the unit tests and then builds the APK. The first run downloads the SDK, and the NDK and CMake for the translation's C++; later runs reuse the cached layers and Gradle's cache. `core`'s tests also run on the host without the SDK: `./gradlew --configure-on-demand :core:test` (the app's native build wants the SDK just to be configured).

```bash
./podman-build-apk.sh            # -> build/outputs/yomitori-<version>-debug.apk, yomitori-<version>-release.apk (and yomitori-<version>-debug-androidTest.apk, the instrumented tests)
./podman-build-apk.sh --install  # also adb install -r the debug APK (needs adb on the host)
./podman-build-apk.sh --no-lfm2  # without llama.cpp, which runs LFM2, the better, slower translation
```

`yomitori-debug.apk` is an app of its own, *Yomitori Debug* (`de.niposch.yomitori.debug`, on a green icon), so it installs beside the published Yomitori, with its own settings and dictionaries. Its accessibility service has to be turned on by itself, and it doesn't look for updates. `yomitori-release.apk` is the release build: not debuggable, and a little smaller. Built here it's signed with the debug key, which the build keeps in a cache mount, so it doesn't install over a published one; [Releasing](releasing.md) says how those are signed. The APKs are named after the version they are ([Versions](#versions)), with `-no-lfm2` after it when built without LFM2; `yomitori-debug.apk`, `yomitori-release.apk` and `yomitori-debug-androidTest.apk` link to the newest build. Each version's release APK with LFM2 is kept; the other APKs only for the version built last, as a build replaces them.

The APK knows which commit it was built from: *About* at the bottom of Settings shows it, with its date, the version, Yomitan's code and Android's, and copies that for a bug report. `podman-build-apk.sh` passes it in, since the build container has no `.git`; a build with changes that aren't committed is marked so (`9ebbd92-dirty`).

## Versions

Yomitori's version comes from [CHANGELOG.md](../CHANGELOG.md): its newest `## X.Y.Z` heading is the version, and Android's version code follows from it (1.2.3 is 1002003), so every new version installs over the one before. The app shows the changelog under *What's new*; after an update, its row in *More settings* says so until it's opened. The changelog says when the major, minor or patch number goes up. The build fails on a `##` heading that isn't a version, or versions that aren't newest first.

The code is in two modules:
- `core`: everything that doesn't need Android, in plain Kotlin on the JVM. That's the dictionaries and lookups, Japanese, the results' HTML, Anki cards and AnkiConnect, PaddleOCR's pipeline (`PaddleOcr`, given the models to run), and the settings (through `KeyValueStore`). `LookupSession` runs the results panel: lookups, lookups from definitions, Anki and audio. It works through a `LookupHost` (the page, the main thread, texts, sound), and the page's taps reach it as JSON messages.
- `app`: the Android app on top of it. That's the accessibility service and overlay, OCR, the WebViews (`DictionaryLookup` is the results panel's host), AnkiDroid, the screens, and where settings and files are kept on the phone.

`core` has no Android imports, so its tests run on any JDK without the Android SDK.

## Emulator

`scripts/emulator.sh` runs Yomitori in an Android 15 emulator inside podman (needs `/dev/kvm`), set up like a phone in use: Japanese system language, the accessibility service on, Yomitori as the digital assistant, and dictionaries. The default dictionary is the example dictionary (`scripts/example-dictionary.zip`); you can pass your own zips or folders of them instead. The dictionaries are imported on the computer, with core's own code (`./gradlew :core:importDictionaries`, on JDK 17 to 21), which is much quicker than on the emulator (Jitendex in 11 seconds rather than a minute; 35 dictionaries in two and a half minutes, against half an hour), kept in `~/.cache/yomitori/emulator-dictionaries` and copied into the app. The first start sets all that up (about a minute and a half, plus the import) and saves a snapshot of it in the podman volume `yomitori-emulator-state`; later starts take the snapshot and install the APK only when it's a new one (about 40 seconds, most of it loading the snapshot). Other dictionaries, or a change to Yomitori's dictionary code, are copied onto the snapshot's phone and the snapshot saved again; a new emulator or system image, another renderer or `start --fresh` sets it all up again.

The emulator renders with the NVIDIA GPU when podman can hand it over (the [NVIDIA Container Toolkit](https://docs.nvidia.com/datacenter/cloud-native/container-toolkit/latest/install-guide.html) and `sudo nvidia-ctk cdi generate --output=/etc/cdi/nvidia.yaml`) and the driver works (`nvidia-smi`), otherwise in software; `start` says which and why. Whether the emulator renders with the GPU is tried once per driver version, in a throwaway emulator (about a minute), so a GPU that doesn't work leaves the snapshot alone; the answer is kept in `~/.cache/yomitori/emulator-gpu`. `EMULATOR_GPU=host`, `swiftshader_indirect` or `swangle_indirect` picks the renderer. `start` stops when the computer has too little memory for another emulator (`EMULATOR_LOW_MEMORY=1` starts anyway).

```bash
scripts/emulator.sh start                 # or: scripts/emulator.sh start ~/Downloads/dictionaries   (a folder's zips, by name)
scripts/emulator.sh view                  # a window showing the emulator; click and type in it yourself
scripts/emulator.sh app                   # Yomitori's example sentences
scripts/emulator.sh settings              # the Settings app, which has Japanese text
scripts/emulator.sh texts                 # text on screen and where to tap it; Yomitori's boxes sit there
scripts/emulator.sh trigger               # open the overlay, as long-pressing power does
scripts/emulator.sh tap 521 1398          # tap a box, then a word in the panel
scripts/emulator.sh screenshot            # -> build/emulator/screenshot.png
scripts/emulator.sh anki                  # AnkiDroid + AnkiConnect Android with the Lapis note type
scripts/emulator.sh ocr-test              # OCR on the saved screens in core's test resources (SavedScreenOcrTest)
scripts/emulator.sh yomitan ~/Downloads/yomitan-settings.json   # take a card format from Yomitan settings
scripts/emulator.sh fake-anki             # or: a fake AnkiConnect deck (Japanese::Core, field Word, cards in every state), much quicker
scripts/emulator.sh logcat                # Yomitori's log and crashes
```

After a code change: `./podman-build-apk.sh && scripts/emulator.sh install`. Run `scripts/emulator.sh` without arguments for all commands.
