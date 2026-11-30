# 只读真机验证 — 2026-10-14

通过已授权 USB 设备执行 desktop/test/LiveReadProbe.java，使用实际 LogLens 采集代码，API 36 / Android 16。

- Protobuf：实际 exec-out 通道解码成功。
- 初次观察 4973 条，暂停时缓存 12540 条，恢复后 12583 条。
- 暂停结束实际采集进程，暂停期间缓存稳定。
- 恢复后 0 个重复记录身份；模拟重复源记录测试同时验证保留原始出现次数。
- screencap PNG 实际二进制解码：720×1604。
- 手机日志正文和截图未保存。仅保存统计。

先前只用模拟程序未暴露两个问题：jdwp CLI 无输出时持续等待；shell 二进制输出发生换行变化。现以 ADB track-jdwp 第一帧快照取进程列表，Protobuf 用 exec-out。命令分支可参考 [AOSP adb commandline](https://android.googlesource.com/platform/packages/modules/adb/+/refs/heads/main/client/commandline.cpp)；具体故障来自本机/真机实测，不推断所有设备均相同。

此验证不覆盖 GUI 操作、真机清除/终止/Crash、录屏与触摸设置、无线配对、Shizuku 或 Android APK。

用户提供 D:\arc-billiards 作为源码目录，已确认是微信小游戏（project.config.json、game.json、JavaScript），没有 Android 构建文件或 R8 mapping.txt。已关联源码设置，支持 JS/TS 的文件、行、列定位；微信 AppID 不作为 Android applicationId。自动 Android 项目包名、Gradle 变体/映射识别仍未实现。
