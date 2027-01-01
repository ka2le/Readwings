<div align="center">
  <img src="docs/images/icon.png" width="104" alt="Readwings icon: two birds in flight">
  <h1>Readwings</h1>
  <p><strong>Your books. Your shelves. Your own quiet corner.</strong></p>
  <p>An offline EPUB and PDF reader for Android, with a tactile bookshelf and on-device read aloud.</p>
  <p>
    <a href="https://github.com/ka2le/Readwings/releases/latest/download/Readwings.apk"><strong>Download the Android APK</strong></a>
    &nbsp;·&nbsp;
    <a href="https://github.com/ka2le/Readwings/releases">Release notes</a>
    &nbsp;·&nbsp;
    <a href="docs/USER_GUIDE.md">User guide</a> &nbsp;·&nbsp; <a href="https://ka2le.github.io/Readwings/">Read in the browser</a>
  </p>
  <p>
    <img alt="Android 9 or newer" src="https://img.shields.io/badge/Android-9%2B-72947c">
    <img alt="EPUB and PDF" src="https://img.shields.io/badge/Books-EPUB%20%2B%20PDF-c99369">
    <img alt="Works offline" src="https://img.shields.io/badge/Reading-offline-7bada4">
    <a href="https://github.com/ka2le/Readwings/releases/latest"><img alt="Latest release" src="https://img.shields.io/github/v/release/ka2le/Readwings?color=b48b3a"></a>
  </p>
</div>

## A library that feels like yours

Browse book spines on wooden shelves, slide a book forward to see its cover, and pick up where you left off. Readwings remembers each book's place and reading settings. No account is needed; books stay on your device.

The installed app currently appears as **Readwing**. This GitHub project is **Readwings**.

- **Read your own books.** Reflowable EPUBs and original-layout PDFs, with folder import and phone-wide EPUB discovery.
- **Make yourself comfortable.** Day and night modes, fullscreen reading, pinch-to-resize text, brightness gestures, and bundled Literata and EB Garamond fonts.
- **Turn pages your way.** Instant, slide, hinge, side fold, and corner curl, with adjustable animation timing and optional haptics.
- **Put your collection in order.** Folder and tag shelves, series and author views, favourites, pins, read status, possible duplicates, and organization import/export.
- **Find your place.** The reading wheel and library show the current page out of the whole book. Navigate by chapter, page or percentage.
- **Look up a word.** Hold a word and choose **Define** for an offline Gemma explanation or **Search** to send the selection to Android’s web search app.
- **Listen locally.** Optional ZONOS3 speech synthesis runs on your device, with word-following highlights, speed controls, background playback, and lock-screen controls.
- **Keep your thoughts nearby.** Highlight passages, add book notes, and maintain a Books to get checklist, with an optional local connection to [Sir Knote](https://github.com/ka2le/SirKnote).

## A look inside

<p align="center">
  <img src="docs/images/library.png" width="270" alt="Readwing's dark bookshelf with colourful book spines">
  &nbsp;&nbsp;
  <img src="docs/images/read-aloud.png" width="270" alt="A reading page with a word highlight and the read-aloud player">
</p>

<p align="center"><em>Screenshots use sample books from the project's Android checks.</em></p>

## Download and install

1. Download **[Readwings.apk](https://github.com/ka2le/Readwings/releases/latest/download/Readwings.apk)** on your Android device.
2. Open it and allow installation from your browser or file manager if Android asks.
3. Launch **Readwing**, then choose **Find EPUBs on this phone** or open **Settings → Add a folder** for EPUBs and PDFs.

**Requires Android 9 or newer.** The APK includes ARM64 support for modern phones and x86_64 support for compatible devices and emulators. It does not include 32-bit ARM support. Books, speech models and Gemma weights are separate from the APK.

For an update, install the new APK over the existing app. Official builds retain the same package and signing identity so the existing library and reading positions can be kept.

Every release includes a `SHA256SUMS.txt` file. On Windows, check your download with:

```powershell
Get-FileHash ./Readwings.apk -Algorithm SHA256
```

### Optional offline definitions

Choose **Define** on a selection or open **Settings → Reading → Gemma definitions**. Select the local model folder used by Sir Knote or LEGO Robot, open a Gemma `.litertlm` file, or choose a folder and download Gemma 4 E2B (2.59 GB). Readwing needs its own folder or file permission and remembers its own selection. Weights stay in place. Definitions use the app language. PDF selection requires Android 15+ and embedded text.

### Optional offline read aloud

In **Settings → Audiobook**, choose a model folder, then **Download ZONOS3-Mini**. The first download needs internet access and about **1.12 GB** of storage. Select a model and voice, open a book, and choose **Read aloud** from the reading wheel. To start at a particular word, hold it and tap **Read**.

After downloading the model, speech generation works offline inside the app. Speed and buffering depend on your device. PDF narration and PDF text selection require **Android 15+** and a selectable text layer.

### Sleep timer with Blund

Choose **Open in Blund** from a book’s menu or from Settings in the reader to listen with Blund’s sleep timer and motion controls. To start at a particular passage, hold a word and tap **Blund**. Readwings handles the book, position, model, voice and speech generation. Blund can also start the current book from its Readwings row. The two apps check each other’s signing certificates and share playback controls and the title locally.

### Notes with Sir Knote

With compatible, officially signed versions of both apps installed, book notes and the Books to get checklist connect locally to Sir Knote. No server or account is involved. If it is unavailable, Readwing keeps a local cache and queues edits for reconnection. See [book notes](BOOK_NOTES.md) for details.

## Privacy and permissions

Reading works offline. Publication scripts and external network requests from EPUBs are blocked. Optional speech and Gemma downloads use the internet. **Define** runs locally. Only an explicit **Search** sends selected text to the device’s web search app.

- **Folder access** lets you select the book and model folders the app can use.
- **All files access** is requested for phone-wide EPUB discovery. You can use selected folders instead.
- **Modify system settings** is optional: it lets the brightness control also change the phone's brightness. Without it, brightness affects the app window.
- **Foreground media playback and a wake lock** keep narration running while you switch apps or turn the screen off.

Books are never uploaded by the app. Collection export is a deliberate action; if you give its JSON to an external tool for organization, that tool receives the metadata you share.

## Build from source

Built with **Kotlin**, **Jetpack Compose**, Android WebView, Android's PDF renderer, and a native **ggml / ZONOS3** CPU runtime. The native source dependencies are included in `third_party/`.

Install **JDK 21**, Android SDK platform **36**, NDK **28.2.13676358**, and CMake **3.31.6**. Set `JAVA_HOME`, and set the SDK location through `ANDROID_HOME` or an ignored `local.properties` file. Gradle is supplied by the wrapper.

On Windows:

```powershell
git clone https://github.com/ka2le/Readwings.git
cd Readwings
./build.ps1 -Release
```

The script creates a local signing key if needed, runs unit tests and lint, builds the release APK, and copies it to `dist/Readwing.apk`. For a debug build, use `./build.ps1`. To install your local build on a connected device, run `./install.ps1 -Device YOUR_DEVICE_SERIAL`.

On macOS or Linux, create a local development signing key once, then use Gradle:

```sh
mkdir -p .signing
keytool -genkeypair -keystore .signing/debug.keystore \
  -storepass android -keypass android -alias androiddebugkey \
  -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Readwing Development"
sh ./gradlew testReleaseUnitTest lintRelease assembleRelease
```

The Gradle release output is `app/build/outputs/apk/release/app-release.apk`.

Keep your signing key private and retain it for future updates. A self-built APK has your own certificate, so it cannot update an official installation or use the official companion app's signing trust without matching identities.

## Documentation and checks

Use the [code map](CODE_MAP.md) to find Android, native audio, test and [web reader](web/README.md) sources. For routine Android changes, run `.\gradlew.bat :app:testDebugUnitTest` on Windows with the JDK and SDK configured above. Use a dedicated emulator for larger changes that require device tests.

- [User guide](docs/USER_GUIDE.md): shelves, gestures, reading controls, organization, and narration.
- [Book notes](BOOK_NOTES.md): passage anchors and the Sir Knote connection.
- [Verification record](VERIFICATION.md): recorded device checks, regressions, and known limits.
- [Third-party notices](third_party/README.md): pinned native dependencies and font licenses. Runtime notices also ship in the APK.

Unit tests cover reader models, book organization, narration timelines, speech segmentation, and the companion-app wire formats. Android instrumentation checks exercise real EPUB pagination, PDF rendering, gestures, storage, and playback. Test fixtures live in the separate test APK.

Supports unencrypted, reflowable EPUBs and ordinary PDFs. DRM, faithful fixed-layout EPUB rendering, PDF reflow, and OCR are outside the current scope. PDF night mode also inverts illustrations. Narration word timing is approximate.

## Credits

Local speech uses [Zyphra's ZONOS3-Mini](https://github.com/Zyphra/zonos3-mini) and [ggml](https://github.com/ggml-org/ggml). Reading fonts include Literata and EB Garamond. Third-party components retain their own licenses in [`third_party/`](third_party/) and [`app/src/main/assets/licenses/`](app/src/main/assets/licenses/). Speech weights and voices are downloaded separately from the upstream model distribution.
