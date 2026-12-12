# v0.8.0 发布记录

2026-12-11 发布。PR #8 已合并，两份应用目录均为 26 项。新应用为 iDroid 和 MyGoolApk。版本比较、包名查询、更新操作及包名核对已上线，应用和仓库使用新图标。

- [PR #8](https://github.com/U0Axuan/android-china-setup/pull/8) 的构建、单元测试、Lint、目录校验均已通过。
- [Android 11 / 15 模拟器](https://github.com/U0Axuan/android-china-setup/actions/runs/48741963392) 各通过 83 项原有界面检查，并验证安装旧版显示“更新”、安装同版显示“已是最新版”。
- [正式签名与升级验证](https://github.com/U0Axuan/android-china-setup/actions/runs/48801344112) 在两个系统上通过 v0.7.4 → v0.8.0 覆盖安装与官方 APK 下载校验。
- [v0.8.0 发布页](https://github.com/U0Axuan/android-china-setup/releases/tag/v0.8.0) 提供签名 APK 及 SHA-256 校验文件。

版本号取自上游发布或已有快照。对缺少发行版本或版本格式不可比较的项目，保留已安装状态。本次验证使用模拟器。

v0.8.1 已实现 27 项目录、按项目显示下载任务与安装操作、紧凑 Star 数、osu! 正式版比较及预览渠道。已增加 API 35 实际 osu! APK 下载检查。

2026-12-12，v0.8.1 正式版发布。PR #9 的 Android 11/15 完整回归通过，验证旧版应用更新后在原行显示安装，以及 osu! tachyon 官方 APK 下载和包名校验。正式签名包在两个系统上通过 v0.8.0 覆盖升级及应用行安装入口验证。

v0.8.2 已实现目录下架、按顺序下载更新、主版本提醒、语言切换、GitHub Star 入口和公告缓存。待 CI 核对构建及 Android 11 / 15 回归。

2026-12-12，v0.8.2 正式发布。PR #10 通过目录检查、单元测试、Lint 和 Android 11 / 15 回归。正式签名流水线在两套模拟器上通过 v0.8.1 覆盖升级。英语覆盖主要界面，目录简介与上游 README 保留来源内容。

v0.8.3 已实现四个条目和首页操作改动，目录校验与 CLI 自检通过，待 Android 11 / 15 CI 与签名升级验证。
