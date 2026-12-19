# Telegram - Login-free

免登录浏览 Telegram 公开频道的 Android 客户端。抓取 `https://t.me/s/<频道名>` 的公开网页预览，
解析出频道资料和消息列表，图片、视频、文档都能看。

> 这个 App 不是 Telegram 协议客户端。它只读公开频道的网页预览，所以能看公开图文，
> 但看不了私聊、群组发言、需要登录的内容。

[下载 APK（1.6）](release/telegram-login-free-1.6.apk)

## 功能

- 搜索频道（`@durov`、频道名，或直接粘 `https://t.me/频道/消息号`）
- 消息卡片：时间、阅读量、富文本、链接、图片、视频封面、文件
- 打开单条消息链接时直接定位到那条消息
- 「我的频道库」：把常看频道缓存在本机，离线也能翻
- 收藏、最近访问、搜索历史
- 16 套程序化壁纸、深浅主题、圆角与强调色、液态玻璃 / 毛玻璃
- 下载中心：图片、文件、APK 的下载与安装
- 代理：http / https / socks5，可测试连通性
- 无账号、无上传，所有设置只存在本机

## 构建

需要 JDK 17+、Android SDK（compileSdk 34）。

```bash
export ANDROID_HOME=/path/to/android-sdk
./gradlew assembleRelease
```

产物在 `app/build/outputs/apk/release/`。

没有配置签名时会用 debug key 签名，方便直接编译；要正式签名请复制
`keystore.properties.example` 为 `keystore.properties` 并填入自己的密钥
（该文件已被 git 忽略）。

## 源码结构

| 文件 | 作用 |
|---|---|
| `TgParser.java` | t.me 公开预览的 HTML 解析（频道资料、消息、图片、视频、文档），不依赖 Android，可在桌面 JVM 上单测 |
| `Net.java` | HTTP 封装，统一走用户配置的代理，手动跟随跳转 |
| `LocalStore.java` | 内置频道库（SQLite）：频道表 + 消息表 |
| `RemoteSource.java` | 自建服务器 `tgchan_server.py` 的兼容实现 |
| `MainActivity.java` | 全部界面：首页、频道页、消息卡片、设置、个性化、下载中心、我的 |
| `BaseActivity.java` | 主题、通用控件、图片加载与缓存 |
| `Backgrounds.java` | 壁纸与玻璃拟态面板 |
| `Glyph.java` / `Toggle.java` | 手绘图标与开关 |
| `Prefs.java` | 设置项读写 |
| `MiniProvider.java` | 下载文件交给系统安装器 / 查看器的安全桥接 |

## 关于原版的后端

原版 App 可以选填一台自建服务器（源码里叫 `tgchan_server.py`），接口是：

```
GET    /healthz                              探活
GET    /api/ping                             探活
GET    /api/channels?q=                      频道列表
GET    /api/channel/{user}?limit=&before=    频道消息
GET    /api/tg?path=                         代理转发 t.me 页面
DELETE /api/admin/channel/{user}             删除频道（需要 X-Admin-Token）
       /admin                                网页管理端
```

本仓库把「我的频道库」做进了 App 内部（SQLite），不再依赖任何外部服务器，
同时保留了对原服务器的兼容入口（设置 → 自建频道服务器）。

## 已知限制

- 只支持公开频道的网页预览。频道关闭预览、或内容需要登录时看不到。
- Telegram 的文件直链本身需要登录，所以「解析直链」对多数文件会失败，
  App 里会提示复制消息链接到 Telegram 里另存。
- 私有链接 `t.me/c/...` 会被识别并提示需要登录。

## 说明

原版 APK 只有 `classes.dex`，没有源码；本仓库是按其行为逆向重写的实现。
原作者署名为 FGandluc，致谢残念「雨落」的思路贡献。
