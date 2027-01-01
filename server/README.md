# server · 地脉直连服务端（Python 版）

零依赖 Python 3 服务端（`http.server`），默认端口 8080。功能覆盖基础协议（发现探针 / 握手 / 会话 / 文件站 / 一次性下载票据），**不包含** App 4.8 的 mDNS/UDP 广播、会话注册表与审计接口（`/api/sessions`、`/api/kick`、`/api/audit`）——那些只在 Java 版 CloudServer 里。

## 文件
- `cloud_server.py`：服务端本体。
- `cloud_page.html`：文件站页面，由服务端在 `/` 返回；App 内置的 `app/src/main/assets/cloud_page.html` 是同一份。
- `run.sh`：前台启动脚本。

## 协议
1. `GET /api/ping`：需要请求头 `X-VoidCloud-Probe: nahida`，否则 404。返回 `app / name / api / device / engine`。
2. `POST /api/handshake`：返回一次性 `challenge`（180 秒有效）。
3. `POST /api/auth`：提交 `{"challenge":"...","pass":"世界树"}`，成功后下发 7 天有效的 `vc` Cookie。
4. `GET /api/list?path=`、`GET /api/search?path=&q=`、`GET /api/sig?path=`、`GET /api/stat?path=`、`GET /api/dl?path=`、`POST /api/dlzip`、`PUT /api/upload?path=&name=`；文件操作 `POST /api/mkdir|newfile|rename|delete|copy|move|write`；下载走一次性票据 `/dl/<tok>/...`、`/dlz/<tok>/...`。

## 环境变量
- `CLOUD_ROOT`：根目录，默认 `/sdcard`。
- `CLOUD_PORT`：端口，默认 `8080`。
- `CLOUD_HOST`：监听地址，默认 `0.0.0.0`。
- `CLOUD_PASS`：口令，默认「世界树」。
- `CLOUD_NAME`：设备名，默认主机名。
- `CLOUD_DEVICE`：设备标识，默认首次生成后存 `~/.leyline_device`。

## 注意
- 改完 `cloud_page.html` 要同步两份：`server/cloud_page.html` 与 App 的 `app/src/main/assets/cloud_page.html`，再重启 Python 进程。
- 守护脚本可用带探针头的 `GET /api/ping` 每 60 秒探活。
- 仅限局域网使用，不暴露公网。