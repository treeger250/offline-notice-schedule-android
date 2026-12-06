# 验证 · Testing

公开测试包含一条虚构的通知和一张虚构的课表。在课表中查询 `27星图2班1组`，应得到两条安排。名称相近的二组也在表中，便于检查是否串组。

The public smoke test uses a fictional notice and timetable. It checks two timetable rows for `27星图2班1组`, including the last row, with a second group present to check exact group matching.

## 运行测试 · Run the smoke test

启动一台 Android 11 模拟器，或连接已开启 USB 调试的 Android 7.0 及以上测试机。

Start an Android 11 emulator, or connect a test device running Android 7.0 or later with USB debugging enabled.

```powershell
.\gradlew.bat :app:assembleDebug :app:assembleDebugAndroidTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w cn.quicknotice.reader.test/cn.quicknotice.reader.Acceptance
```

macOS/Linux 请将第一行的 `.\gradlew.bat` 换成 `bash ./gradlew`。成功时输出 `OK (2 tests)`。请用独立测试设备运行调试包。

On macOS/Linux, replace `.\gradlew.bat` on the first line with `bash ./gradlew`. Look for `OK (2 tests)`. Use a dedicated test device for the debug build.

## 手动验证导出 · Check TXT export

导入 [demo-timetable.png](../app/src/androidTest/assets/demo-timetable.png)，查询 `27星图2班1组`。在结果页复制内容，点击「保存为 TXT」，打开保存的文件并与复制内容比对。断网时也可执行。公开样例覆盖特定输入，手机机型和其他文档的识别表现仍需单独验证。

Open [demo-timetable.png](../app/src/androidTest/assets/demo-timetable.png), query `27星图2班1组`, and copy the results. Tap **Save as TXT** and compare the saved file with the copied text. This can also be done offline. These fixtures cover specific inputs. Accuracy on other documents and devices needs separate testing.
