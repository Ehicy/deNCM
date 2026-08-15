# deNCM

> **NCM container parsing & audio format transcoding study project (Android)**
>
> [简体中文](README.zh-CN.md) | [License](LICENSE) | [Third-Party Notices](THIRD_PARTY_NOTICES.md)

An Android app that studies audio container formats (NCM / FLAC / WAV / MP3),
metadata standards (ID3v2 · VorbisComment · RIFF INFO), and Android media
pipelines (MediaCodec · MediaExtractor · SAF · MediaStore). As a practical
demonstration it parses the NCM container format, restores the embedded audio
stream, and transcodes it to FLAC / WAV / MP3 with full metadata preservation.

---

## ⚠️ Legal notice — read before using

**This project is for educational and research purposes only**: learning how
audio containers, codecs and metadata formats work, and exercising Android
media APIs. It must not be used to facilitate copyright infringement.

- You may only process files that you **legally own or are authorized to use**
  (e.g. music you purchased or were granted a license for, private backups of
  such files for personal use). The user is solely responsible for ensuring
  they have the necessary rights before converting any file.
- **No music, song assets, decryption keys or copyrighted content** are hosted
  or distributed in this repository — only source code and research notes.
- This project is **not affiliated with, endorsed by, or connected to NetEase,
  NetEase Cloud Music, or any of their subsidiaries**. All trademarks belong to
  their respective owners.
- Depending on your jurisdiction, circumventing technical protection measures
  may be restricted by law (e.g. DMCA §1201 in the United States). It is **your
  responsibility** to comply with the laws of your country.
- The software is provided "AS IS" without warranty of any kind (see
  [LICENSE](LICENSE)). The authors assume **no liability** for any use or
  misuse of this software.
- If you are a rights holder and believe this repository should be amended,
  please open an issue or contact the repository owner; relevant content will
  be removed promptly.

---

## What it does

| Capability | Details |
|---|---|
| Container parsing | Recursively scans a folder tree for `.ncm` files and reads their header, key block, JSON metadata and embedded cover art (read-only — source files are never modified) |
| Transcoding | FLAC (default) / WAV / MP3, plus "original format" passthrough (decrypt + tag injection only, no re-encoding — lossless and fast) |
| Metadata | Title / artist / album / cover art are written to the output: MP3 → ID3v2.3, FLAC → VorbisComment + PICTURE, WAV → RIFF INFO (WAV has no cover support — a format limitation) |
| Output | Three destinations: `Download/Music` (default, no permissions) · source folder · custom folder; overwrite on name collision; original filename is kept |
| Direct transfer | A separate tab lists non-NCM audio files for direct copying with the same de-duplication logic |
| Concurrency | One song per thread, capped at the device's physical core count; per-file and overall progress |
| Permissions | Zero runtime permissions — SAF for reading, MediaStore/SAF for writing (minSdk 36) |

## Requirements

- Android 16+ device (minSdk 36)
- To build: a recent **Android Studio** (JDK 25, required by AGP 9.3) and
  normal network access for the first Gradle sync

## Build & run

The native libraries (`libdencm.so`, `libmp3lame.so`, arm64-v8a + x86_64) are
**pre-built and committed** under `app/src/main/jniLibs/`, so no NDK/CMake
toolchain is needed:

```bash
# In Android Studio: File → Open → select this folder → Run ▶
# Or from the command line:
./gradlew assembleDebug          # macOS / Linux
gradlew.bat assembleDebug        # Windows
```

To rebuild the native libraries from source (optional, requires Android NDK
with clang): `scripts/build-native.ps1`.

## Usage

1. Tap **选择歌曲文件夹 / Select songs folder** → grant access to a folder
   (the system document picker; permission is remembered).
2. The app recursively lists all `.ncm` files with title / artist / album /
   format / bitrate / duration / cover art.
3. Choose output format (FLAC default) and output location (Download/Music ·
   source folder · custom folder).
4. Select songs → **开始转换 / Start**. Files already generated in the target
   location are marked red ✗ and cannot be re-selected.
5. Non-NCM audio files appear under the **直接转移 / Direct transfer** tab.

## How it works (study notes)

```
SAF tree scan (DocumentsContract)
   → copy .ncm into per-task cache (source untouched)
   → JNI readMeta(): parse NCM header → title/artist/album/cover/original format
   → JNI decrypt(): restore the original audio stream (ncmdump core)
   → JNI convert(): passthrough if format matches, otherwise
       FLAC: libFLAC software decode → MediaCodec "audio/flac" encoder
             + hand-built metadata blocks (STREAMINFO MD5 preserved)
       MP3 : MediaCodec "audio/mpeg" direct-feed decode → LAME 320 kbps + ID3v2.3
       WAV : decode → raw PCM + RIFF INFO
   → write to MediaStore (Download/Music) or the SAF tree (overwrite semantics)
   → clean up the task cache directory
```

All performance-critical work (decryption, metadata, decode, encode, tagging)
is C++; Kotlin is used only for UI and platform glue (SAF / MediaStore /
thread pool / Compose).

## Project structure

```
app/src/main/cpp/          C++ engine: transcode pipeline, FLAC/ID3/WAV
                           writers, LAME wrapper, JNI bridge
app/src/main/java/.../     Kotlin: ViewModel, SAF scanner, output saver,
                           Compose UI (Material 3, dynamic color)
app/src/main/jniLibs/      Pre-built native libraries (arm64-v8a, x86_64)
vendor/ncmdump/            NCM parser core (MIT, patched minimally)
vendor/flac-1.5.0/         libFLAC (BSD, static)
vendor/lame-3.100/         LAME (LGPL-2.0+, separate dynamic .so)
scripts/build-native.ps1   Rebuild the native libraries with NDK clang
```

## License

- Project code: **MIT** — see [LICENSE](LICENSE).
- Third-party components and their compliance notes: see
  [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
- The app icon is an original asset of the project owner and is not covered
  by the MIT license.

---

*This README is also available in [简体中文](README.zh-CN.md).*
