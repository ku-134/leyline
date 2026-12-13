# 地脉直连 · Leyline

把手机变成一台**只认自己人**的局域网文件站。

v4 起，服务端不再依赖外部 Python 进程：整套 HTTP 服务用 Java 重写，直接跑在 App 里。一个 APK 同时是节点和客户端，抽屉里点一下「本机节点」，手机就开始对外提供文件站。

原来的 Python 版仍然保留在 `server/`，需要常驻守护、或者想在没有 App 的机器上跑，继续用它就行。

## 组成

```
app/
  build.sh                     手动构建（aapt2 → javac → d8 → zipalign → apksigner，不依赖 Gradle）
  src/main/AndroidManifest.xml
  src/main/java/com/halvamazd/voidcloud/
    MainActivity.java          原生四页：主页 / 节点 / 日志 / 我的
    CloudServer.java           Java 版服务端（ServerSocket + 线程池，零第三方依赖）
    ServerService.java         前台服务 + 唤醒锁，负责常驻
    WorldTree.java             世界树自绘与四态动画
    IconView.java              24 栅格手绘图标
    Widgets.java               辉光 / 信号格 / 脉冲点
    Ui.java                    色板与视觉规范
  src/main/assets/cloud_page.html   文件站前端（由 App 自己发出来）

server/                         Python 版服务端（可独立运行）
  cloud_server.py
  cloud_page.html
  run.sh
```

## v4.2 做了什么

- **设备标识**：`/api/ping` 带上稳定的 `device` id，同一台机器的回环地址、局域网地址、多端口只算一个节点；请求头也带 `X-VoidCloud-Device`
- **本机 IP**：开启本机节点后主页显示真实的局域网地址（如 `192.168.2.210:8080`），不再是 `127.0.0.1`
- **宽屏适配**：内容与顶栏限制在 760dp 内居中，悬浮底栏最宽 460dp 居中，不再在平板上拉满整行

## v4.1 做了什么

- **服务端内置**：`CloudServer` 覆盖 `ping / handshake / auth / info / list / search / sig / resolve / stat / dl / raw / thumb / upload / mkdir / newfile / rename / delete / copy / move / write / dlzip`
- **一套口径**：口令「世界树」、HMAC 签名的会话与下载票据、探针头，与 Python 版保持一致，老客户端不用改
- **本机节点**：抽屉一键开关，前台服务常驻；8080 被占会自动往后找端口，界面显示实际端口
- **权限**：Android 11+ 需要「所有文件访问权限」，App 内有引导页；授权返回会自动重启服务端，没有权限时 `/api/list` 直接报错而不是假装空目录
- **顶栏**：状态栏一体化，标题与刷新/菜单固定在顶部，不再跟着页面滚动
- **底栏**：悬浮胶囊，选中项玉色圆角底；进入文件站时自动收起
- **文件站**：Web 端底部操作栏同样改成悬浮式，列表底部留白，不会被挡
- **过渡**：切页淡入上浮、页签回弹、弹层缩放、按钮按压反馈

## 协议

| 步骤 | 请求 | 说明 |
| --- | --- | --- |
| 探针 | `GET /api/ping` + 请求头 `X-VoidCloud-Probe: nahida` | 不带这个头一律 404 |
| 握手 | `POST /api/handshake` + 同上请求头 | 返回一次性 `challenge`，180 秒有效 |
| 验证 | `POST /api/auth` `{"challenge":"...","pass":"世界树"}` | 通过后下发 `vc=<过期时间>.<签名>` Cookie（7 天） |
| 使用 | 页面 / `/api/*` / `/raw` / `/thumb` | 会话期内正常访问，无票一律 403 |

下载仍然先换一次性直链：

- `GET /api/dl?path=<相对路径>[&inline=1]` → `{"url":"/dl/<过期时间>.<签名>/<文件名>?p=<路径>"}`
- 6 小时有效、可反复访问，支持多段 Range 与 HEAD；改路径签名失配 → 403，服务重启不会让旧链接作废

## 启动

用 App：

1. 安装 `app` 构建出的 APK
2. 打开抽屉 → 「本机节点」
3. 首次会要求「所有文件访问权限」，去系统设置打开后返回
4. 起来后自动连接 `127.0.0.1:<端口>`，主页按钮变成「进入文件站」

用 Python：

```sh
python3 server/cloud_server.py
# 默认根目录 /sdcard，端口 8080，监听 0.0.0.0
# 可选：CLOUD_ROOT=/sdcard CLOUD_PORT=8080
```

## 构建

```sh
sh app/build.sh
# 产物 app/VoidCloud.apk，版本号在脚本里改
```

## 说明

- 仅设计为局域网使用，不打算暴露公网
- targetSdk 34，minSdk 24
- 服务端要读 `/sdcard`，Android 11+ 必须授予「所有文件访问权限」，这是系统限制，不是应用能绕过的
- Python 版需要 Python 3.8+，可选 Pillow（有就生成缩略图）
## 更新日志
- **v4.2.4**：底栏拖动时按格判定，落到非当前页即触发一次轻震；图标下文字居中并加大到 11.5sp；当前页保留 34% 淡高亮；拖动时滑块放大 1.14 倍溢出导航条，呈悬浮感。
- **v4.2.3**：修正中心判定导致的「主页永远选不到」，改为按滑块左边缘吸附；拖动时取消进行中的动画，不再和手指打架；横滑也会有上移反馈。
- **v4.2.1**：修复 Java 版服务端下载票据解析（split 按次数 vs 按元素），下载不再 403。

## 预埋设置项（暂无设置页，代码可直接读写）
| 键 | 类型 | 默认 | 说明 |
|---|---|---|---|
| `tab_haptic` | bool | true | 底栏拖动经过新页面时是否轻震 |
| `skip_pass` | bool | true | 连接节点时跳过口令弹窗，自动用下一条口令握手；失败了再弹窗让人改 |
| `pass_phrase` | string | 世界树 | 自动握手用的口令 |

对应入口：`MainActivity.setTabHapticEnabled/isTabHapticEnabled`、`setSkipPassEnabled/isSkipPassEnabled`、`setPassPhrase/getPassPhrase`。

服务端口令：Java 版目前写死在 `CloudServer.PASS`；Python 版可用 `CLOUD_PASS` 环境变量改，两边协议一致。

- **v4.3.0**：新增口令跳过策略（默认自动尝试「世界树」，失败回落到弹窗并预填）；设置项预留。

## 与 App 的兼容（2026-12-12 对齐）
App 与 Python 服务端说同一套协议，可以混用：App 连 Python 节点、App 的 Java 节点被别的 App 连，都成立。
本次对齐补齐了三处字段，App 侧无需再判断「对方是哪种服务端」：
- `/api/ping` 与 `/api/info` 现在都返回 `device`，App 能据此把同一台机器的多个 IP 合并成一个节点
- `/api/info` 补上 `name` / `api` / `engine` / `files`，与 Java 版字段一致
- 设备标识首次启动生成，落在 `~/.leyline_device`，也可用环境变量固定
环境变量：`CLOUD_PASS`（口令，默认世界树）、`CLOUD_NAME`（节点名，默认地脉直连）、`CLOUD_DEVICE`（固定设备标识）。

- **v4.3.1（服务端）**：Python 版补齐 device/engine 字段，与 App 4.3.0 完全对齐。
- **v4.4.x**：文件站顶栏合并——返回键只在预览时出现，左侧「左/右」指示当前栏，更多改成「⋯」；弹层修复被 WebView 覆盖；菜单补齐搜索/新建上传/同步到另一栏/快捷目录；下载管理改为二级页；预览改成页内浮层（不再跳转，退出不重置目录）；修复双栏加载互相中断导致左侧报错；目录加载态带取消。
- **v4.5.0**：去掉主界面顶部栏与抽屉，内容全屏；抽屉功能并入「节点」页；主页在线时长秒级自走、每 8 秒自动刷新统计；「我的」每项都可进二级页；二级页、文件站、下载管理都加了进出动画。
- **v4.5.1**：节点页按信息层级重排（标题 / 当前连接卡 / 三动作 / 本机与局域网分组 / 危险区）；修复导航栏浮在全屏页之上的层级问题（统一 elevation + bringToFront）。
- **v4.5.3**：修复启动闪退（空列表引用、同一卡重复挂载）；节点名改用服务端 `name`；同一 device 的多个入口合并成一张卡，点开选通道（带弹层动画）。
- **v4.5.5**：主页与节点页改为平铺（去掉大圆角容器与光晕），修掉主页被撑成整屏空白的问题；二级页统一同一套顶栏；二级页期间底部导航彻底隐藏，不再出现滑动进出。
- **v4.6.3**：修复主页/节点页中间出现整块空白（分割线 View 用 WRAP_CONTENT 在有界 LinearLayout 里被撑满）；二级页统一顶栏，底栏改为下滑淡出/滑回。
- **v4.6.4**：节点页标题栏加「未开放 / 已开放」胶囊按钮（点开即开本机节点，已开放时二次确认关闭）；三个动作入口恢复描边胶囊并把文字居中；扫描状态行居中。
- **v4.6.6**：节点页去掉「本机/局域网」分段，合并为单一「设备」列表（同一设备的 APP 与 Python 节点由弹窗选通道）；底部主按钮改为「进入文件站」，断开连接移到动作格；开放/关闭本机节点都要二次确认，按钮状态每秒刷新。
- **v4.7.1**：APP 与 Python 服务共用设备身份文件（外部私有目录 `leyline_device` / `leyline_name`），同一台手机的两个服务现在合并成一张设备卡，弹窗里用「APP 服务 / Python 服务」区分通道；设备名改为机型名（如 SEA-AL10），不再只显示 IP；未连接时断开按钮半透明禁用；移除节点页底部「进入文件站」。
- **v4.7.2**：通道按 endpoint 去重、只标一个「当前」；主页/节点页状态每秒刷新（含存储权限、断开可用性、在线时长、连接态）；关闭 APP 节点会立即移除该端口节点，扫描结束清除探测失败的陈旧节点。
