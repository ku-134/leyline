# 地脉直连 · Leyline

> 把手机变成一台**只认自己人**的局域网文件站。只走局域网，不出公网。

当前版本：**v4.8.2**（versionCode 73）· 包名 `com.halvamazd.voidcloud`

v4 起，服务端不再依赖外部 Python 进程：整套 HTTP 服务用 Java 重写，直接跑在 App 里。一个 APK 同时是节点和客户端——在「节点」页打开「未开放」开关，手机就对外提供文件站；也可以在「节点」页发现并接入局域网里的其他地脉。原来的 Python 版仍保留在 `server/`，想在没有 App 的机器上跑、或者需要外部守护时继续用它。

## 特性（v4.8.2）

- **发现**：mDNS / DNS-SD `_leyline._tcp.` 为主（TXT 只放 `device_id` 与 `version`），UDP 广播（8765 起）兜底，/24 网段扫描最后兜底；网络变化会自动重新发现。
- **身份**：持久化 `device_id` 是连接锚点，不认 IP。同一个 `device_id` 换 IP 只改地址；如果正连着，就用已有会话重新握手恢复。
- **网络状态**：断网 → 踢掉全部会话、关闭所有连接、断开当前会话并弹窗「网络丢失」；蜂窝网络 → 弹窗「在茫茫地脉中迷失了！」（不可用）；Wi-Fi 恢复后自动重新发现。纯局域网 Wi-Fi（无互联网）也算可用。
- **绑定设备**：主页常驻「已绑定设备」（ID / 在线 / 延迟 / 版本），支持修改备注、解除绑定；走一级菜单 → 二级红字确认。
- **在线探活**：每 5 秒对所有已知节点 `/api/ping`，在线离线、延迟、版本实时更新；当前节点无响应会切到「连接失败」，恢复后自动切回。
- **文件站**：WebView 双栏文件管理 —— 搜索、上传 / 下载、新建、重命名、删除、复制、移动、写入、打包下载、图片缩略图、APK 图标、预览浮层、传输管理（下载 + 上传）。
- **日志与服务**：服务端日志实时汇入 App 日志页；日志页「服务」面板实时显示在线会话、可踢下线（二级确认）、查看最近操作审计。日志窗口缩小靠上，顶部显示协议 / 端口 / 已知节点信息条。
- **关于页**：左对齐卡片分组（传输管理 / 权限；存储根目录 / 开源仓库）；权限页进入时探测一次所有文件访问 / 通知 / 电池优化，点一行跳对应系统设置。

## 组成

```
app/
  build.sh                     手动构建（aapt2 → javac → d8 → zipalign → apksigner，不依赖 Gradle）
  src/main/AndroidManifest.xml
  src/main/java/com/halvamazd/voidcloud/
    MainActivity.java          原生四页：主页 / 节点 / 日志 / 关于，以及文件站容器与设置项
    CloudServer.java           Java 版服务端：HTTP、会话注册表、审计、线程池
    MdnsBeacon.java            mDNS 广播（_leyline._tcp.）
    UdpBeacon.java             UDP 广播兜底应答（8765 起）
    ServerService.java         前台服务 + 唤醒锁，负责常驻
    WorldTree.java             世界树自绘与四态动画
    IconView.java              24 栅格手绘图标
    Widgets.java               辉光 / 信号格 / 脉冲点
    Ui.java                    色板与视觉规范
  src/main/assets/cloud_page.html   文件站前端（由 App 自己发出来）

server/                         Python 版服务端（基础协议，可独立运行）
  cloud_server.py
  cloud_page.html
  run.sh
```

## 协议

| 步骤 | 请求 | 说明 |
| --- | --- | --- |
| 探针 | `GET /api/ping` + 请求头 `X-VoidCloud-Probe: nahida` | 不带这个头一律 404。返回 `app` / `name` / `api` / `engine` / `version` / `device` |
| 握手 | `POST /api/handshake` + 同上请求头 | 返回一次性 `challenge`，180 秒有效 |
| 验证 | `POST /api/auth` `{"challenge":"...","pass":"世界树","device":"..."}` | 通过后下发 `vc=<过期时间>.<nonce>.<签名>` Cookie（7 天），会话登记进注册表 |
| 使用 | 页面 / `/api/*` / `/raw` / `/thumb` | 会话期内正常访问，无票一律 403 |
| 会话管理 | `GET /api/sessions`、`POST /api/kick {"id":"..."}`、`GET /api/audit` | 需要有效会话。踢下线会立刻作废会话并关闭它的活跃连接 |

下载仍然先换一次性直链：

- `GET /api/dl?path=<相对路径>[&inline=1]` → `{"url":"/dl/<过期时间>.<签名>/<文件名>?p=<路径>&s=<sid>"}`
- 6 小时有效、可反复访问，支持多段 Range 与 HEAD；改路径签名失配 → 403，服务重启不会让旧链接作废
- 被踢下线的会话再来请求会被拒绝，并写入日志「拒绝：会话 xxxx 已被踢下线」

## 发现与连接

1. **服务端**：启动时开 mDNS 广播（`_leyline._tcp.`，TXT 仅 `device_id` / `version`），同时开 UDP 广播应答（8765 起顺延 10 个端口，返回 `device_id` / `version` / HTTP 端口）。
2. **客户端**：持续监听 mDNS 广播，resolve 排队；解析到 `device_id` 后按 identity 与已知设备匹配。UDP 广播（255.255.255.255 + 本机 IP + 网段广播）兜底。
3. **IP 变化**：服务端用同一个 `device_id` 在新地址重新广播；客户端更新节点地址；如果正连着，就用已有会话重新握手恢复。
4. **网络变化**：`ConnectivityManager` 回调触发重新发现，服务端同时重启广播。
5. **尚未实现**：首次配对 / 预共享密钥 K 的 provisioning、TLS-PSK 或证书固定（Android 自带 JSSE 没有 PSK 套件；证书固定需要把 WebView 与下载链迁到 HTTPS）。

## 启动

用 App：

1. 安装 [Releases](https://github.com/ku-134/leyline/releases) 里的 APK
2. 打开「节点」页 → 点右上「未开放」开关
3. 首次会要求「所有文件访问权限」，去系统设置打开后返回
4. 起来后自动连接本机地址；其他设备在「节点」页自动或手动发现

用 Python：

```sh
python3 server/cloud_server.py
# 默认根目录 /sdcard，端口 8080，监听 0.0.0.0
# 可选：CLOUD_ROOT=/sdcard CLOUD_PORT=8080
```

## 构建

```sh
sh app/build.sh
# 产物 app/VoidCloud.apk；版本号在 app/build.sh 的 VERSION_CODE / VERSION_NAME
```

- 不依赖 Gradle：`aapt2 → javac → d8 → zipalign → apksigner` 全手动链
- 修改版本时同时改 `app/build.sh` 与 `MainActivity.VERSION`
- 需要 JDK 17、Android SDK 34（build-tools 34.0.0 + platform android-34）

## 说明

- 仅设计为局域网使用，不打算暴露公网
- targetSdk 34，minSdk 24
- 服务端要读 `/sdcard`，Android 11+ 必须授予「所有文件访问权限」，这是系统限制，不是应用能绕过的
- Python 版保留基础协议，不提供 mDNS / UDP 广播、会话注册表与审计接口
- Python 版需要 Python 3.8+，可选 Pillow（有就生成缩略图）

## 预埋设置项（暂无设置页，代码可直接读写）

| 键 | 类型 | 默认 | 说明 |
| --- | --- | --- | --- |
| `tab_haptic` | bool | true | 底栏拖动经过新页面时是否轻震 |
| `skip_pass` | bool | true | 连接节点时跳过口令弹窗，自动用下一条口令握手；失败了再弹窗让人改 |
| `pass_phrase` | string | 世界树 | 自动握手用的口令 |

对应入口：`MainActivity.setTabHapticEnabled/isTabHapticEnabled`、`setSkipPassEnabled/isSkipPassEnabled`、`setPassPhrase/getPassPhrase`。

服务端口令：Java 版目前写死在 `CloudServer.PASS`；Python 版可用 `CLOUD_PASS` 环境变量改，两边协议一致。

## 更新日志

- **v4.8.2**：「我的」改名「关于」并换信息图标；关于页统一左对齐 + 卡片分组；权限页进入时探测一次（所有文件访问 / 通知 / 电池优化）并跳系统设置；协议 / 端口 / 已知节点移到日志页顶部信息条，日志窗口缩到屏高 36% 靠上。
- **v4.8.1**：踢下线生效（revoked 持久化 + 关闭活跃连接 + 拒绝日志）；会话列表每秒自动刷新；5 秒节点探活；断网踢掉全部会话并弹窗「网络丢失」，蜂窝提示「在茫茫地脉中迷失了！」；修复任务交接线程池后 socket 被外层 finally 提前关闭的问题。
- **v4.8.0**：mDNS（`_leyline._tcp.`，TXT 只放 `device_id` 和 `version`）+ UDP 广播兜底；`device_id` 作为连接锚点，IP 变化用已有会话重新握手；网络变化重新发现；主页「已绑定设备」（备注 / 解除绑定，一级菜单 + 二级确认）；日志页「服务」会话与踢下线、操作审计；`/api/sessions` `/api/kick` `/api/audit`。
- **v4.7.4**：传输管理（下载 + 上传，筛选 chips / 进度条 / 操作菜单）重做；CloudServer 控制 / 流式 / 上传三线程池。
- **v4.7.3**：修复启动本机服务时按 device 复用节点对象、把另一服务的通道覆盖掉的问题；Node 代表通道，合并只在渲染层；设备卡副标题列出可用服务（如「2 个通道 · Python + APP」）。
- **v4.7.2**：通道按 endpoint 去重、只标一个「当前」；主页 / 节点页状态每秒刷新；关闭 APP 节点会立即移除该端口节点，扫描结束清除探测失败的陈旧节点。
- **v4.7.1**：APP 与 Python 服务共用设备身份文件；同一台手机的两个服务合并成一张设备卡，弹窗里用「APP 服务 / Python 服务」区分通道；设备名改为机型名；未连接时断开按钮半透明禁用。
- **v4.6.6**：节点页去掉「本机 / 局域网」分段，合并为单一「设备」列表；底部主按钮改为「进入文件站」；开放 / 关闭本机节点都要二次确认。
- **v4.6.4**：节点页标题栏加「未开放 / 已开放」胶囊按钮；三个动作入口恢复描边胶囊；扫描状态行居中。
- **v4.6.3**：修复主页 / 节点页中间整块空白（分割线 View 撑满）；二级页统一顶栏，底栏下滑淡出 / 滑回。
- **v4.5.5**：主页与节点页平铺化；二级页统一顶栏；二级页期间底部导航隐藏。
- **v4.5.3**：修复启动闪退；节点名改用服务端 `name`；同一 device 的多个入口合并成一张卡，点开选通道。
- **v4.5.1**：节点页按信息层级重排；修复导航栏浮在全屏页之上的层级问题。
- **v4.5.0**：去掉主界面顶部栏与抽屉，内容全屏；抽屉功能并入「节点」页；主页在线时长秒级自走；二级页、文件站、下载管理加进出动画。
- **v4.4.x**：文件站顶栏合并；弹层修复被 WebView 覆盖；菜单补齐搜索 / 新建上传 / 同步到另一栏 / 快捷目录；下载管理改为二级页；预览改成页内浮层；修复双栏加载互相中断；目录加载态带取消。
- **v4.3.1（服务端）**：Python 版补齐 device / engine 字段，与 App 4.3.0 对齐。
- **v4.3.0**：口令跳过策略（默认自动尝试「世界树」，失败回落到弹窗并预填）。
- **v4.2.x**：设备标识；本机 IP 显示；宽屏适配；底栏震动反馈与拖动打磨；修复 Java 版下载票据解析。
- **v4.1**：服务端内置（Java 重写 CloudServer）；一套口径（口令「世界树」、HMAC 会话与下载票据、探针头）；本机节点；权限引导；顶栏与底栏改版。
- **更早**：v2.x / v3 的 Python 服务端、WebView 壳、节点发现与局域网文件站迭代见 Git 历史。
