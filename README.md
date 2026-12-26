# Live Subtitles Translator (Android)

![Android](https://img.shields.io/badge/Android-10%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.0-7F52FF?logo=kotlin&logoColor=white)
![Whisper](https://img.shields.io/badge/Whisper-Speech--to--Text-412991)
![ML Kit](https://img.shields.io/badge/ML%20Kit-Translation-4285F4?logo=google&logoColor=white)
![On-device](https://img.shields.io/badge/Processing-On--device-success)

---

## 🚀 Project Overview

**Live Subtitles Translator** is an Android app that listens to the audio playing on the phone
(TikTok, Instagram, YouTube…) and shows translated subtitles in a small floating window on top of
any other app.

Speech recognition (Whisper) and translation (ML Kit) run **on the device**: there are no usage
limits and no audio is sent to any server.

> Status: **v0.4.1, work in progress.** Audio capture has been tested on a Xiaomi 15.
> Recognition quality for Thai is still being evaluated.

---

## 🎯 Objectives

- Translate the audio of videos and live streams into Spanish in real time, as small subtitles.
- Work without usage limits and, after the first setup, without an internet connection.
- Prioritise Thai → Spanish and English → Spanish, then Chinese, Korean and Japanese.
- Keep user audio private by processing everything locally.

---

## 🏗️ System Architecture

```
Audio of other apps (AudioPlaybackCapture)
        │
        ▼
Voice segmentation (silence detection)
        │
        ▼
Whisper via sherpa-onnx (speech → text, language detection)
        │
        ▼
ML Kit Translation (text → Spanish)
        │
        ▼
Floating subtitle overlay
```

---

## 🧠 Features

- Captures the audio of other apps through Android's playback capture.
- Floating subtitle window that can be dragged and disappears when nobody is speaking.
- Main language plus optional extra languages. The language of each sentence is detected only among the languages selected.
- Three Whisper sizes (tiny, base, small) to balance speed and accuracy.
- Debug line under each subtitle with the detected language and the original text.
- Models are downloaded once and then work offline.

---

## 🛠️ Main Technologies

- Kotlin and Android SDK (minSdk 29)
- MediaProjection and AudioPlaybackCapture
- [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) running Whisper models (ONNX, int8)
- Google ML Kit on-device Translation
- Kotlin coroutines

---

## 📂 Project Structure

```
live-subtitles-translator/
├── app/
│   ├── libs/                      # sherpa-onnx .aar goes here (not versioned)
│   ├── build.gradle.kts
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── res/values/
│       └── java/app/subtitulos/live/
│           ├── MainActivity.kt
│           ├── CaptureService.kt
│           ├── AudioSegmenter.kt
│           ├── Transcriber.kt
│           ├── WhisperTranscriber.kt
│           ├── ModelManager.kt
│           ├── SubtitleTranslator.kt
│           └── SubtitleOverlay.kt
├── build.gradle.kts
├── settings.gradle.kts
├── gradle.properties
├── LICENSE
└── README.md
```

---

## ⚙️ Installation

1. Install [Android Studio](https://developer.android.com/studio).
2. Clone this repository.
3. Download the speech library `sherpa-onnx-2.0.4.aar` from the
   [sherpa-onnx releases](https://github.com/k2-fsa/sherpa-onnx/releases/tag/v2.0.4)
   (section *Assets*) and place it in `app/libs/`.
   If that version does not exist, use the latest release and update the file name in
   `app/build.gradle.kts` (`implementation(files(...))`).
4. Open the project in Android Studio with `File > Open` and wait for the Gradle sync.
5. Enable *Developer options* and *USB debugging* on the phone and connect it by cable.

---

## ▶️ How to run

1. Press **Run** in Android Studio with the phone connected.
2. In the app, choose the main language of the video, extra languages if any, and the model quality.
3. Press **Start subtitles** and grant the permissions: display over other apps, audio and screen/audio capture.
4. On the first run the Whisper model is downloaded (use Wi-Fi) and the translation models are prepared.
5. Open TikTok, Instagram or YouTube and play a video with speech.

On HyperOS/MIUI you may also need to allow pop-up windows while running in the background and set
battery usage for the app to *No restrictions*.

---

## 🧭 System Modules

| File | Purpose |
|---|---|
| `MainActivity.kt` | Main screen: languages, model quality, permissions and model download |
| `CaptureService.kt` | Foreground service that captures system audio and drives the pipeline |
| `AudioSegmenter.kt` | Splits audio into sentences using silences |
| `WhisperTranscriber.kt` | Speech-to-text with Whisper through sherpa-onnx |
| `ModelManager.kt` | Downloads the Whisper models on first use |
| `SubtitleTranslator.kt` | On-device translation with ML Kit, one translator per detected language |
| `SubtitleOverlay.kt` | Floating subtitle window |

---

## 🧠 How It Works

1. The service records the audio played by other apps at 16 kHz mono.
2. A simple energy-based detector groups the audio into sentences (silence of 0.6 s or maximum 8 s).
3. Whisper transcribes each sentence. With several candidate languages it detects the language of the sentence among them.
4. ML Kit translates the text to Spanish using the model of the detected language.
5. The subtitle appears in the overlay and disappears after a few seconds without speech.

If the model falls behind, sentences are dropped so that subtitles do not accumulate delay.

---

## 📊 Models and Downloads

| Model | Source | Use |
|---|---|---|
| Thai Zipformer (GigaSpeech2, int8) | [sherpa-onnx release `asr-models`](https://github.com/k2-fsa/sherpa-onnx/releases/tag/asr-models) (`sherpa-onnx-zipformer-thai-2024-06-20.tar.bz2`) | Fast Thai-only speech recognition |
| Whisper tiny / base / small (int8) | Hugging Face, `csukuangfj/sherpa-onnx-whisper-*` | Multilingual speech recognition |
| ML Kit translation models | Google ML Kit | Translation to Spanish |

Models are stored in the private storage of the app and downloaded only once.

---

## 📌 Notes

- For Thai, the **Thai-only Zipformer** model is the default: it is much faster than Whisper on a phone
  (Whisper always processes 30 s of audio per sentence) but it cannot detect other languages.
  Use Whisper if the video mixes several languages.
- Whisper small has limited accuracy in Thai, especially with music, background noise or several people talking.
- Thai, Chinese, Korean and Japanese are translated to Spanish through English by ML Kit, so some nuance can be lost.
- Some apps or videos may block audio capture.
- Whisper can invent sentences during silence or music. The most typical ones are filtered.
- iPhone does not allow capturing the audio of other apps, so only Android is supported.

---

## 🔧 Configuration

| Setting | Where |
|---|---|
| Voice detection threshold, silence length, maximum sentence length | `AudioSegmenter.kt` |
| Seconds before the subtitle disappears, maximum pending sentences | `CaptureService.kt` |
| Whisper sizes and download source | `ModelManager.kt` |
| Subtitle size, colour and position | `SubtitleOverlay.kt` |

---

## 📌 Future Improvements

- [ ] Improve Thai → Spanish accuracy (larger models, better sentence cutting)
- [ ] Subtitle size and colour options
- [ ] Different colours depending on who is speaking (speaker detection)
- [ ] Signed APK published in GitHub Releases
- [ ] Desktop version in Python

---

## 🔒 Privacy

- Audio is processed on the device and never sent anywhere.
- The `INTERNET` permission is used only to download models the first time.
- Permissions: audio capture, display over other apps and the service notification.
- Respect the terms of each platform and the copyright of the content you watch.

---

## 📄 License

This project is released under the MIT License (see [LICENSE](LICENSE)).

Third-party components:
- [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx): Apache-2.0
- OpenAI Whisper models (converted by sherpa-onnx): MIT
- ML Kit Translation: Google ML Kit terms

---

## 👤 Author

Marta Paras Gutierrez
[GitHub](https://github.com/Marta-Paras-Gutierrez)
