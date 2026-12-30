#!/usr/bin/env python3
"""Proxy penerus lokal untuk build Gradle move2link-app.

Masalah: proxy egress VM (hatch-egress-proxy:3128) me-reset request CONNECT
yang tidak membawa header Proxy-Authorization. curl mengirim auth itu secara
preemptive (kredensial ada di URL proxy), tapi klien HTTP Java (Gradle /
HttpURLConnection) menunggu tantangan 407 dulu -- dan proxy ini tidak pernah
mengirim 407, melainkan me-reset koneksi. Akibatnya Gradle tidak bisa
mengunduh dependensi (AGP, Kotlin, dsb) walau curl bisa.

Proxy ini mendengarkan di 127.0.0.1:3129 tanpa auth, menyuntikkan header
Proxy-Authorization yang benar ke setiap request, lalu meneruskannya ke
proxy upstream. Gradle diarahkan ke proxy lokal ini lewat systemProp di
gradle.properties proyek (bukan ke proxy upstream langsung).

Kredensial diambil dari environment (https_proxy / HTTPS_PROXY / HTTP_PROXY)
saat start -- TIDAK di-hardcode di file ini.

Jalankan (double-fork supaya bertahan setelah sesi exec selesai):
  python3 tools/forward-proxy.py --start
Berhenti:
  python3 tools/forward-proxy.py --stop
"""
import base64
import os
import signal
import socket
import sys
import threading
from urllib.parse import urlparse

LISTEN_HOST = "127.0.0.1"
LISTEN_PORT = 3129
PID_FILE = os.path.expanduser("~/.cache/move2link-forward-proxy.pid")
LOG_FILE = os.path.expanduser("~/.cache/move2link-forward-proxy.log")
TOKEN_FILE = os.path.expanduser("~/.cache/move2link-proxy-token")


def upstream_from_env():
    for var in ("https_proxy", "HTTPS_PROXY", "http_proxy", "HTTP_PROXY"):
        val = os.environ.get(var)
        if val:
            u = urlparse(val)
            if u.hostname and u.username and u.password:
                return u.hostname, u.port or 3128, u.username, u.password
    raise SystemExit("tidak ada kredensial proxy di env (https_proxy)")


def current_auth_b64(user, password):
    """Baca token terbaru: file token dulu (ditulis build.sh), lalu env."""
    try:
        with open(TOKEN_FILE) as f:
            tok = f.read().strip()
        if tok:
            return base64.b64encode(f"{user}:{tok}".encode())
    except OSError:
        pass
    return base64.b64encode(f"{user}:{password}".encode())


def recv_headers(conn):
    data = b""
    conn.settimeout(15)
    while b"\r\n\r\n" not in data and len(data) < 65536:
        chunk = conn.recv(4096)
        if not chunk:
            break
        data += chunk
    return data


def inject_auth(header_blob, auth_b64):
    """Ganti/tambah header Proxy-Authorization pada request HTTP mentah."""
    head, _, tail = header_blob.partition(b"\r\n\r\n")
    lines = head.split(b"\r\n")
    out = []
    seen = False
    for line in lines:
        if line.lower().startswith(b"proxy-authorization:"):
            out.append(b"Proxy-Authorization: Basic " + auth_b64)
            seen = True
        else:
            out.append(line)
    if not seen:
        out.insert(1, b"Proxy-Authorization: Basic " + auth_b64)
    return b"\r\n".join(out) + b"\r\n\r\n" + tail


def relay(a, b):
    try:
        while True:
            data = a.recv(65536)
            if not data:
                break
            b.sendall(data)
    except OSError:
        pass
    finally:
        try:
            b.shutdown(socket.SHUT_WR)
        except OSError:
            pass


def handle(client, upstream_host, upstream_port, auth_b64):
    try:
        req = recv_headers(client)
        if not req:
            return
        first_line = req.split(b"\r\n", 1)[0].decode("utf-8", "replace")
        if not first_line.upper().startswith(("CONNECT ", "GET ", "POST ", "HEAD ")):
            client.sendall(b"HTTP/1.1 400 Bad Request\r\n\r\n")
            return
        upstream = socket.create_connection((upstream_host, upstream_port), timeout=20)
        upstream.sendall(inject_auth(req, auth_b64))
        t1 = threading.Thread(target=relay, args=(client, upstream), daemon=True)
        t2 = threading.Thread(target=relay, args=(upstream, client), daemon=True)
        t1.start()
        t2.start()
        t1.join()
        t2.join()
        upstream.close()
    except Exception as exc:  # noqa: BLE001 - proxy tidak boleh mati karena satu request
        try:
            client.sendall(b"HTTP/1.1 502 Bad Gateway\r\n\r\n")
        except OSError:
            pass
        print(f"[proxy] error: {exc!r}", flush=True)
    finally:
        try:
            client.close()
        except OSError:
            pass


def serve():
    upstream_host, upstream_port, user, password = upstream_from_env()
    srv = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    srv.bind((LISTEN_HOST, LISTEN_PORT))
    srv.listen(64)
    print(
        f"[proxy] listening {LISTEN_HOST}:{LISTEN_PORT} -> {upstream_host}:{upstream_port} as {user}",
        flush=True,
    )
    while True:
        client, _ = srv.accept()
        auth_b64 = current_auth_b64(user, password)
        threading.Thread(
            target=handle, args=(client, upstream_host, upstream_port, auth_b64), daemon=True
        ).start()


def daemonize():
    """Double-fork supaya proses bertahan setelah sesi exec ditutup."""
    if os.fork() > 0:
        os._exit(0)
    os.setsid()
    if os.fork() > 0:
        os._exit(0)
    sys.stdout.flush()
    sys.stderr.flush()
    devnull = os.open(os.devnull, os.O_RDWR)
    os.dup2(devnull, sys.stdin.fileno())
    log_fd = os.open(LOG_FILE, os.O_WRONLY | os.O_CREAT | os.O_APPEND, 0o600)
    os.dup2(log_fd, sys.stdout.fileno())
    os.dup2(log_fd, sys.stderr.fileno())
    os.makedirs(os.path.dirname(PID_FILE), exist_ok=True)
    with open(PID_FILE, "w") as f:
        f.write(str(os.getpid()))


def read_pid():
    try:
        with open(PID_FILE) as f:
            return int(f.read().strip())
    except (OSError, ValueError):
        return None


if __name__ == "__main__":
    if "--stop" in sys.argv:
        killed = []
        pid = read_pid()
        if pid:
            try:
                os.kill(pid, signal.SIGTERM)
                killed.append(pid)
            except ProcessLookupError:
                pass
            try:
                os.remove(PID_FILE)
            except OSError:
                pass
        try:
            import subprocess

            out = subprocess.check_output(
                ["ss", "-ltnp"], text=True, stderr=subprocess.DEVNULL
            )
            for line in out.splitlines():
                if f"127.0.0.1:{LISTEN_PORT}" in line and "pid=" in line:
                    holder = int(line.split("pid=")[1].split(",")[0])
                    if holder != os.getpid() and holder not in killed:
                        try:
                            os.kill(holder, signal.SIGTERM)
                            killed.append(holder)
                        except ProcessLookupError:
                            pass
        except Exception:
            pass
        print(f"proxy dihentikan: {killed}" if killed else "tidak ada proxy jalan")
        sys.exit(0)
    if "--start" in sys.argv:
        pid = read_pid()
        if pid:
            try:
                os.kill(pid, 0)
                print(f"proxy sudah jalan (pid {pid})")
                sys.exit(0)
            except ProcessLookupError:
                pass
        daemonize()
        serve()
    else:
        serve()
