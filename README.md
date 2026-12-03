# Tsukiyo（月夜）

<p align="center">
  <img src="docs/icon.png" alt="Tsukiyo 图标" width="160" />
</p>

一个基于 [asmr.one](https://www.asmr.one/) 的开源安卓客户端。采用原生 Kotlin 与 Jetpack Compose 开发，专注于同人音声（ASMR）的浏览、搜索、在线播放与离线下载，提供贴合移动端的操作体验与稳定的流媒体播放。

## ✨ 功能特性

- **浏览与搜索**：支持按入库日（默认）/发售日/下载量/评分等排序浏览，首页与搜索结果均支持每页 40 部显式翻页与跳页；支持关键词搜索及标签、社团、声优、时长、评分、价格、销量、年龄、语言等多维正选/反选筛选；标签检索兼容当前显示语种、多语种译名与历史曾用名，搜索页内置「仅带字幕」快捷切换
- **作品详情**：顶栏长标题支持原文与译文自动滚动显示，RJ 号支持原位一键复制，支持文件树浏览与字幕/图片/PDF 预览、标记进度（想听/在听/已听/重听/搁置）、评分与纯文字评论、语言版本一键切换，以及带骨架占位的相似作品推荐
- **智能路径**：打开作品时自动定位到**正片目录**，并在正片范围内按「含/不含效果音 → 音频格式优先级 → 多语种目录语言偏好」选择进入目录；未标注作品默认视为含效果音，自动避开特典、附赠、试听、杂谈、注意事项等非正片目录与纯音效素材目录，并支持嵌套正片自动穿透外层引导壳
- **在线播放**：基于 Media3 / ExoPlayer 的后台播放与系统通知栏控制，支持播放队列、快进快退、音量调节、音质切换（流畅/高音质）与定时停止；内置 3 分钟内存后向缓冲与 200 MB 本地磁盘流式缓存（`SimpleCache`），快进、快退及长距离回拖均流畅响应
- **字幕**：自动匹配并渲染 LRC / WebVTT / SRT 字幕（全名/基名/语言后缀多档匹配，完整支持单时间戳多行台词与同时间戳双语合并），播放页长按字幕按钮可手动指定字幕，支持本地字幕加载
- **翻译**：作品标题、文件名、预览文本与字幕均可译为简体/繁体中文；简繁互转走本地 OpenCC 词典与 ICU 规则，日文等默认直连微软 Edge 免费在线翻译（免配置 API Key、无敏感词审查），也可切换至 OpenAI 兼容端点（DeepSeek / Qwen / Kimi / GLM / 自建 Ollama 等），支持自定义系统提示词（`{{target}}` 占位符、自动保存与恢复默认）及双引擎生效的自定义术语表
- **离线下载**：多任务后台下载（并发队列、断点续传、通知栏进度），按作品分组管理；支持单文件/整作品导出到本地目录并内嵌封面与歌词，支持本地播放与文本/图片预览
- **播放列表与收藏**：支持创建、编辑、删除播放列表，按 RJ 号批量导入及复制分享链接；「我的收藏」聚合已标记进度、评分或评论的作品
- **标签收藏**：支持收藏常用**标签 / 社团 / 声优**，可在收藏管理页、作品详情页与搜索页快捷添加并一键发起筛选
- **历史记录**：本地记录最近浏览的作品（上限 200 条），支持按标题、社团、声优与 RJ 号实时搜索、长按单条删除与一键清空
- **本地个性化推荐与个性化设置**：独立的「本地个性化推荐」设置页，支持登录后覆盖首页推荐作品、作品详情页相似作品三态来源（仅官方 / 无结果补全［默认］/ 始终本地）及高口碑优先筛选；结合收藏进度权重、个人评分、播放列表与收藏标签/声优/社团，通过全站标签 IDF 抑制、贝叶斯质量分与 MMR 多样性重排在本机完成计算并自动失效刷新；另提供深浅主题切换、标签语言切换、镜像并行测速择优与应用内版本更新

## 📥 下载安装

从 [Releases](../../releases) 页面下载最新版 `Tsukiyo-v1.5.1.apk`，安装时允许「未知来源」即可。

> 当前版本为 `v1.5.1`（`versionCode 14`），支持 Android 7.0（API 24）及以上系统。

## 🗒 更新日志

### v1.5.1 主要变更

- **本地个性化推荐与相似作品补全**：新增独立「本地个性化推荐」设置页，支持登录状态下覆盖首页推荐作品、作品详情页相似作品三态来源（「仅官方 / 无结果补全［默认］/ 始终本地」）与高口碑优先筛选；基于收藏进度分权重、评分、播放列表与收藏标签/声优/社团构建本地画像，结合全站标签 IDF 抑制、贝叶斯质量分与 MMR 多样性重排，并支持自动静默刷新、偏好变更自动失效与手动刷新轮换。
- **OpenAI 兼容翻译自定义提示词**：OpenAI 兼容页支持自定义系统提示词（`{{target}}` 占位符、自动保存、二次确认恢复默认与缓存隔离），自动附加结构化字幕 JSON 协议与术语表。
- **快退流畅度与音频流式缓存**：ExoPlayer 新增 3 分钟内存后向缓冲与 200 MB 本地磁盘流式缓存，显著改善在线播放快退与长距离回拖卡顿，并联动「清理缓存」。
- **多项体验与缺陷修复**：完整支持 VTT / SRT / LRC 多行字幕显示与翻译；修复标签中文检索缓存污染与社团/字幕筛选体验；相似作品复用首页骨架占位 UI；修复仅评论不评分显示 0 星的问题；修复从作品详情页返回首页、收藏、播放列表与历史页时回顶的问题。

完整历史版本记录请参阅 [CHANGELOG.md](CHANGELOG.md) 或 [GitHub Releases](../../releases)。

## 🔨 从源码构建

### 环境要求

- JDK 17
- Android SDK（`compileSdk 36` / `build-tools 36`）

### 配置 Android SDK 路径

首次构建前，在项目根目录创建 `local.properties`（已被 `.gitignore` 忽略）指定 SDK 路径：

```bash
echo "sdk.dir=$HOME/Library/Android/sdk" > local.properties   # macOS
# echo "sdk.dir=$ANDROID_HOME" > local.properties             # Linux / CI
```

### 构建调试版

调试版无需任何签名配置，可直接构建并运行单元测试：

```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug
```

### 构建发布版

发布版签名配置不包含在仓库源码中。可复制根目录下的 `keystore.properties.example` 为 `keystore.properties` 并填入签名信息：

```properties
storeFile=app/release.keystore
storePassword=<keystore_password>
keyAlias=tsukiyo
keyPassword=<key_password>
```

如需生成新的签名密钥，可执行以下命令（密码与 `keystore.properties` 保持一致）：

```bash
keytool -genkeypair -v \
  -keystore app/release.keystore \
  -alias tsukiyo -keyalg RSA -keysize 2048 -validity 10950 \
  -dname "CN=Tsukiyo, OU=App, O=zyakusen, L=Tokyo, ST=Tokyo, C=JP"
```

随后执行发布版构建：

```bash
./gradlew assembleRelease
```

- 未配置 `keystore.properties` 时，`assembleRelease` 会输出未签名的 `app/build/outputs/apk/release/app-release-unsigned.apk`，可用于本地验证编译与 R8 混淆结果。
- CI 环境支持通过环境变量注入签名配置：`TSUKIYO_STORE_FILE`、`TSUKIYO_STORE_PASSWORD`、`TSUKIYO_KEY_ALIAS`、`TSUKIYO_KEY_PASSWORD`。
- 所有 `*.keystore`、`*.jks` 与 `keystore.properties` 均已加入 `.gitignore`。请妥善备份自有发布密钥，若更换密钥将无法对已安装的旧版本进行覆盖升级。

## 🛠 技术栈

- **语言**：Kotlin
- **UI**：Jetpack Compose（Material 3）+ Navigation Compose
- **播放**：Media3（ExoPlayer + SimpleCache）
- **网络**：Retrofit + OkHttp + Gson
- **本地存储**：Room + SharedPreferences
- **下载**：WorkManager
- **图片加载**：Coil

## 🔐 权限与隐私

应用申请以下权限：

| 权限 | 用途 |
| --- | --- |
| `INTERNET` / `ACCESS_NETWORK_STATE` | 访问 asmr.one 接口、音频 CDN 与在线翻译服务 |
| `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | 后台音频播放 |
| `FOREGROUND_SERVICE_DATA_SYNC` | 后台离线下载 |
| `POST_NOTIFICATIONS` | 播放控制与下载进度通知（Android 13+） |
| `WAKE_LOCK` | 播放期间保持唤醒 |
| `REQUEST_INSTALL_PACKAGES` | 应用内更新下载完成后调起系统安装器 |
| `WRITE_EXTERNAL_STORAGE`（仅 Android 9 及以下） | 保存图片到相册 |

**隐私说明**：应用不收集、不上传任何个人信息；账号凭证仅保存在本机（不参与云备份与换机迁移）。本地个性化推荐的偏好画像构建与候选重排完全在本机完成；流媒体音频缓存仅保存在应用本地缓存目录（上限 200 MB，可在「设置 → 清理缓存」中清除）。作品与音频数据均直接来自 asmr.one 官方接口，本项目与其无任何隶属关系；主动点击翻译时，仅将待译文本由本机直连发往所选翻译服务（微软 Edge 或自配 OpenAI 兼容接口）。

**关于明文 HTTP**：应用在网络层默认**强制 HTTPS**，API 镜像、封面、音频下载与更新检查均只走 `https://`（含服务端重定向也会逐跳拦截），避免凭证与内容在公共网络上明文传输。若使用局域网自建翻译服务（如 Ollama），可在「设置 → 翻译 → 翻译设置」中手动开启「允许 HTTP 地址」（仅对翻译接口生效，默认关闭）。

## 📄 许可证

本项目使用 [MIT License](LICENSE)。

## 📮 联系方式

- GitHub：[zyakusen](https://github.com/zyakusen)
- 问题反馈：请在 [Issues](../../issues) 提交

---

*Tsukiyo（月夜）仅用于个人学习交流，请遵守 asmr.one 的使用条款与当地法律法规。*
