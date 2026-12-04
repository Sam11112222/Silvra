# 银映 Silvra

**简体中文** | [English](README.en.md)

适用于 Android 9.0 及以上（minSdk 28）的手机应用，包名 `xyz.sam1112220.silvra`。无需账号、无需登录、没有功能开关：安装后即可使用全部功能。最新安装包：[Releases](https://github.com/Sam11112222/Silvra/releases/latest)。

`silvra-core/` 是共享的 Kotlin 库（SMB / AList 访问、扫描、配置文件、播放器、遥控协议、应用内更新）。同一模块也存在于 Silvra-TV 仓库中，修改时请保持两份一致。

## 功能

- **首次启动**：欢迎页 → 添加 SMB / AList 媒体库（含连接测试）→ 可选 API → 首次扫描、剧集识别、补全海报，并把 `silvra-library.json` 上传到每个媒体库根目录。上传失败只会提示、不会阻塞；本地保留副本，下次同步时重新发送。
- **媒体库**（类似 VidHub 的布局，Material 3）：首页分组、带季标签和剧集列表的详情页。
- **剧集识别**：一个文件夹即一个节目。可选接入兼容 OpenAI 的 AI 接口（Base URL、Key、可选模型名，内置只输出 JSON 的提示词），失败时退回内置本地规则；无法识别的文件保留原始文件名。结果写入 `silvra-library.json`（与服务器上的副本合并、原子替换，损坏的文件保留为 `silvra-library.json.corrupt`）。
- **海报**：通过 TMDB 查找缺失的海报并上传到影片文件夹（`poster.jpg` 或 `<视频名>-poster.jpg`，文件名已清理），两个电视应用都能只读显示。
- **文件管理**：浏览 SMB 与 AList；新建文件夹、上传、替换、重命名、删除。AList 使用其自身 API（`/api/fs/put` 搭配 `As-Task: false`、`/api/fs/mkdir`、`/api/fs/rename`、`/api/fs/remove`），挂载在 AList 中的网盘（123 云盘等）也可通过它操作。限流、只读盘和权限错误都会给出易懂的提示。
- **搜索**：搜索所有媒体库（标题、原名、文件夹、文件名，Android 10 以上支持拼音），AList 开启索引时同时使用其服务端搜索。
- **播放器**：Media3 + Jellyfin FFmpeg 音频解码（DTS、DTS-HD MA、TrueHD、AC3、E-AC3、MLP、FLAC、Opus），LibVLC 软件解码视频（MPEG-2 等），立体声缩混并带响度均衡与对白增强，可实时切换音轨和字幕。
- **多线程下载加速**（设置 → 多线程播放加速，默认关闭）：像下载工具一样，用 2–64 个连接同时分段拉取 HTTP/HTTPS 在线视频（含 AList 的 `/d/` 链接与网盘直链）。本地 127.0.0.1 代理先用 `Range: bytes=0-0` 探测，服务器不支持分段或文件过小时直接播放；每个线程独立的 HTTP/1.1 连接，按 1–2 MB 分块、按顺序交给播放器，预读缓冲最多 32–64 MB（随内存调整），拖动进度时取消旧的请求；遇到 429 / 503 / 超时按指数退避重试。SMB 与本地文件不经过它。线程数过高可能增加服务器负载或触发限流。
- **软件设计风格**（设置 → 软件设计风格）：Google Pixel（Material 3，默认）或 iOS 27 液态玻璃（实时模糊的悬浮玻璃底栏与顶栏、光学边缘高光、环境光晕、玻璃遥控按键与弹簧动画、玻璃对话框）。Android 12 以上使用真实模糊（Haze / RenderEffect），更早的系统使用半透明玻璃；Android 13 以上增加 AGSL 镜面高光。切换后立即生效。
- **字幕**：优先使用视频旁的外挂字幕；其次搜索 OpenSubtitles（文件哈希、标题、季 / 集）与射手网（Assrt）；可筛选简体 / 繁體 / 双语 / English；按哈希匹配、剧集匹配、语言、发布名、格式与热度排序；自动选择最佳结果；一键下载到缓存，可选保存到视频旁；支持时间轴偏移。规格中的 SubDL 尚未接入。
- **电视遥控**（Kore 风格）：每次打开都从设备选择页开始。「已配对设备」按最近使用排序，一点即连并显示「正在连接...」；电视关机或 IP 变化时给出清晰提示，可重试、修改地址或重新配对；长按或 ⋮ 可重命名、修改地址、重新配对、取消配对。「配对新设备」随时可用（局域网自动发现、手动输入 IP、6 位配对码），重复配对会更新原记录而不会产生重复项。遥控界面顶部的「切换设备」可随时回到设备列表。支持播放 / 暂停、进度条、±10/30 秒、上一集 / 下一集、音量与静音、音轨与字幕、方向键、确认、返回、主页、菜单、信息，并通过 WebSocket 实时显示标题与进度。「在电视上播放」会发送 AList 的 `/d/` 链接，或以 `smb://`（电视自己的共享）发送 SMB（只需登录一次），也可经由本机的局域网代理播放；外挂字幕会一并发送（SMB 时以内嵌文本发送）。
- **Cloudflare 优选 IP**（设置 → Cloudflare 优选 IP）：标记为「位于 Cloudflare 代理之后（橙色云朵）」的 AList / OpenList 服务器会通过选定的 Cloudflare 任播 IP 连接。自定义的 OkHttp `Dns` 只对这些域名返回该 IP（URL、TLS SNI、证书校验和 `Host` 仍使用原域名；302 跳转目标及其他所有域名使用系统 DNS）。自动优选会测试 Cloudflare 公布地址段的抽样以及你自己的 IP / CIDR（也可从网址导入列表）：TCP 丢包与延迟、在服务器所用端口（443 / 8443 / …）上以服务器域名进行 TLS 握手、可选的下载测速，最后通过选出的 IP 端到端验证你的服务器确实经由 Cloudflare 应答。ExoPlayer 使用同一个客户端串流，LibVLC 经由本地代理。清除后恢复系统 DNS。
- **关于**（设置底部的 Material 3 卡片）：名称与版本、开发者：Sam (Sam1112220)、博客与哔哩哔哩链接（用浏览器或哔哩哔哩应用打开，也可复制）。

## 构建

环境要求：JDK 17、Android SDK platform 34（在 `local.properties` 中设置 `sdk.dir=…`，或设置 `ANDROID_HOME`）。

```powershell
$env:JAVA_HOME = "C:\path\to\jdk-17"
.\gradlew.bat :core:testDebugUnitTest :app:testDebugUnitTest :app:assembleRelease
```

输出：`app/build/outputs/apk/release/Silvra-Mobile-v<版本号>-release.apk`。

## 签名

只有使用相同密钥签名的安装包才能覆盖安装更新。发布构建会读取 `keystore.properties`（已被 git 忽略；可复制 [`keystore.properties.example`](keystore.properties.example)），并使用其中指定的密钥库。请把 `.jks` 文件及其密码保存在仓库之外并做好备份：一旦丢失，用户必须先卸载才能安装新版本。没有 `keystore.properties` 时，发布构建会退回使用本机调试密钥，因此新克隆的仓库也能直接构建（但这样的安装包无法更新已发布的应用）。

## 应用内更新（GitHub Releases）

设置 → **检查更新** 会显示已安装的版本（`当前版本: vX.Y.Z`），并检查本仓库的最新发布版本；应用每次启动后也会静默检查一次。当 `tag_name` 比已安装的 `versionName` 新时，会提示 **立即更新** / **稍后再说**，实时显示下载进度（`正在下载更新... XX%`）下载 `.apk` 附件，确认它是本应用完整且 `versionCode` 更高的安装包，然后打开系统安装程序（通过 FileProvider 的 `content://` URI；Android 8 以上会先请求允许安装未知应用）。

更新来源在 [`app/src/main/java/xyz/sam1112220/silvra/UpdateConfig.kt`](app/src/main/java/xyz/sam1112220/silvra/UpdateConfig.kt) 中设置：`GITHUB_OWNER`、`GITHUB_REPO`，以及供无法直连 GitHub 的网络使用的可选前缀 `API_MIRROR` / `DOWNLOAD_MIRROR`。仓库必须保持**公开**，才能在不使用令牌的情况下调用 API。

### 发布新版本

1. 同时提高 `app/build.gradle.kts` 顶部的 `appVersionName` **和** `appVersionCode`（Android 只会安装 `versionCode` 更高的版本；更新程序用标签与 `versionName` 比较）。
2. 使用发布密钥构建（见「签名」）：`.\gradlew.bat assembleRelease`。
3. 创建发布版本并附上安装包；标签必须是 `v` + `versionName`：

```powershell
gh release create v1.0.1 "app/build/outputs/apk/release/Silvra-Mobile-v1.0.1-release.apk" --repo Sam11112222/Silvra --title "v1.0.1" --notes "更新内容"
```

发布说明会作为应用中显示的 **更新日志**。草稿和预发布版本会被更新程序忽略。

## 相关仓库

- [Silvra](https://github.com/Sam11112222/Silvra) — 手机应用（Android 9+）：媒体库管理、海报补全、电视遥控。
- [Silvra-TV](https://github.com/Sam11112222/Silvra-TV) — Android TV 应用（Android 9+）。
- [Silvra-TV-Legacy](https://github.com/Sam11112222/Silvra-TV-Legacy) — 适用于 Android 4.4+ 的 Android TV 应用。

整套应用的规格说明（英文）：[`docs/PROJECT_SPEC.md`](docs/PROJECT_SPEC.md) 与 [`docs/PROTOCOL.md`](docs/PROTOCOL.md)。
