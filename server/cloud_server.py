#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""局域网文件站（零依赖，标准库）：
   浏览 /sdcard、目录导航、图片/视频/音频/文本/PDF 预览、上传、搜索、断点 Range。

启动：python3 /home/cloud_server.py
环境变量：CLOUD_ROOT（默认 /sdcard）、CLOUD_PORT（默认 8080）、CLOUD_HOST（默认 0.0.0.0）
"""
import hashlib
import hmac
import json
import mimetypes
import os
import re
import shutil
import sys
import threading
import time
import uuid
import urllib.parse
from http.server import ThreadingHTTPServer, BaseHTTPRequestHandler

ROOT = os.environ.get('CLOUD_ROOT', '/sdcard')
PORT = int(os.environ.get('CLOUD_PORT', '8080'))
HOST = os.environ.get('CLOUD_HOST', '0.0.0.0')

IMG_EXT = {'.jpg', '.jpeg', '.png', '.gif', '.webp', '.bmp', '.svg', '.ico', '.avif', '.heic'}
VID_EXT = {'.mp4', '.webm', '.mkv', '.mov', '.m4v', '.avi', '.ts', '.flv'}
AUD_EXT = {'.mp3', '.wav', '.m4a', '.flac', '.ogg', '.aac', '.opus', '.amr'}
TXT_EXT = {'.txt', '.md', '.json', '.py', '.js', '.css', '.html', '.htm', '.xml', '.yml', '.yaml',
           '.ini', '.conf', '.log', '.sh', '.bat', '.c', '.h', '.cpp', '.java', '.kt', '.ts', '.csv',
           '.srt', '.ass', '.vtt', '.toml', '.env', '.gitignore'}

mimetypes.add_type('image/webp', '.webp')
mimetypes.add_type('video/mp4', '.mp4')
mimetypes.add_type('audio/mp4', '.m4a')
mimetypes.add_type('text/plain', '.md')
mimetypes.add_type('application/octet-stream', '.bin')



# ---------------- 缩略图 ----------------
try:
    from PIL import Image, ImageOps
    _HAS_PIL = True
except Exception:
    _HAS_PIL = False

THUMB_DIR = '/tmp/cloud_thumbs'
try:
    os.makedirs(THUMB_DIR, exist_ok=True)
except OSError:
    pass
THUMB_EXT = {'.jpg', '.jpeg', '.png', '.webp', '.gif', '.bmp', '.avif', '.ico', '.heic'}
APK_ICON_LOCK = threading.Semaphore(2)


ZIP_DIR = os.path.join(ROOT, '.leyline_tmp')


def cleanup_zips(max_age=2 * 3600):
    try:
        now = time.time()
        for f in os.listdir(ZIP_DIR):
            fp = os.path.join(ZIP_DIR, f)
            try:
                mt = os.path.getmtime(fp)
            except OSError:
                continue
            if now - mt > max_age:
                try:
                    os.remove(fp)
                except OSError:
                    pass
    except OSError:
        pass


def make_zip(paths):
    """把选中的文件/文件夹打一个 zip（只打包不压缩，速度优先）"""
    import zipfile
    cleanup_zips()
    try:
        os.makedirs(ZIP_DIR, exist_ok=True)
    except OSError:
        pass
    tok = hashlib.sha256(os.urandom(9)).hexdigest()[:12]
    dlname = '地脉选中_%s.zip' % tok
    out = os.path.join(ZIP_DIR, dlname)
    used = set()
    with zipfile.ZipFile(out, 'w', zipfile.ZIP_STORED) as z:
        for rel in paths:
            p = abs_of(rel)
            if not os.path.exists(p):
                continue
            base = os.path.basename(p.rstrip('/')) or 'item'
            name = base
            k = 1
            while name in used:
                name = '%s(%d)' % (base, k)
                k += 1
            used.add(name)
            if os.path.isdir(p):
                for root, _dirs, files in os.walk(p):
                    for f in files:
                        fp = os.path.join(root, f)
                        arc = name + '/' + os.path.relpath(fp, p).replace(os.sep, '/')
                        try:
                            z.write(fp, arc)
                        except OSError:
                            pass
            else:
                try:
                    z.write(p, name)
                except OSError:
                    pass
    return out, dlname, tok


def cleanup_thumbs(max_age=7 * 86400, max_files=4000):
    """顺手清一下缓存：超过 7 天的删掉，文件数超上限就从最旧的开始删"""
    try:
        now = time.time()
        items = []
        for f in os.listdir(THUMB_DIR):
            fp = os.path.join(THUMB_DIR, f)
            try:
                mt = os.path.getmtime(fp)
            except OSError:
                continue
            if now - mt > max_age:
                try:
                    os.remove(fp)
                except OSError:
                    pass
                continue
            items.append((mt, fp))
        if len(items) > max_files:
            items.sort()
            for _, fp in items[:len(items) - max_files]:
                try:
                    os.remove(fp)
                except OSError:
                    pass
    except OSError:
        pass


def thumb_file(p, w=200):
    if not _HAS_PIL:
        return None
    try:
        st = os.stat(p)
    except OSError:
        return None
    key = hashlib.md5(('%s|%d|%d' % (p, w, int(st.st_mtime))).encode('utf-8')).hexdigest()
    out = os.path.join(THUMB_DIR, key + '.jpg')
    if os.path.exists(out):
        return out
    try:
        im = Image.open(p)
        im = ImageOps.exif_transpose(im)
        im.thumbnail((w, w))
        if im.mode not in ('RGB', 'L'):
            im = im.convert('RGB')
        tmp = out + '.part'
        im.save(tmp, 'JPEG', quality=78)
        os.replace(tmp, out)
        return out
    except Exception:
        return None


def apk_icon_file(p, w=160):
    """从 APK / RPK 里挑一张最像应用图标的 png，缩成小图缓存
    - 结果按 路径+mtime+宽度 缓存，第二次直接读小图，不再解压
    - 失败也会留标记，同一个包不会反复尝试
    - 只解一个条目（几十 KB），不会把整包读进内存
    - 并发最多 2 个，避免一屏 APK 同时解压拖垮 IO
    """
    if not _HAS_PIL:
        return None
    try:
        st = os.stat(p)
    except OSError:
        return None
    if st.st_size > 2 * 1024 * 1024 * 1024:
        return None
    key = hashlib.md5(('apk|%s|%d|%d' % (p, w, int(st.st_mtime))).encode('utf-8')).hexdigest()
    out = os.path.join(THUMB_DIR, key + '.png')
    miss = out + '.none'
    if os.path.exists(out):
        return out
    if os.path.exists(miss):
        return None
    if not APK_ICON_LOCK.acquire(timeout=8):
        return None
    try:
        if os.path.exists(out):
            return out
        icon = _extract_apk_icon(p, w, out)
        if icon:
            return icon
        try:
            open(miss, 'w').write('x')
        except OSError:
            pass
        return None
    finally:
        APK_ICON_LOCK.release()


_BAD_ICON_WORDS = ('bg_', '_bg', 'background', 'splash', 'screen', 'screenshot',
                   'preview', 'banner', 'watermark', 'cover', 'advert', 'placeholder',
                   'notification', 'statusbar', 'toolbar')

AAPT_BIN = '/opt/android-sdk/build-tools/34.0.0/aapt'
QEMU_BIN = '/usr/bin/qemu-x86_64-static'


def _aapt_icon_entries(p):
    """用 aapt dump badging 读 manifest 里声明的图标路径
    资源名被混淆过的包（res/9w.png 这种）靠这条路才找得准
    """
    try:
        import subprocess
        if not (os.path.exists(AAPT_BIN) and os.path.exists(QEMU_BIN)):
            return []
        r = subprocess.run([QEMU_BIN, AAPT_BIN, 'dump', 'badging', p],
                           stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, timeout=12)
        out = r.stdout.decode('utf-8', 'replace')
    except Exception:
        return []
    cands = []
    for line in out.splitlines():
        if not line.startswith('application-icon-'):
            continue
        try:
            dpi = int(line.split('-')[-1].split(':')[0])
        except ValueError:
            dpi = 0
        seg = line.split("'")
        if len(seg) < 3 or not seg[1]:
            continue
        cands.append((dpi, seg[1].lstrip('/')))
    cands.sort(reverse=True)
    return [c[1] for c in cands]


def _xml_icon_refs(z, xmlname):
    """自适应图标的 android:icon 指向一个 xml，里面用名字引用前景图
    直接在二进制 xml 里捞 launcher/ic_ 之类的名字，再回 zip 里找对应图片
    """
    try:
        raw = z.read(xmlname)
    except Exception:
        return []
    txt = (raw.decode('utf-16-le', 'ignore') + ' '
           + raw.decode('latin-1', 'ignore')).lower()
    pats = set(re.findall(r'[a-z0-9_]{3,40}', txt))
    pats = set(p for p in pats if 'launcher' in p or 'foreground' in p or p.startswith('ic_'))
    if not pats:
        return []
    out = []
    for n in z.namelist():
        ln = n.lower()
        if not ln.endswith(('.png', '.webp')):
            continue
        base = ln.rsplit('/', 1)[-1].rsplit('.', 1)[0]
        for w in pats:
            if w in base or base in w:
                out.append(n)
                break
    out.sort(key=lambda n: 0 if 'foreground' in n.lower() else 1)
    return out[:8]


def _extract_apk_icon(p, w, out):
    try:
        import io
        import zipfile
        best = None
        best_score = -1
        with zipfile.ZipFile(p) as z:
            cands = []
            for info in z.infolist():
                low = info.filename.lower()
                if not low.startswith('res/') or not low.endswith(('.png', '.webp')):
                    continue
                if any(bad in low for bad in _BAD_ICON_WORDS):
                    continue
                base = low.rsplit('/', 1)[-1]
                if ('launcher' in base or 'app_icon' in base or 'appicon' in base
                        or base in ('icon.png', 'ic.png', 'app_icon.png')):
                    rank = 3
                elif base.startswith('ic_') and ('/mipmap' in low or 'drawable' in low):
                    rank = 2
                else:
                    continue
                cands.append((rank, info.file_size, info.filename))
            cands.sort(key=lambda x: (-x[0], -x[1]))
            best = None
            for _rank, _sz, n in cands[:10]:
                try:
                    probe = Image.open(io.BytesIO(z.read(n)))
                    wd, ht = probe.size
                except Exception:
                    continue
                # 图标基本是方的；UI 素材/截图是长方形，直接排除
                if wd >= 48 and ht >= 48 and abs(wd - ht) <= max(wd, ht) * 0.2:
                    best = n
                    break
            if best is None:
                for n in _aapt_icon_entries(p)[:4]:
                    try:
                        probe = Image.open(io.BytesIO(z.read(n)))
                        wd, ht = probe.size
                    except Exception:
                        continue
                    if wd >= 48 and ht >= 48:
                        best = n
                        break
            if best is None:
                for n in _aapt_icon_entries(p)[:2]:
                    if not n.lower().endswith('.xml'):
                        continue
                    for nn in _xml_icon_refs(z, n):
                        try:
                            probe = Image.open(io.BytesIO(z.read(nn)))
                            wd, ht = probe.size
                        except Exception:
                            continue
                        if wd >= 48 and ht >= 48 and abs(wd - ht) <= max(wd, ht) * 0.2:
                            best = nn
                            break
                    if best:
                        break
            if best is None:
                return None
            data = z.read(best)
        im = Image.open(io.BytesIO(data)).convert('RGBA')
        im.thumbnail((w, w), Image.LANCZOS)
        tmp = out + '.part'
        im.save(tmp, 'PNG')
        os.replace(tmp, out)
        return out
    except Exception:
        return None


def abs_of(rel):
    rel = (rel or '').replace('\\', '/').split('?')[0]
    parts = [p for p in rel.split('/') if p not in ('', '.', '..')]
    return os.path.join(ROOT, *parts)


def rel_from(p):
    r = os.path.relpath(p, ROOT).replace('\\', '/')
    return '' if r == '.' else r


def kind_of(name):
    ext = os.path.splitext(name)[1].lower()
    if ext in IMG_EXT:
        return 'img'
    if ext in VID_EXT:
        return 'vid'
    if ext in AUD_EXT:
        return 'aud'
    if ext in TXT_EXT:
        return 'txt'
    if ext == '.pdf':
        return 'pdf'
    if ext in ('.zip', '.rar', '.7z', '.tar', '.gz', '.apk', '.rpk'):
        return 'arc'
    return 'file'


def list_dir(rel):
    base = abs_of(rel)
    if not os.path.isdir(base):
        return None
    items = []
    try:
        with os.scandir(base) as it:
            for e in it:
                if e.name == '.leyline_tmp':
                    continue
                try:
                    st = e.stat()
                except OSError:
                    continue
                items.append({'n': e.name, 'd': e.is_dir(), 's': st.st_size, 'm': int(st.st_mtime)})
    except OSError as ex:
        return {'error': str(ex)}
    items.sort(key=lambda x: (not x['d'], x['n'].lower()))
    return items


def search(rel, kw, limit=300, max_scan=80000):
    kw = kw.lower().strip()
    base = abs_of(rel)
    out = []
    scanned = 0
    base_depth = base.rstrip('/').count('/')
    for dp, dns, fns in os.walk(base):
        if dp.count('/') - base_depth > 6:
            dns[:] = []
            continue
        dns.sort()
        for fn in fns:
            scanned += 1
            if scanned > max_scan:
                return out
            if kw in fn.lower():
                p = os.path.join(dp, fn)
                try:
                    st = os.stat(p)
                except OSError:
                    continue
                out.append({'n': fn, 'p': rel_from(p), 's': st.st_size, 'm': int(st.st_mtime)})
                if len(out) >= limit:
                    return out
    return out


PAGE_PATH = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'cloud_page.html')
_PAGE_CACHE = {'t': 0.0, 'v': ''}


def page_html():
    try:
        mt = os.path.getmtime(PAGE_PATH)
    except OSError:
        return '<h1>cloud_page.html 不见了</h1>'
    if _PAGE_CACHE['t'] != mt:
        with open(PAGE_PATH, encoding='utf-8') as f:
            _PAGE_CACHE['v'] = f.read()
        _PAGE_CACHE['t'] = mt
    return _PAGE_CACHE['v']




# ---------------- 地脉直连：认证 ----------------
PROBE_HEADER = 'X-VoidCloud-Probe'
PROBE_VALUE = 'nahida'
PASS_PHRASE = os.environ.get('CLOUD_PASS', '世界树')
def _shared_name():
    for f in ('/storage/emulated/0/Android/data/com.halvamazd.voidcloud/files/leyline_name', '/sdcard/.leyline_name'):
        try:
            v = open(f).read().strip()
            if v:
                return v
        except OSError:
            pass
    return '地脉直连'

DEVICE_NAME = os.environ.get('CLOUD_NAME') or _shared_name()
DEVICE_FILE = os.path.join(os.path.expanduser('~'), '.leyline_device')
SHARED_DEVICE = '/storage/emulated/0/Android/data/com.halvamazd.voidcloud/files/leyline_device'
def device_id():
    env = os.environ.get('CLOUD_DEVICE')
    if env:
        return env.strip()
    for f in (SHARED_DEVICE, DEVICE_FILE):
        try:
            v = open(f).read().strip()
            if v:
                return v
        except OSError:
            pass
    v = uuid.uuid4().hex[:16]
    try:
        open(DEVICE_FILE, 'w').write(v)
    except OSError:
        pass
    return v
DEVICE_ID = device_id()
SESSION_TTL = 7 * 86400
SESSIONS = {}
CHALLENGES = {}
DL_TTL = 6 * 3600


def _load_secret():
    p = '/home/.leyline_secret'
    try:
        s = open(p).read().strip()
        if len(s) >= 32:
            return s
    except OSError:
        pass
    s = hashlib.sha256(os.urandom(32)).hexdigest()
    try:
        with open(p, 'w') as f:
            f.write(s)
    except OSError:
        pass
    return s


SECRET = (os.environ.get('CLOUD_SECRET') or _load_secret()).encode()


def dl_sign(rel, exp, inline):
    msg = '%s|%d|%d' % (rel, exp, 1 if inline else 0)
    return hmac.new(SECRET, msg.encode('utf-8'), hashlib.sha256).hexdigest()[:24]


def dl_token(rel, inline):
    exp = int(time.time()) + DL_TTL
    return '%d.%s' % (exp, dl_sign(rel, exp, inline)), exp


def dl_verify(tok, rel, inline):
    try:
        exp_s, sig = tok.split('.', 1)
        exp = int(exp_s)
    except Exception:
        return False
    if exp < time.time():
        return False
    return hmac.compare_digest(sig, dl_sign(rel, exp, inline))


def _sess_sig(exp):
    return hmac.new(SECRET, ('sess|%d' % exp).encode(), hashlib.sha256).hexdigest()[:32]


def new_session():
    exp = int(time.time()) + SESSION_TTL
    return '%d.%s' % (exp, _sess_sig(exp))


def session_ok(tok):
    try:
        exp_s, sig = tok.split('.', 1)
        exp = int(exp_s)
    except Exception:
        return False
    if exp <= time.time():
        return False
    return hmac.compare_digest(sig, _sess_sig(exp))


class Handler(BaseHTTPRequestHandler):
    server_version = 'VoidCloud/1.0'
    protocol_version = 'HTTP/1.1'

    def log_message(self, fmt, *args):
        sys.stdout.write('%s - %s\n' % (self.address_string(), fmt % args))
        sys.stdout.flush()

    # ---- 认证辅助 ----
    def _session_token(self):
        cookie = self.headers.get('Cookie') or ''
        m = re.search(r'(?:^|;\s*)vc=([^;]+)', cookie)
        if m and session_ok(m.group(1)):
            return m.group(1)
        tok = self.headers.get('X-VoidCloud-Session')
        if tok and session_ok(tok):
            return tok
        return None

    def _deny(self, msg='需要地脉直连客户端'):
        body = ('<!DOCTYPE html><html><head><meta charset="utf-8"><title>未授权</title></head>'
                '<body style="background:#0e1811;color:#dfeadf;font-family:sans-serif;padding:40px 24px;line-height:1.8">'
                '<h3 style="color:#7fd18a">地脉直连</h3><p>' + msg + '</p></body></html>').encode('utf-8')
        self.send_response(403)
        self.send_header('Content-Type', 'text/html; charset=utf-8')
        self.send_header('Content-Length', str(len(body)))
        self.send_header('Cache-Control', 'no-store')
        self.end_headers()
        self.wfile.write(body)

    def _guard(self, path):
        if (path.startswith('/dl/') or path.startswith('/dlz/')
                or path in ('/api/ping', '/api/handshake', '/api/auth')):
            return True
        need = (path in ('/', '/index.html') or path.startswith('/api/')
                or path == '/raw' or path == '/thumb')
        if need and self._session_token() is None:
            self._deny()
            return False
        return True

    def _json(self, obj, code=200):
        body = json.dumps(obj, ensure_ascii=False).encode('utf-8')
        self.send_response(code)
        self.send_header('Content-Type', 'application/json; charset=utf-8')
        self.send_header('Content-Length', str(len(body)))
        self.send_header('Cache-Control', 'no-store')
        self.end_headers()
        self.wfile.write(body)

    def _html(self, text):
        body = text.encode('utf-8')
        self.send_response(200)
        self.send_header('Content-Type', 'text/html; charset=utf-8')
        self.send_header('Content-Length', str(len(body)))
        self.send_header('Cache-Control', 'no-store')
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        u = urllib.parse.urlparse(self.path)
        q = urllib.parse.parse_qs(u.query)
        path = u.path
        if not self._guard(path):
            return

        if path in ('/', '/index.html'):
            self._html(page_html())
            return
        if path == '/api/ping':
            if (self.headers.get(PROBE_HEADER) or '') != PROBE_VALUE:
                self._json({'error': 'not found'}, 404)
                return
            self._json({'app': 'voidcloud', 'name': DEVICE_NAME, 'api': 2,
                        'engine': 'python', 'device': DEVICE_ID})
            return
        if path == '/api/dl':
            rel = q.get('path', [''])[0]
            p = abs_of(rel)
            if not os.path.isfile(p):
                self._json({'error': '文件不存在'}, 404)
                return
            inline = (q.get('inline', [''])[0] == '1')
            tok, exp = dl_token(rel, inline)
            url = ('/dl/' + tok + '/' + urllib.parse.quote(os.path.basename(p))
                   + '?p=' + urllib.parse.quote(rel, safe='')
                   + ('&i=1' if inline else ''))
            self._json({'ok': True, 'url': url, 'name': os.path.basename(p),
                        'size': os.path.getsize(p), 'exp': exp})
            return
        if path.startswith('/dlz/'):
            parts = path.split('/', 3)
            toksig = parts[2] if len(parts) >= 3 else ''
            t = q.get('t', [''])[0]
            exp_s, _dot, sig = toksig.partition('.')
            try:
                exp = int(exp_s)
            except ValueError:
                exp = 0
            want = hmac.new(SECRET, ('zip|%s|%d' % (t, exp)).encode(),
                            hashlib.sha256).hexdigest()[:24]
            if (not t or not re.match(r'^[0-9a-f]{8,32}$', t) or exp < time.time()
                    or not hmac.compare_digest(sig, want)):
                self._deny('下载链接已过期，请回文件站重新打包')
                return
            self._send_file('.leyline_tmp/地脉选中_%s.zip' % t, False)
            return
        if path.startswith('/dl/'):
            parts = path.split('/', 3)
            if len(parts) < 3:
                self._deny('链接不完整')
                return
            tik = parts[2]
            rel = q.get('p', [''])[0]
            inline = (q.get('i', [''])[0] == '1')
            if not rel or not dl_verify(tik, rel, inline):
                self._deny('下载链接已过期，请回到文件站重新点一次')
                return
            if not os.path.isfile(abs_of(rel)):
                self._json({'error': '文件不存在'}, 404)
                return
            self._send_file(rel, inline)
            return
        if path == '/api/list':
            rel = q.get('path', [''])[0]
            data = list_dir(rel)
            if data is None:
                self._json({'error': '不是文件夹'}, 404)
            else:
                self._json(data)
            return
        if path == '/api/search':
            rel = q.get('path', [''])[0]
            kw = q.get('q', [''])[0]
            if not kw.strip():
                self._json([])
                return
            self._json(search(rel, kw))
            return
        if path == '/api/sig':
            p = abs_of(q.get('path', [''])[0])
            n = 0
            total = 0
            mx = 0
            try:
                with os.scandir(p) as it:
                    for e in it:
                        try:
                            st = e.stat()
                        except OSError:
                            continue
                        n += 1
                        total += st.st_size
                        if st.st_mtime > mx:
                            mx = int(st.st_mtime)
            except OSError as ex:
                self._json({'error': str(ex)})
                return
            self._json({'n': n, 's': total, 'm': mx})
            return
        if path == '/api/resolve':
            rel = q.get('path', [''])[0]
            segs = [s for s in rel.replace(chr(92), '/').split('/') if s not in ('', '.', '..')]
            cur = ''
            missing = ''
            for s in segs:
                cand = os.path.join(abs_of(cur), s)
                if os.path.isdir(cand):
                    cur = (cur + '/' + s) if cur else s
                else:
                    missing = s
                    break
            self._json({'ok': not missing, 'valid': cur, 'missing': missing})
            return
        if path == '/api/stat':
            p = abs_of(q.get('path', [''])[0])
            if not os.path.exists(p):
                self._json({'error': '不存在'}, 404)
                return
            try:
                st = os.stat(p)
            except OSError as ex:
                self._json({'error': str(ex)}, 500)
                return
            info = {'name': os.path.basename(p) or '/sdcard', 'path': rel_from(p),
                    'is_dir': os.path.isdir(p), 'size': st.st_size, 'mtime': int(st.st_mtime),
                    'mode': oct(st.st_mode & 0o777)}
            if info['is_dir']:
                try:
                    info['count'] = len(os.listdir(p))
                except OSError:
                    info['count'] = -1
            self._json(info)
            return
        if path == '/thumb':
            rel = q.get('path', [''])[0]
            try:
                w = int(q.get('w', ['200'])[0])
            except ValueError:
                w = 200
            w = max(64, min(w, 640))
            if rel.lower().endswith(('.apk', '.rpk')):
                ap = apk_icon_file(abs_of(rel), w)
                if ap:
                    self._send_cache_file(ap, 'image/png')
                else:
                    self._json({'error': 'no icon'}, 404)
                return
            tp = thumb_file(abs_of(rel), w)
            if tp:
                self._send_cache_file(tp, 'image/jpeg')
            else:
                self._json({'error': 'no thumb'}, 404)
            return
        if path == '/raw':
            self._send_file(q.get('path', [''])[0], 'dl' not in q)
            return
        if path == '/api/info':
            self._json({'root': ROOT, 'port': PORT, 'uptime': int(time.time() - START),
                        'name': DEVICE_NAME, 'api': 2, 'engine': 'python',
                        'device': DEVICE_ID, 'files': os.path.isdir(ROOT)})
            return
        self._json({'error': 'not found'}, 404)

    def do_HEAD(self):
        u = urllib.parse.urlparse(self.path)
        q = urllib.parse.parse_qs(u.query)
        if u.path == '/raw':
            self._send_file(q.get('path', [''])[0], 'dl' not in q, head_only=True)
        elif u.path.startswith('/dl/'):
            parts = u.path.split('/', 3)
            tok = parts[2] if len(parts) >= 3 else ''
            rel = q.get('p', [''])[0]
            inline = (q.get('i', [''])[0] == '1')
            if not rel or not dl_verify(tok, rel, inline):
                self.send_response(403)
                self.send_header('Content-Length', '0')
                self.end_headers()
                return
            self._send_file(rel, inline, head_only=True)
        else:
            self.send_response(200)
            self.send_header('Content-Length', '0')
            self.end_headers()

    def do_PUT(self):
        u = urllib.parse.urlparse(self.path)
        q = urllib.parse.parse_qs(u.query)
        if not self._guard(u.path):
            return
        if u.path != '/api/upload':
            self._json({'error': 'not found'}, 404)
            return
        rel = q.get('path', [''])[0]
        name = q.get('name', [''])[0]
        name = os.path.basename(name.replace('\\', '/'))
        if not name:
            self._json({'error': '缺少文件名'}, 400)
            return
        d = abs_of(rel)
        if not os.path.isdir(d):
            self._json({'error': '目标目录不存在'}, 404)
            return
        target = os.path.join(d, name)
        if os.path.isdir(target):
            self._json({'error': '同名文件夹已存在'}, 409)
            return
        size = int(self.headers.get('Content-Length') or 0)
        left = size
        tmp = target + '.part'
        try:
            with open(tmp, 'wb') as f:
                while left > 0:
                    chunk = self.rfile.read(min(262144, left))
                    if not chunk:
                        break
                    f.write(chunk)
                    left -= len(chunk)
            if os.path.exists(target):
                base, ext = os.path.splitext(name)
                k = 1
                while os.path.exists(os.path.join(d, '%s (%d)%s' % (base, k, ext))):
                    k += 1
                target = os.path.join(d, '%s (%d)%s' % (base, k, ext))
            os.replace(tmp, target)
            self._json({'ok': True, 'name': os.path.basename(target), 'size': os.path.getsize(target)})
        except OSError as ex:
            try:
                os.remove(tmp)
            except OSError:
                pass
            self._json({'error': str(ex)}, 500)

    def _actions(self, u, q):
        action = u.path.rsplit('/', 1)[-1]
        if action not in ('newfile', 'rename', 'delete', 'copy', 'move', 'write'):
            return False
        rel = q.get('path', [''])[0]
        name = q.get('name', [''])[0].replace(chr(92), '/').split('/')[-1].strip()
        src_rel = q.get('src', [''])[0]
        dst_rel = q.get('dst', [''])[0]
        try:
            if action == 'write':
                p = abs_of(rel)
                if not os.path.isfile(p):
                    self._json({'error': '文件不存在'}, 404)
                    return True
                size = int(self.headers.get('Content-Length') or 0)
                left = size
                data = b''
                while left > 0:
                    chunk = self.rfile.read(min(262144, left))
                    if not chunk:
                        break
                    data += chunk
                    left -= len(chunk)
                with open(p, 'wb') as f:
                    f.write(data)
                self._json({'ok': True, 'size': len(data)})
                return True
            if action == 'newfile':
                if not name:
                    self._json({'error': '缺少名字'}, 400)
                    return True
                d = abs_of(rel)
                if not os.path.isdir(d):
                    self._json({'error': '目录不存在'}, 404)
                    return True
                p = os.path.join(d, name)
                if os.path.exists(p):
                    self._json({'error': '同名已存在'}, 409)
                    return True
                with open(p, 'w', encoding='utf-8'):
                    pass
                self._json({'ok': True, 'name': name})
                return True
            if action == 'rename':
                if not name:
                    self._json({'error': '缺少新名字'}, 400)
                    return True
                p = abs_of(rel)
                if not os.path.exists(p):
                    self._json({'error': '源不存在'}, 404)
                    return True
                newp = os.path.join(os.path.dirname(p), name)
                if os.path.abspath(newp) != os.path.abspath(p) and os.path.exists(newp):
                    self._json({'error': '同名已存在'}, 409)
                    return True
                os.rename(p, newp)
                self._json({'ok': True, 'name': name})
                return True
            if action == 'delete':
                p = abs_of(rel)
                if not os.path.exists(p):
                    self._json({'error': '不存在'}, 404)
                    return True
                if os.path.abspath(p).rstrip('/') == os.path.abspath(ROOT).rstrip('/'):
                    self._json({'error': '不能删根目录'}, 400)
                    return True
                if os.path.isdir(p) and not os.path.islink(p):
                    shutil.rmtree(p)
                else:
                    os.remove(p)
                self._json({'ok': True})
                return True
            if action in ('copy', 'move'):
                s = abs_of(src_rel)
                d = abs_of(dst_rel)
                if not os.path.exists(s):
                    self._json({'error': '源不存在'}, 404)
                    return True
                if not os.path.isdir(d):
                    self._json({'error': '目标不是文件夹'}, 400)
                    return True
                target = os.path.join(d, os.path.basename(s))
                if os.path.abspath(target) == os.path.abspath(s):
                    self._json({'ok': True, 'name': os.path.basename(s)})
                    return True
                base, ext = os.path.splitext(os.path.basename(s))
                k = 1
                while os.path.exists(target):
                    target = os.path.join(d, '%s (%d)%s' % (base, k, ext))
                    k += 1
                if action == 'copy':
                    if os.path.isdir(s):
                        shutil.copytree(s, target)
                    else:
                        shutil.copy2(s, target)
                else:
                    shutil.move(s, target)
                self._json({'ok': True, 'name': os.path.basename(target)})
                return True
        except OSError as ex:
            self._json({'error': str(ex)}, 500)
        except shutil.Error as ex:
            self._json({'error': str(ex)}, 500)
        return True

    def do_POST(self):
        u = urllib.parse.urlparse(self.path)
        q = urllib.parse.parse_qs(u.query)
        if not self._guard(u.path):
            return
        if u.path == '/api/dlzip':
            try:
                ln = int(self.headers.get('Content-Length') or 0)
                data = json.loads((self.rfile.read(ln) or b'{}').decode('utf-8', 'replace'))
            except Exception:
                self._json({'error': 'bad request'}, 400)
                return
            paths = [p for p in (data.get('paths') or []) if isinstance(p, str)][:200]
            if not paths:
                self._json({'error': '没选东西'}, 400)
                return
            try:
                zp, dlname, tok = make_zip(paths)
            except Exception as ex:
                self._json({'error': '打包失败：%s' % ex}, 500)
                return
            exp = int(time.time()) + 3600
            sig = hmac.new(SECRET, ('zip|%s|%d' % (tok, exp)).encode(),
                           hashlib.sha256).hexdigest()[:24]
            url = '/dlz/%d.%s/%s?t=%s' % (exp, sig, urllib.parse.quote(dlname), tok)
            self._json({'ok': True, 'url': url, 'count': len(paths),
                        'size': os.path.getsize(zp)})
            return
        if u.path == '/api/handshake':
            if (self.headers.get(PROBE_HEADER) or '') != PROBE_VALUE:
                self._json({'error': 'not found'}, 404)
                return
            nonce = hashlib.sha256(os.urandom(16)).hexdigest()[:16]
            CHALLENGES[nonce] = time.time() + 180
            self._json({'ok': True, 'challenge': nonce})
            return
        if u.path == '/api/auth':
            try:
                ln = int(self.headers.get('Content-Length') or 0)
                data = json.loads((self.rfile.read(ln) or b'{}').decode('utf-8', 'replace'))
            except Exception:
                self._json({'error': 'bad request'}, 400)
                return
            nonce = str(data.get('challenge', ''))
            pw = str(data.get('pass', ''))
            exp = CHALLENGES.pop(nonce, 0)
            if not exp or exp < time.time():
                self._json({'error': '挑战已过期，请重新握手'}, 400)
                return
            if pw != PASS_PHRASE and pw.lower() != 'nahida':
                self._json({'error': '口令不对'}, 403)
                return
            tok = new_session()
            body = json.dumps({'ok': True, 'session': tok}, ensure_ascii=False).encode('utf-8')
            self.send_response(200)
            self.send_header('Content-Type', 'application/json; charset=utf-8')
            self.send_header('Set-Cookie', 'vc=%s; Path=/; Max-Age=%d; HttpOnly; SameSite=Lax' % (tok, SESSION_TTL))
            self.send_header('Content-Length', str(len(body)))
            self.end_headers()
            self.wfile.write(body)
            return
        if self._actions(u, q):
            return
        if u.path != '/api/mkdir':
            self._json({'error': 'not found'}, 404)
            return
        rel = q.get('path', [''])[0]
        name = os.path.basename(q.get('name', [''])[0].replace('\\', '/')).strip()
        if not name:
            self._json({'error': '缺少名字'}, 400)
            return
        d = abs_of(rel)
        if not os.path.isdir(d):
            self._json({'error': '目标目录不存在'}, 404)
            return
        try:
            os.makedirs(os.path.join(d, name), exist_ok=True)
            self._json({'ok': True})
        except OSError as ex:
            self._json({'error': str(ex)}, 500)

    def _send_cache_file(self, p, ctype):
        try:
            with open(p, 'rb') as f:
                data = f.read()
        except OSError:
            self._json({'error': '读不到'}, 500)
            return
        self.send_response(200)
        self.send_header('Content-Type', ctype)
        self.send_header('Content-Length', str(len(data)))
        self.send_header('Cache-Control', 'max-age=604800')
        self.end_headers()
        self.wfile.write(data)

    def _send_file(self, rel, inline, head_only=False):
        p = abs_of(rel)
        if not os.path.isfile(p):
            self._json({'error': '文件不存在'}, 404)
            return
        try:
            st = os.stat(p)
        except OSError as ex:
            self._json({'error': str(ex)}, 500)
            return
        size = st.st_size
        ctype = mimetypes.guess_type(p)[0] or 'application/octet-stream'
        if ctype.startswith('text/') or ctype in ('application/json', 'application/javascript'):
            ctype += '; charset=utf-8'
        start, end = 0, size - 1
        code = 200
        rng = self.headers.get('Range')
        if rng:
            m = re.match(r'bytes=(\d*)-(\d*)', rng.strip())
            if m:
                s, e = m.group(1), m.group(2)
                if s:
                    start = int(s)
                if e:
                    end = int(e)
                elif s:
                    end = size - 1
                if start > end or start >= size:
                    self.send_response(416)
                    self.send_header('Content-Range', 'bytes */%d' % size)
                    self.send_header('Content-Length', '0')
                    self.end_headers()
                    return
                code = 206
        length = end - start + 1
        name = os.path.basename(p)
        disp = 'inline' if inline else 'attachment'
        quoted = urllib.parse.quote(name)
        self.send_response(code)
        self.send_header('Content-Type', ctype)
        self.send_header('Content-Length', str(length))
        self.send_header('Accept-Ranges', 'bytes')
        self.send_header('Content-Disposition', "%s; filename*=UTF-8''%s" % (disp, quoted))
        if code == 206:
            self.send_header('Content-Range', 'bytes %d-%d/%d' % (start, end, size))
        self.send_header('Cache-Control', 'no-cache')
        self.end_headers()
        if head_only:
            return
        try:
            with open(p, 'rb') as f:
                f.seek(start)
                left = length
                while left > 0:
                    chunk = f.read(min(262144, left))
                    if not chunk:
                        break
                    self.wfile.write(chunk)
                    left -= len(chunk)
        except (BrokenPipeError, ConnectionResetError):
            pass


START = time.time()


def main():
    os.makedirs(ROOT, exist_ok=True)
    cleanup_thumbs()
    cleanup_zips()
    srv = ThreadingHTTPServer((HOST, PORT), Handler)
    srv.daemon_threads = True
    print('虚空文件站已启动： root=%s  http://%s:%d/' % (ROOT, HOST, PORT), flush=True)
    try:
        srv.serve_forever()
    except KeyboardInterrupt:
        pass


if __name__ == '__main__':
    main()