# LibrePods Pro 3 测试版

**[下载 Android 测试版 APK（58.7 MiB）](https://github.com/plac1duS/librepods/releases/download/v1.0.10-pro3.1/LibrePods-Pro3-test.apk)** · [版本说明与 SHA-256 校验值](https://github.com/plac1duS/librepods/releases/tag/v1.0.10-pro3.1)

适用于 **Android 13 及以上**。这是独立包名的 Debug 测试版，可与原版并存。建议同一时间只运行一个版本。

从充电盒里取出 AirPods Pro 3，手机显示已连接，**心率却测不到、头部预览不动，或锁屏通知偶尔不播报**？这个 Android 分支针对这些问题改进了重连和重试机制，还支持只朗读指定应用的通知。

基于 [beidaoc/librepods 的 v1.0.10 代码](https://github.com/beidaoc/librepods/tree/cbc407c209bfb7763c68104788b35bd8702d75ea) 修改，属于非官方测试版。

[只播报指定应用](#只播报指定应用) · [小米手机设置](#小米手机设置) · [构建测试版](#构建测试版) · [原项目说明（English）](./UPSTREAM.md)

## 这个版本改了什么

| 功能 | 改动 | 在哪里用 |
| --- | --- | --- |
| 心率 | 等耳机连接就绪再开始测量。首个读数迟迟不来，或采样中途停住时，自动重试。 | 耳机主页 → 心率 |
| 头部手势 | 重连后恢复仍在使用的姿态数据，减少测心率和查看头部预览时互相干扰的情况。 | 耳机主页 → 头部手势 |
| 锁屏播报 | 耳机重连后尝试恢复通知监听。语音引擎启动超时或播放失败时重试，朗读前再次检查锁屏状态和音频输出。 | 设置 → 通知播报 |
| 应用筛选 | 新增白名单和黑名单，两份名单分别保存，支持按应用名或包名搜索。 | 设置 → 通知播报 → 播报应用 |

## 只播报指定应用

例如，只想听微信和钉钉的消息，可以这样设置。

1. 在 LibrePods 里点右上角齿轮，进入 **通知播报**。
2. 打开 **锁屏时播报通知**，在系统里授予测试版 **通知使用权**。
3. 点 **播报应用 → 白名单**，搜索并勾选微信、钉钉，点 **确定**。
4. 戴好耳机并锁屏，等一条新消息。解锁时不会朗读。

选择 **黑名单** 可以跳过指定应用。选择 **全部符合条件的应用** 可以取消应用筛选。**白名单为空时不会播报任何通知。**

名单只控制哪些通知会被朗读，不改变 Android 授予应用的通知读取权限。即使来自白名单应用，机密、常驻和媒体等通知也会跳过。

## 小米手机设置

**重启后耳机能听歌，却没有播报？** 在小米 14 上，我们观察到系统保留了通知使用权，但拦截了通知监听服务的后台启动。

1. 在手机系统设置中搜索 **后台自启动**，允许 **LibrePods Pro 3 测试版** 自启动。
2. 确认测试版仍有 **通知使用权**。如果仍然没声音，重新打开应用，关闭再开启测试版的通知使用权，然后锁屏测试。

**心率一直显示“正在检测…”？** 先确认耳机已连接并戴好。如果应用提示缺少本机蓝牙地址，在手机的“状态信息”里找到手机自身的蓝牙地址，填到 LibrePods 的 **设置 → 本机蓝牙地址**，再开启测量。请勿填写耳机地址或 Wi-Fi 地址。

## 实测结果

测试设备为 **小米 14 · Android 17 · AirPods Pro 3**。

- **耳机回盒再连接后**，重新开启心率可以连续收到读数。应用内预览能跟随转头，耳机能播报锁屏测试通知，解锁时同类通知被跳过。
- **手机重启期间**，LSPosed 模块保持启用。开启小米后台自启动并重新连接通知监听服务后，播报恢复。

尚未验证关闭 LSPosed 时的表现、再次重启后的自启动效果，以及 Android 系统空间音频的头部追踪。

本次 [Android 改动](https://github.com/plac1duS/librepods/commit/6c026233b5564f53795067aebfb48394bdcc2466) 通过了 175 项单元测试。

## 构建测试版

从本仓库源码构建可与原版并存的 APK。准备 JDK 21、Android SDK 37、NDK `30.0.14904198` 和 CMake `3.22.1`，在仓库根目录执行以下命令。

```sh
cd android
./gradlew -PsideBySide=true :app:assembleFossDebug :app:testFossDebugUnitTest
```

Windows PowerShell 下将 `./gradlew` 换成 `.\gradlew.bat`。生成的文件在 `android/app/build/outputs/apk/foss/debug/app-foss-debug.apk`。

> [!NOTE]
> 测试版包名为 `me.kavishdevar.librepods.pro3test`。与原版并存时，建议只运行一个版本，以免同时连接耳机。APK 内含 LSPosed 模块，Root 管理器使用的 ZIP 另行构建。本次实测没有刷入 ZIP。

## 项目来源与许可

感谢 [LibrePods](https://github.com/librepods-org/librepods) 和 [beidaoc 的 Android 分支](https://github.com/beidaoc/librepods)。[原项目说明](./UPSTREAM.md) 保留了上游功能表、下载链接、贡献者和商标声明，其中的下载链接指向上游版本。

本分支采用 [GPL-3.0 或更高版本](./LICENSE)。AirPods 是 Apple Inc. 的商标，本项目与 Apple 无隶属关系。
