# 地脉直连 · Leyline

把手机变成一台**只认自己人**的局域网文件站：服务端是一个零依赖的 Python 脚本，客户端是一个 WebView 壳 App。
普通浏览器打开 IP 只会看到「需要地脉直连客户端」，通过握手的 App 才能拿到会话、浏览、上传、编辑、下载。

## 组成

```
server/
  cloud_server.py   服务端（Python 3 标准库，零第三方依赖）
  cloud_page.html   前端页面（双栏文件管理器，服务端按 mtime 热加载）
  run.sh            启动 / 守护入口
```

客户端 APK 见 [Releases](../../releases)：安卓 WebView 壳，自动发现节点、输口令、接管返回手势、下载直链交给系统浏览器。

## 协议

| 步骤 | 请求 | 说明 |
| --- | --- | --- |
| 探针 | `GET /api/ping` + 请求头 `X-VoidCloud-Probe: nahida` | 不带这个头一律 404，浏览器翻不到这里有服务 |
| 握手 | `POST /api/handshake` + 同上请求头 | 返回一次性 `challenge`，180 秒有效 |
| 验证 | `POST /api/auth` `{"challenge":"...","pass":"世界树"}` | 通过后下发 `vc=<过期时间>.<签名>` Cookie（7 天） |
| 使用 | 页面 / `/api/*` / `/raw` / `/thumb` | 会话期内正常访问，无票一律 403 |

下载与预览不直接给文件，而是先换一次性直链：

- `GET /api/dl?path=<相对路径>[&inline=1]` → `{"url":"/dl/<ticket>/<文件名>"}`
- 直链是**签名式**的：`/dl/<过期时间>.<签名>/<文件名>?p=<URL 编码的路径>`，6 小时有效、可反复访问（支持多段 Range 与 HEAD，方便大文件续传和视频拖进度）；改路径会让签名失配 → 403，服务重启也不会让已发出的链接作废

口令用环境变量覆盖：`CLOUD_PASS='你的口令' python3 cloud_server.py`

## 启动

```sh
python3 server/cloud_server.py
# 默认根目录 /sdcard，端口 8080，监听 0.0.0.0
# 可选：CLOUD_ROOT=/sdcard CLOUD_PORT=8080 CLOUD_PASS=世界树
```

`run.sh` 负责常驻：每 60 秒做一次健康检查（探针 + HTTP 200），挂了就拉起来，日志写在 `/home/leyline_guard.log`。

## 功能

- 双栏浏览，最近触摸侧高亮，中间暗影表示层级
- 单点进入 / 打开，长按出操作菜单（编辑、下载、复制到另一栏、移动、重命名、属性、删除）
- 图片服务端 PIL 缩略图（160px，缓存到 `/tmp/cloud_thumbs`）
- 文本类内置编辑器，保存直接写回原文件
- 上传、新建文件 / 文件夹、跨栏复制移动、递归搜索
- 每 2 秒比对目录签名，外部改动自动刷新（保留滚动位置）
- 内置居中对话框，路径输错会退回第一个存在的层级并提示

## 说明

- 仅设计为局域网使用，不打算暴露公网
- 服务端要求 Python 3.8+，可选 Pillow（有就生成缩略图，没有则回退到类型图标）
- 打包客户端：`sh build.sh`（aapt2 → javac → d8 → zipalign → apksigner，不依赖 Gradle）
