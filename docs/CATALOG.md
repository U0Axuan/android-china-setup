# 无需重新构建 APK 的应用目录维护

Android China Setup 使用 `catalog/apps.json` 作为**唯一需要维护的在线应用目录**。客户端每天首次启动时检查目录。成功后当日跳过自动检查，失败后至少间隔一分钟可在下次启动重试，或进入**右上角设置 → 应用目录 → 刷新应用目录**立即获取更新。网络受限时仍可查看本机上次成功缓存的数据，首次安装离线时回退 APK 内置的清单。

## 新增应用：只提交一份 JSON

可以直接编辑 `catalog/apps.json`，或者在仓库根目录运行以下命令（Windows PowerShell、macOS、Linux 均需要 Python 3）：

```powershell
python tools/catalog.py add --name "Example App" --category "网络与连接" --repo "owner/repository" --summary "一句话介绍" --snapshot "人工整理的 README 摘要。" --apk-regex "^example-universal\\.apk$"
python tools/catalog.py validate
git add catalog/apps.json
git commit -m "catalog: add Example App"
git push
```

`--repo` 为 GitHub 官方仓库 `owner/repository`；会自动补全 `homepage` 和 `readmeUrl`。通过 `--homepage` 与 `--readme-url` 可以覆盖。没有 GitHub 发行文件时，用 `--mode external` 仅展示原项目入口。

新增原作者图标时，只有确认文件是官方 GitHub 仓库内的应用图标（而非 README 徽章、截图或横幅）才使用 `--logo-path "app/src/main/res/mipmap-xxxhdpi/ic_launcher.webp"`。无法核实时**留空**；目录更新将运行 `tools/logo_audit.py`，核查文件存在、来源、栅格格式、大小和比例。不会自动拿 README 第一张图片代替 Logo。

其他可选参数：`--notice`（兼容性/风险说明）、`--risk caution`（风险警告）、`--risk high --mode external`（高风险项目仅链接）、`--apk-regex`（项目 Release 有多个 APK 时，指定官方资源的**完整文件名**）。

**不要为每次新增应用改动 MainActivity、Gradle、README 中的应用表或 APK 版本号。** 只有修改程序逻辑、主题或希望更新离线内置清单时才需要修改 APK 源码并重新签名发布。

## CI 节省

- 仅修改 `catalog/apps.json`：GitHub Actions 只运行 **Validate Online Catalog**，不调用 Gradle、不创建模拟器、不签名或发布 APK。
- 编辑 Kotlin、资源、AndroidManifest 或 APK 内置离线快照：触发原本 Android 构建与模拟器测试。
- CI 使用 Python 标准库校验重复名称、必填简介和 README 快照、HTTPS、官方仓库名、允许的安装模式以及高风险项目限制。
- App 下载在线目录后还会进行本地校验，成功后才原子替换缓存，遇到网络错误/无效 JSON 不覆盖上次有效目录。

## 应用入选要求自动核验

每次修改 `catalog/apps.json` 或审核脚本时，**Validate Online Catalog** 将运行 `python3 tools/catalog_audit.py`，逐项查询 GitHub 公开仓库信息，检查源码和许可证、公开版本发布页、近六个月维护情况以及安全扫描证据。结果在 GitHub Actions 的 **Job Summary** 中按应用列出，并通过 Warning / Error 注解提示。

- **FAIL**：已能确认仓库私有、已归档或不可用等不符合事项；仅显示警告，不阻止 CI 通过。
- **REVIEW**：缺少公开证据、接口不可用、许可证无法识别、近期缺乏有效维护证据或安全扫描结果尚不能证明无高危风险；给出警告，需人工复核，不冒充“已通过”。
- 公共接口的 Code Scanning 结果不等于完整安全报告；必须结合恶意软件检测、已知漏洞和人工核验。GitHub 以外的 GitLab / Codeberg 项目目前标记待核验。
- 本检查只依赖 Python 标准库和 GitHub API，**不会触发 Android 构建或 APK 发布**。

本地可以运行 `python3 tools/catalog_audit.py` 查看提示。自动审核只提示问题，不影响 CI 成功状态；仅在手动明确添加 `--strict` 时，已确认不符合的项目才会返回非零退出码。仓库 API 限流或网络故障只会生成待核验提示，不作为安全失败结论。

## 在线来源、权限与安全边界

目录只来自本项目 GitHub 的 `main/catalog/apps.json`，优先使用 `raw.githubusercontent.com`，失败时尝试 GitHub Contents API。HTTPS 及字段校验阻止异常地址和误配置；**网络访问 GitHub 仍可能在中国大陆受限**，因此必须保留离线兜底。

在线目录仅可修改**展示元数据**，不会修改 APK 可执行代码、系统权限或静默安装行为。直接下载安装仅适用于设置 `downloadMode: auto` 且拥有官方 GitHub Release 的普通项目；高风险提权项目只能保留外部链接。APK 下载继续遵循独立的官方 SHA-256 校验/镜像策略。

## 当前收录

当前收录项目和数量以在线清单为准。

[在线目录 JSON](../catalog/apps.json) · [提交目录修改](https://github.com/U0Axuan/android-china-setup/edit/main/catalog/apps.json)

## 特殊来源维护

- F-Droid 的项目页固定为 https://gitlab.com/fdroid/fdroidclient ，README 使用该项目 master 分支。核对 GitLab 标签和许可，安装入口仅使用 https://f-droid.org/F-Droid.apk 。保留包名 org.fdroid.fdroid，使用 external，留空 GitHub repository，禁止将 GitLab 路径拼接到 GitHub。
- Via 只收录全球版。对照 https://github.com/tuyafeng/Via 的 Download Global Version，下载 https://res.viayoo.com/v1/via-release.apk 后核验包名 mark.via.gp 和签名连续性。禁止使用中国版、通用官网、地区跳转或镜像回退。链接失效时暂停分发，待重新核验。翻译仓库不能作为浏览器开源依据。
- 为兼容旧客户端，Via 的 homepage 指向全球版 APK，readmeUrl 仅指向全球版 Google Play 详情。两项均需同步更新在线与内置目录、客户端来源校验及 tools/catalog.py，执行 validate 和 selftest。涉及包名时同时检查 AndroidManifest 的 queries。

### 项目资料和安装权限

项目简介、来源、协议状态与安装权限分开维护。详情页不得按项目名称隐藏资料。仅提供 GitHub 公开元数据的条目，主页和说明均指向用户可阅读的仓库主页，禁止把 API JSON 用作项目链接，使用 external 模式，不填写下载仓库和包名。摘要须标注来源，不能用风险提示替代简介，也不能将摘要标为作者原文。未核实协议时显示待核实。风险提示独立显示，禁止为高风险条目启用自动下载或更新。

统计数据独立于安装权限。GitHub 来源按仓库标识读取，GitLab 按项目读取，不以翻译仓库代替官方项目。真实零值显示 0，未获取显示破折号。仅展示项目不索引安装包。发现转移、归档或分叉需要复核归属。

GitHub 资料来源独立于下载权限，不能因说明地址与主页相同而跳过 README。原文节选需标记，失败时区分离线摘要与缓存。
