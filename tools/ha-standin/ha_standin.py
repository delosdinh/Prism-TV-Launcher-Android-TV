#!/usr/bin/env python3
"""A stand-in Home Assistant, for trying Prism TV's Smart Home on a TV without one.

Python 3.8+, standard library only. It answers the parts of Home Assistant's API that Prism uses:
the REST API (/api/, /api/config, camera pictures and motion-JPEG feeds), the WebSocket API
(get_states, the area/device/entity registries, subscribe_entities, call_service) and sign-in
(/auth/authorize, /auth/token, /auth/revoke). Its home has a few lights, a switch, a fan, a scene,
blinds and two cameras whose pictures move, all in memory.

    python ha_standin.py                      # http://127.0.0.1:8123
    python ha_standin.py --host 0.0.0.0       # reachable from the network

From a TV over adb, without opening the computer's firewall:

    adb reverse tcp:8123 tcp:8123             # the TV's 127.0.0.1:8123 is this computer's

then in Prism: Settings > Smart Home > Another Home Assistant, and sign in on the phone page with
the address http://127.0.0.1:8123 and the long-lived token printed at start (or open the page on
this computer). Not a real Home Assistant: no security worth the name, so keep it on 127.0.0.1.
"""

import argparse
import asyncio
import base64
import hashlib
import json
import secrets
import struct
import time
import urllib.parse
import zlib

LONG_LIVED_TOKEN = "prism-standin-token"
NAME = "Stand-in Home"
VERSION = "2025.11.0"

AREAS = [("lounge", "Lounge"), ("kitchen", "Kitchen"), ("bedroom", "Bedroom"), ("garden", "Garden")]


def _entities():
    def light(name, area, on, brightness=None):
        attrs = {"friendly_name": name, "supported_color_modes": ["brightness"] if brightness is not None else ["onoff"],
                 "color_mode": ("brightness" if brightness is not None else "onoff") if on else None}
        if brightness is not None:
            attrs["brightness"] = brightness if on else None
        return ("on" if on else "off"), attrs, area

    return {
        "light.lounge_lamp": light("Lounge Lamp", "lounge", True, 178),
        "light.ceiling": light("Ceiling Light", "lounge", False, 255),
        "light.kitchen": light("Kitchen Lights", "kitchen", True, 255),
        "light.bedside": light("Bedside Lamp", "bedroom", False),
        "switch.kettle": ("off", {"friendly_name": "Kettle"}, "kitchen"),
        "fan.ceiling_fan": ("off", {"friendly_name": "Ceiling Fan", "supported_features": 0}, "bedroom"),
        "input_boolean.guest_mode": ("off", {"friendly_name": "Guest Mode"}, None),
        "scene.movie_time": ("2025-11-01T20:00:00+00:00", {"friendly_name": "Movie Time"}, None),
        "cover.lounge_blinds": ("closed", {"friendly_name": "Lounge Blinds", "supported_features": 3, "device_class": "blind"}, "lounge"),
        "switch.child_lock": ("off", {"friendly_name": "Kettle Child Lock"}, "kitchen"),  # a setting: never a default tile
        "camera.front_door": ("idle", {"friendly_name": "Front Door", "supported_features": 0}, "garden"),
        "camera.garden": ("idle", {"friendly_name": "Garden", "supported_features": 0}, "garden"),
    }


class Home:
    def __init__(self):
        self.states = {}
        self.area = {}
        for eid, (state, attrs, area) in _entities().items():
            self.states[eid] = {"s": state, "a": attrs, "lc": time.time()}
            self.area[eid] = area
        self.listeners = set()

    def full(self, eid):
        st = self.states[eid]
        return {"entity_id": eid, "state": st["s"], "attributes": st["a"], "last_changed": _iso(st["lc"]),
                "last_updated": _iso(st["lc"]), "context": {"id": secrets.token_hex(13), "parent_id": None, "user_id": None}}

    def compressed(self, eid):
        st = self.states[eid]
        return {"s": st["s"], "a": st["a"], "c": secrets.token_hex(13), "lc": st["lc"]}

    def set(self, eid, state=None, **attrs):
        st = self.states[eid]
        plus = {}
        if state is not None and state != st["s"]:
            st["s"] = state
            st["lc"] = time.time()
            plus["s"] = state
            plus["lc"] = st["lc"]
        changed = {k: v for k, v in attrs.items() if st["a"].get(k) != v}
        if changed:
            st["a"].update(changed)
            plus["a"] = changed
        if plus:
            plus["c"] = secrets.token_hex(13)
            for listener in list(self.listeners):
                listener(eid, plus)

    def call(self, domain, service, eid, data):
        if eid not in self.states:
            raise KeyError(eid)
        kind = eid.split(".")[0]
        st = self.states[eid]
        on = st["s"] == "on"
        if kind == "light":
            dims = "brightness" in st["a"]
            if service == "toggle":
                service = "turn_off" if on else "turn_on"
            if service == "turn_on":
                pct = data.get("brightness_pct")
                b = round(int(pct) * 255 / 100) if pct is not None else (st["a"].get("brightness") or 255)
                if pct is not None and int(pct) <= 0:
                    self.set(eid, "off", brightness=None, color_mode=None)
                else:
                    self.set(eid, "on", **({"brightness": b, "color_mode": "brightness"} if dims else {"color_mode": "onoff"}))
            elif service == "turn_off":
                self.set(eid, "off", **({"brightness": None} if dims else {}), color_mode=None)
            else:
                raise ValueError(service)
        elif kind in ("switch", "fan", "input_boolean"):
            if service == "toggle":
                service = "turn_off" if on else "turn_on"
            if service not in ("turn_on", "turn_off"):
                raise ValueError(service)
            self.set(eid, "on" if service == "turn_on" else "off")
        elif kind == "scene" and service == "turn_on":
            self.set(eid, _iso(time.time()))
            self.set("light.lounge_lamp", "on", brightness=51, color_mode="brightness")
            self.set("light.ceiling", "off", brightness=None, color_mode=None)
        elif kind == "cover" and service in ("toggle", "open_cover", "close_cover"):
            opening = service == "open_cover" or (service == "toggle" and st["s"] in ("closed", "closing"))
            self.set(eid, "opening" if opening else "closing")
            asyncio.get_event_loop().call_later(3, lambda: self.set(eid, "open" if opening else "closed"))
        else:
            raise ValueError(service)


def _iso(t):
    return time.strftime("%Y-%m-%dT%H:%M:%S+00:00", time.gmtime(t))


# ---------------------------------------------------------------------------------------- pictures

def _png(width, height, rows):
    def chunk(tag, data):
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)
    raw = b"".join(b"\x00" + r for r in rows)
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(raw, 6)) + chunk(b"IEND", b""))


def _frames(seed, count=12, width=640, height=360):
    """Pictures that move: a sky-to-ground gradient, with a light sweeping across and a ticking bar."""
    out = []
    top = (40, 70, 120) if seed == 0 else (90, 120, 80)
    bottom = (20, 24, 30) if seed == 0 else (30, 50, 25)
    base_rows = []
    for y in range(height):
        t = y / (height - 1)
        c = bytes(int(top[i] + (bottom[i] - top[i]) * t) for i in range(3))
        base_rows.append(c * width)
    for f in range(count):
        x0 = int((f / count) * (width - 80))
        rows = []
        for y, row in enumerate(base_rows):
            r = bytearray(row)
            if height // 4 < y < height * 3 // 4:
                r[x0 * 3:(x0 + 80) * 3] = bytes((230, 220, 170)) * 80
            if y > height - 24:
                n = (f + 1) * width // count
                r[0:n * 3] = bytes((255, 255, 255)) * n
            rows.append(bytes(r))
        out.append(_png(width, height, rows))
    return out


# ---------------------------------------------------------------------------------------- server

class Server:
    def __init__(self, home, frames):
        self.home = home
        self.frames = frames
        self.codes = {}
        self.refresh = {}
        self.access = {LONG_LIVED_TOKEN}

    def authorised(self, headers):
        h = headers.get("authorization", "")
        return h.startswith("Bearer ") and h[7:] in self.access

    async def handle(self, reader, writer):
        try:
            while True:
                line = await reader.readline()
                if not line:
                    return
                method, target, _ = line.decode("latin-1").split(" ", 2)
                headers = {}
                while True:
                    h = (await reader.readline()).decode("latin-1").rstrip("\r\n")
                    if not h:
                        break
                    k, _, v = h.partition(":")
                    headers[k.strip().lower()] = v.strip()
                body = await reader.readexactly(int(headers.get("content-length", "0") or 0))
                url = urllib.parse.urlsplit(target)
                query = dict(urllib.parse.parse_qsl(url.query))
                if url.path == "/api/websocket" and headers.get("upgrade", "").lower() == "websocket":
                    await self.websocket(reader, writer, headers)
                    return
                if url.path.startswith("/api/camera_proxy_stream/"):
                    await self.mjpeg(writer, headers, url.path.rsplit("/", 1)[1])
                    return
                status, ctype, data, extra = self.route(method, url.path, query, headers, body)
                head = "HTTP/1.1 %s\r\nContent-Type: %s\r\nContent-Length: %d\r\n" % (status, ctype, len(data))
                for k, v in extra.items():
                    head += "%s: %s\r\n" % (k, v)
                writer.write(head.encode() + b"\r\n" + data)
                await writer.drain()
        except (ConnectionError, asyncio.IncompleteReadError, ValueError):
            pass
        finally:
            writer.close()

    def route(self, method, path, query, headers, body):
        js = "application/json"
        if path in ("/api/", "/api"):
            if not self.authorised(headers):
                return "401 Unauthorized", "text/plain", b"401: Unauthorized", {}
            return "200 OK", js, b'{"message":"API running."}', {}
        if path == "/api/config":
            if not self.authorised(headers):
                return "401 Unauthorized", "text/plain", b"401: Unauthorized", {}
            return "200 OK", js, json.dumps({"location_name": NAME, "version": VERSION}).encode(), {}
        if path.startswith("/api/camera_proxy/"):
            if not self.authorised(headers):
                return "401 Unauthorized", "text/plain", b"401: Unauthorized", {}
            eid = path.rsplit("/", 1)[1]
            if eid not in self.frames:
                return "404 Not Found", "text/plain", b"", {}
            frames = self.frames[eid]
            return "200 OK", "image/png", frames[int(time.time() * 2) % len(frames)], {}
        if path == "/auth/authorize" and method == "GET":
            # Home Assistant's own page asks for a user name and password; the stand-in just asks.
            redirect = query.get("redirect_uri", "")
            code = secrets.token_hex(16)
            self.codes[code] = query.get("client_id", "")
            target = redirect + ("&" if "?" in redirect else "?") + urllib.parse.urlencode({"code": code, "state": query.get("state", "")})
            page = ("<!doctype html><meta name=viewport content='width=device-width'><title>%s</title>"
                    "<body style='font:17px system-ui;margin:40px'><h2>%s (stand-in)</h2><p>Sign in as the test user?</p>"
                    "<p><a href='%s' style='font-size:20px'>Sign In</a></p>" % (NAME, NAME, target.replace("'", "%27")))
            return "200 OK", "text/html; charset=utf-8", page.encode(), {}
        if path == "/auth/token" and method == "POST":
            form = dict(urllib.parse.parse_qsl(body.decode()))
            grant = form.get("grant_type")
            if grant == "authorization_code" and form.get("code") in self.codes:
                client = self.codes.pop(form["code"])
                rt = secrets.token_hex(32)
                self.refresh[rt] = client
                return "200 OK", js, json.dumps(self._tokens(rt)).encode(), {}
            if grant == "refresh_token" and self.refresh.get(form.get("refresh_token")) == form.get("client_id"):
                t = self._tokens(None)
                return "200 OK", js, json.dumps(t).encode(), {}
            if form.get("action") == "revoke":
                self.refresh.pop(form.get("token"), None)
                return "200 OK", js, b"{}", {}
            return "400 Bad Request", js, b'{"error":"invalid_grant"}', {}
        if path == "/auth/revoke" and method == "POST":
            form = dict(urllib.parse.parse_qsl(body.decode()))
            self.refresh.pop(form.get("token"), None)
            return "200 OK", js, b"{}", {}
        return "404 Not Found", "text/plain", b"404: Not Found", {}

    def _tokens(self, refresh_token):
        at = secrets.token_hex(24)
        self.access.add(at)
        t = {"access_token": at, "token_type": "Bearer", "expires_in": 1800}
        if refresh_token:
            t["refresh_token"] = refresh_token
        return t

    async def mjpeg(self, writer, headers, eid):
        if not self.authorised(headers) or eid not in self.frames:
            writer.write(b"HTTP/1.1 401 Unauthorized\r\nContent-Length: 0\r\n\r\n")
            await writer.drain()
            return
        writer.write(b"HTTP/1.1 200 OK\r\nContent-Type: multipart/x-mixed-replace;boundary=--frameboundary\r\n\r\n")
        frames = self.frames[eid]
        i = 0
        while True:
            f = frames[i % len(frames)]
            writer.write(b"--frameboundary\r\nContent-Type: image/png\r\nContent-Length: %d\r\n\r\n" % len(f) + f + b"\r\n")
            await writer.drain()
            i += 1
            await asyncio.sleep(0.25)

    # ------------------------------------------------------------------------------ WebSocket

    async def websocket(self, reader, writer, headers):
        key = headers.get("sec-websocket-key", "")
        accept = base64.b64encode(hashlib.sha1((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").encode()).digest()).decode()
        writer.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                      "Sec-WebSocket-Accept: %s\r\n\r\n" % accept).encode())
        lock = asyncio.Lock()

        async def send(obj):
            data = json.dumps(obj).encode()
            n = len(data)
            head = bytes([0x81]) + (bytes([n]) if n < 126 else (bytes([126]) + struct.pack(">H", n) if n < 65536 else bytes([127]) + struct.pack(">Q", n)))
            async with lock:
                writer.write(head + data)
                await writer.drain()

        subs = {}
        authed = False
        await send({"type": "auth_required", "ha_version": VERSION})
        try:
            while True:
                b0, b1 = await reader.readexactly(2)
                op = b0 & 0x0F
                n = b1 & 0x7F
                if n == 126:
                    n = struct.unpack(">H", await reader.readexactly(2))[0]
                elif n == 127:
                    n = struct.unpack(">Q", await reader.readexactly(8))[0]
                mask = await reader.readexactly(4) if b1 & 0x80 else b"\0\0\0\0"
                payload = bytes(c ^ mask[i % 4] for i, c in enumerate(await reader.readexactly(n)))
                if op == 8:
                    return
                if op == 9:
                    async with lock:
                        writer.write(bytes([0x8A, len(payload)]) + payload)
                    continue
                if op != 1:
                    continue
                msg = json.loads(payload)
                if not authed:
                    if msg.get("type") == "auth" and msg.get("access_token") in self.access:
                        authed = True
                        await send({"type": "auth_ok", "ha_version": VERSION})
                    else:
                        await send({"type": "auth_invalid", "message": "Invalid access token or password"})
                        return
                    continue
                await self.command(msg, send, subs)
        except (ConnectionError, asyncio.IncompleteReadError):
            pass
        finally:
            for listener in subs.values():
                self.home.listeners.discard(listener)
            writer.close()

    async def command(self, msg, send, subs):
        mid = msg.get("id")
        kind = msg.get("type")
        home = self.home

        def ok(result=None):
            return send({"id": mid, "type": "result", "success": True, "result": result})

        if kind == "get_states":
            await ok([home.full(e) for e in home.states])
        elif kind == "config/area_registry/list":
            await ok([{"area_id": a, "name": n, "aliases": [], "floor_id": None, "icon": None, "labels": [], "picture": None} for a, n in AREAS])
        elif kind == "config/device_registry/list":
            await ok([{"id": "dev_kettle", "area_id": "kitchen", "name": "Kettle", "name_by_user": None}])
        elif kind == "config/entity_registry/list_for_display":
            ents = []
            for e in home.states:
                row = {"ei": e}
                if e.startswith("switch.kettle") or e == "switch.child_lock":
                    row["di"] = "dev_kettle"
                elif home.area[e]:
                    row["ai"] = home.area[e]
                if e == "switch.child_lock":
                    row["ec"] = 0
                ents.append(row)
            await ok({"entity_categories": {"0": "config", "1": "diagnostic"}, "entities": ents})
        elif kind == "subscribe_entities":
            wanted = msg.get("entity_ids") or list(home.states)
            wanted = [e for e in wanted if e in home.states]

            def listener(eid, plus, wanted=set(wanted)):
                if eid in wanted:
                    asyncio.ensure_future(send({"id": mid, "type": "event", "event": {"c": {eid: {"+": plus}}}}))

            subs[mid] = listener
            home.listeners.add(listener)
            await ok()
            await send({"id": mid, "type": "event", "event": {"a": {e: home.compressed(e) for e in wanted}}})
        elif kind == "unsubscribe_events":
            listener = subs.pop(msg.get("subscription"), None)
            if listener:
                home.listeners.discard(listener)
                await ok()
            else:
                await send({"id": mid, "type": "result", "success": False, "error": {"code": "not_found", "message": "Subscription not found."}})
        elif kind == "call_service":
            target = (msg.get("target") or {}).get("entity_id") or (msg.get("service_data") or {}).get("entity_id")
            try:
                home.call(msg.get("domain"), msg.get("service"), target, msg.get("service_data") or {})
                await ok({"context": {"id": secrets.token_hex(13)}})
            except (KeyError, ValueError) as e:
                await send({"id": mid, "type": "result", "success": False, "error": {"code": "not_found", "message": "Service or entity not found: %s" % e}})
        elif kind == "camera/stream":
            await send({"id": mid, "type": "result", "success": False,
                        "error": {"code": "start_stream_failed", "message": "%s does not support play stream service" % msg.get("entity_id")}})
        elif kind == "ping":
            await send({"id": mid, "type": "pong"})
        else:
            await send({"id": mid, "type": "result", "success": False, "error": {"code": "unknown_command", "message": "Unknown command."}})


async def main():
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--host", default="127.0.0.1")
    ap.add_argument("--port", type=int, default=8123)
    args = ap.parse_args()
    frames = {"camera.front_door": _frames(0), "camera.garden": _frames(1)}
    server = Server(Home(), frames)
    srv = await asyncio.start_server(server.handle, args.host, args.port)
    print("Stand-in Home Assistant at http://%s:%d" % (args.host, args.port))
    print("Long-lived access token: %s" % LONG_LIVED_TOKEN, flush=True)
    async with srv:
        await srv.serve_forever()


if __name__ == "__main__":
    try:
        asyncio.run(main())
    except KeyboardInterrupt:
        pass
