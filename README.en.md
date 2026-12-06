# Notice Reader · Offline Android Notice Summaries and Timetable Lookup

[简体中文](README.md) · [Download the 1.15 preview APK](https://github.com/treeger250/offline-notice-schedule-android/releases/tag/v1.15) · [MIT license](LICENSE)

Summarize Chinese notices and look up class-group schedules on Android. Tap a result to check its source, then copy or save it as a UTF-8 text file.

## Quick start

1. Download and install `NoticeReader-1.15.apk` from [Releases](https://github.com/treeger250/offline-notice-schedule-android/releases/tag/v1.15).
2. To summarize a notice, copy its text and tap **Summarize clipboard**, or tap **Choose file** to open a Word document, PDF, image, or text file.
3. To find a schedule, open **Find schedules** and select a file. Try the [fictional timetable](app/src/androidTest/assets/demo-timetable.png) with `27星图2班1组`. Tap a result to check its source, or choose **Save as TXT**.

## Features and limits

| Feature | What it does | When to check the source |
|---|---|---|
| Notice summaries | Extracts actions, audiences, times, places, and conditions from Chinese notices. Supports full-text search and links to source passages or pages. | Corrections far from the original schedule and conditions spread across pages can be missed or linked incorrectly. |
| Office schedule lookup | Searches `.xls`, `.xlsx`, and tabular `.docx` files with readable headers by name, class, or keyword. Shows the source. | Cross-file matching depends on comparable names, group labels, and dates. |
| Timetable images | Reads dates, teaching weeks, weekdays, and periods for a full class-and-group label in Chinese timetable images with clear grids and complete headers. Partially readable rows can appear under **Needs verification**. | Blur, cropping, markings, and different layouts can affect recognition. Check important schedules against the original. |
| Export | Saves the same content as the copy action to a UTF-8 TXT file through the Android system picker. | The selected Android file provider manages the save location. |

The app supports Android 6.0 and later. Timetable-image lookup uses PP-OCRv4 on Android 7.0 and later. Android 6.0 uses the earlier OCR path. The interface supports Chinese, English, and Japanese. Extraction is designed for Chinese input.

## Local processing and testing

The app reads files, runs OCR, extracts information, and searches locally. The release APK does not request internet access. The examples and test fixtures in this repository are fictional.

Version 1.15 is a public preview. The release has been exercised on an offline Android 11 emulator for image timetable lookup, source review, copying, and TXT export. For the public fixtures and reproducible checks, see [Testing](docs/TESTING.md).

## Build from source

Install JDK 17 or 21, Android SDK Platform 35, and Build Tools 34.0.0. Set `ANDROID_HOME`. The first build needs network access for dependencies from Gradle, Google Maven, and Maven Central. From the repository root on Windows:

```powershell
.\gradlew.bat :app:assembleDebug
```

On macOS or Linux, use `bash ./gradlew :app:assembleDebug`. The output is `app/build/outputs/apk/debug/app-debug.apk`. App source is MIT-licensed. See [Third-party components](docs/THIRD_PARTY.md) for the licenses of bundled models and dependencies.

File reproducible problems in Issues. Include the app and Android versions and a fictional or redacted sample.
