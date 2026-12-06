# 通告速读 · 安卓离线通告摘要与课表查询

[English](README.en.md) · [下载 1.15 预览版 APK](https://github.com/treeger250/offline-notice-schedule-android/releases/tag/v1.15) · [MIT 许可证](LICENSE)

在安卓手机上整理中文通知，按班组查询课表，复制或保存结果为 TXT。每条要点可以点回原文，方便核对日期、地点和适用条件。

## 快速使用

1. 从 [Releases](https://github.com/treeger250/offline-notice-schedule-android/releases/tag/v1.15) 下载 `NoticeReader-1.15.apk` 并安装。
2. 整理通知时，复制文字后点「粘贴并整理」，或用「选择文件」打开 Word、PDF、图片或纯文本。
3. 查询安排时，进入「查安排」导入文件。可以用[虚构课表](app/src/androidTest/assets/demo-timetable.png)试查 `27星图2班1组`。点按结果可核对来源，也可选择「保存为 TXT」。

## 功能和适用范围

| 功能 | 可以做什么 | 哪些情况需要核对 |
|---|---|---|
| 通告摘要 | 从中文通告提取行动、对象、时间、地点和条件，可搜索全文、查看原句或原页。 | 更正与原安排相隔较远、条件分散在多页时，可能漏项或关联有误。 |
| 办公安排查询 | 读取带清晰表头的 `.xls`、`.xlsx` 和包含表格的 `.docx`。支持姓名、班级和关键词查询，显示原表依据。 | 跨表匹配依赖可对齐的姓名、班组、日期等字段。 |
| 图片课表 | 在表头完整、网格清晰的中文课表中，用完整班组查日期、周次、星期和节次。部分可读行可列入「需核对」，并点回原图。 | 模糊、裁切、遮挡或格式差异会影响结果。模糊图片中的关键日程以原图为准。 |
| 导出 | 通过系统保存窗口写入 UTF-8 TXT。导出正文与复制结果一致。 | 选定的保存位置由安卓系统及所选文件提供程序管理。 |

应用支持 Android 6.0 及以上，图片课表的 PP-OCRv4 识别从 Android 7.0 起使用，Android 6.0 使用原有识别方式。界面可选中文、English 和日本語，摘要和课表提取面向中文材料。

## 本地处理与验证

应用内的读取、识字、摘要和查询在设备上运行，发布 APK 没有申请互联网权限。仓库中的演示和测试数据均为虚构。

1.15 是公开预览版。原有验收覆盖断网 Android 11 模拟器上的图像课表、原文核对、复制和 TXT 导出。公开包提供可重复运行的虚构样例。测试范围及命令见 [验证说明](docs/TESTING.md)。

## 从源码构建

安装 JDK 17 或 21、Android SDK Platform 35 和 Build Tools 34.0.0，并设置 `ANDROID_HOME`。首次构建需要从 Gradle、Google Maven 和 Maven Central 下载依赖。Windows 在项目根目录运行：

```powershell
.\gradlew.bat :app:assembleDebug
```

macOS 和 Linux 可用 `bash ./gradlew :app:assembleDebug`。产物为 `app/build/outputs/apk/debug/app-debug.apk`。应用源码采用 MIT 许可证，模型和库的许可另见[组件说明](docs/THIRD_PARTY.md)。

欢迎在 Issues 报告可复现的问题。请提供应用版本、安卓版本和虚构或脱敏的输入样例，避免上传个人材料。
