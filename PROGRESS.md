# v0.8.0 进度

已核对 iDroid 的官方 AndroidManifest.xml 和 MyGoolApk 的 nsgo.yaml，确认 Android 包名及正式发行包。基线为 v0.7.4。验收范围见 TASKS.md。

已实现 26 项目录、已知版本快照和按需刷新、定向包名查询、前台恢复时重查、安装包身份核对和自适应图标。两份目录一致；本地目录验证和 CLI 自检通过。Android 构建、Lint、单测、双系统安装与更新回归交由 PR CI 验证。

Android 11 与 15 的原有 83 项 UI 检查均已通过。新增安装状态测试首次因 CI 主机没有预设调试密钥而中断；已改为每次生成临时测试密钥，等待复验。
