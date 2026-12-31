#!/usr/bin/env python3
"""WiFi Auto Login for Linux (Fedora KDE Plasma).
Checks the internet every 30 s; when the college Wi-Fi logs you out, it finds
the login page and signs you back in.

  wifi-auto-login.py --setup      save username/password (password goes to KDE Wallet)
  wifi-auto-login.py --once       one check, printed (for testing)
  wifi-auto-login.py              run forever (the systemd user service does this)
"""
import argparse, getpass, hashlib, html, http.cookiejar, ipaddress, json, os, re, shutil
import socket, ssl, subprocess, sys, time, urllib.parse, urllib.request
from datetime import datetime

CONF_DIR = os.path.join(os.environ.get("XDG_CONFIG_HOME", os.path.expanduser("~/.config")), "wifi-auto-login")
CONF = os.path.join(CONF_DIR, "config.json")
LOG = os.path.join(CONF_DIR, "log.txt")
INTERVAL = 30
UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36"
VERBOSE = False


def log(msg):
    line = f"{datetime.now():%d %b %H:%M:%S}  {msg}"
    print(line, flush=True) if VERBOSE or not sys.stdout.isatty() else None
    try:
        os.makedirs(CONF_DIR, exist_ok=True)
        with open(LOG, "a") as f:
            f.write(line + "\n")
        if os.path.getsize(LOG) > 200_000:
            lines = open(LOG).readlines()[-500:]
            open(LOG, "w").writelines(lines)
    except OSError:
        pass


def notify(msg):
    if shutil.which("notify-send"):
        subprocess.run(["notify-send", "-a", "WiFi Auto Login", "-i", "network-wireless", "WiFi Auto Login", msg],
                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

# ---------------------------------------------------------------- password storage

def secret_store(user, pw):
    if shutil.which("secret-tool"):
        r = subprocess.run(["secret-tool", "store", "--label=WiFi Auto Login", "app", "wifi-auto-login", "user", user],
                           input=pw.encode(), capture_output=True)
        if r.returncode == 0:
            return "wallet"
    return "file"


def secret_get(cfg):
    if cfg.get("pass_in") == "wallet":
        for _ in range(10):  # wallet may not be unlocked right after login
            r = subprocess.run(["secret-tool", "lookup", "app", "wifi-auto-login", "user", cfg["user"]], capture_output=True)
            if r.returncode == 0 and r.stdout:
                return r.stdout.decode()
            time.sleep(6)
        return ""
    return cfg.get("password", "")

# ---------------------------------------------------------------- HTTP

class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *a, **k):
        return None


class Resp:
    def __init__(self, code, location, body, url):
        self.code, self.location, self.body, self.url = code, location, body, url


class Session:
    def __init__(self):
        self.jar = http.cookiejar.CookieJar()

    def fetch(self, url, data=None, referer=None):
        ctx = ssl.create_default_context()
        # We only ever talk to the connectivity check (plain http) or the captive portal,
        # which very often uses a self-signed certificate. Accept it so login isn't blocked.
        if url.startswith("https"):
            ctx.check_hostname = False
            ctx.verify_mode = ssl.CERT_NONE
        op = urllib.request.build_opener(NoRedirect, urllib.request.HTTPCookieProcessor(self.jar),
                                         urllib.request.HTTPSHandler(context=ctx), urllib.request.ProxyHandler({}))
        req = urllib.request.Request(url, data=data.encode() if data is not None else None, headers={
            "User-Agent": UA, "Accept": "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
            "Cache-Control": "no-cache"})
        if referer:
            req.add_header("Referer", referer)
        if data is not None:
            req.add_header("Content-Type", "application/x-www-form-urlencoded")
        try:
            r = op.open(req, timeout=10)
        except urllib.error.HTTPError as e:
            r = e
        body = r.read(2_000_000).decode("utf-8", "replace")
        return Resp(r.getcode() if hasattr(r, "getcode") else r.code, r.headers.get("Location"), body, url)

# ---------------------------------------------------------------- parsing

ATTR = re.compile(r'([a-zA-Z_:][-\w:.]*)(?:\s*=\s*(?:"([^"]*)"|\'([^\']*)\'|([^\s>]+)))?')


def attrs(s):
    out = {}
    for m in ATTR.finditer(s):
        v = m.group(2) if m.group(2) is not None else m.group(3) if m.group(3) is not None else m.group(4)
        out[m.group(1).lower()] = html.unescape(v or "")
    return out


def has_login_form(body):
    return bool(re.search(r'(?i)type\s*=\s*["\']?password', body)) or "login.xml" in body


def parse_forms(body):
    pairs = [(m.group(1), m.group(2)) for m in re.finditer(r"(?is)<form\b([^>]*)>(.*?)</form>", body)]
    if not pairs and has_login_form(body):
        pairs = [("", body)]
    forms = []
    for fa_text, inner in pairs:
        fa = attrs(fa_text)
        f = {"name": fa.get("name") or fa.get("id"), "action": fa.get("action"),
             "method": (fa.get("method") or "get").lower(), "inputs": [], "has_password": False}
        for im in re.finditer(r"(?i)<(input|button|select|textarea)\b([^>]*)>", inner):
            a, tag = attrs(im.group(2)), im.group(1).lower()
            typ = a["type"].lower() if "type" in a else "submit" if tag == "button" else "text" if tag == "input" else tag
            val = a.get("value")
            if tag == "select":
                end = inner.lower().find("</select>", im.end())
                opts = [attrs(o) for o in re.findall(r"(?i)<option\b([^>]*)>", inner[im.end():end if end > 0 else im.end()])]
                sel = [o.get("value", "") for o in opts if "selected" in o]
                val = sel[0] if sel else (opts[0].get("value", "") if opts else "")
            if typ == "password":
                f["has_password"] = True
            f["inputs"].append({"type": typ, "name": a.get("name"), "value": val, "checked": "checked" in a})
        forms.append(f)
    return forms


def follow(s, r):
    for _ in range(6):
        nxt = None
        if 300 <= r.code < 400 and r.location:
            nxt = r.location
        elif not has_login_form(r.body):
            m = re.search(r'(?i)<meta[^>]+http-equiv\s*=\s*["\']?refresh[^>]*content\s*=\s*["\'][^"\']*url\s*=\s*([^"\'>]+)', r.body) \
                or re.search(r'(?i)(?:window\.|document\.|top\.|self\.)?location(?:\.href)?\s*(?:=|\.replace\(|\.assign\()\s*["\']([^"\']+)["\']', r.body)
            if m:
                nxt = m.group(1)
        if not nxt:
            return r
        r = s.fetch(urllib.parse.urljoin(r.url, html.unescape(nxt.strip())), referer=r.url)
    return r


def submit(s, page, form, fields):
    act = form["action"]
    action = page.url if not act or act.strip().startswith("javascript") else urllib.parse.urljoin(page.url, act.strip())
    q = urllib.parse.urlencode(fields)
    if form["method"] == "post":
        r = s.fetch(action, q, page.url)
    else:
        r = s.fetch(action.split("?")[0] + "?" + q, referer=page.url)
    for _ in range(4):
        if 300 <= r.code < 400 and r.location:
            r = s.fetch(urllib.parse.urljoin(r.url, r.location), referer=r.url)
    text = re.sub(r"\s+", " ", re.sub(r"<[^>]+>", " ", re.sub(r"(?is)<script.*?</script>|<style.*?</style>", " ", r.body))).strip()
    log("Sent. Portal replied: " + (text[:160] + "..." if len(text) > 160 else text))
    return True

# ---------------------------------------------------------------- portal types

def login_sophos(s, page, user, pw):
    log("Looks like a Sophos/Cyberoam login page")
    base = urllib.parse.urljoin(page.url, "/")
    data = urllib.parse.urlencode({"mode": "191", "username": user, "password": pw,
                                   "a": str(int(time.time() * 1000)), "producttype": "0"})
    r = s.fetch(urllib.parse.urljoin(base, "login.xml"), data, page.url)
    m = re.search(r"(?s)<message>\s*(?:<!\[CDATA\[)?(.*?)(?:\]\]>)?\s*</message>", r.body)
    log("Portal says: " + m.group(1).strip() if m else f"Sent (HTTP {r.code})")
    return True


def octal(s):
    return re.sub(r"\\([0-7]{1,3})", lambda m: chr(int(m.group(1), 8)), s).encode("latin-1")


def login_mikrotik(s, page, user, pw):
    m = re.search(r"hexMD5\(\s*'((?:\\[0-7]{1,3}|[^'])*)'\s*\+[^+]*\+\s*'((?:\\[0-7]{1,3}|[^'])*)'\s*\)", page.body)
    if not m:
        return False
    log("Looks like a MikroTik hotspot page")
    h = hashlib.md5(octal(m.group(1)) + pw.encode("latin-1", "replace") + octal(m.group(2))).hexdigest()
    form = next((f for f in parse_forms(page.body) if (f["name"] or "").lower() == "sendin"), None)
    if not form:
        return False
    fields = {i["name"]: i["value"] or "" for i in form["inputs"] if i["name"]}
    fields.update(username=user, password=h)
    return submit(s, page, form, fields)


def login_form(s, page, user, pw):
    form = next((f for f in parse_forms(page.body) if f["has_password"]), None)
    if not form:
        return False
    fields, user_set, submit_set, radios = {}, False, False, set()
    for i in form["inputs"]:
        n, t, v = i["name"], i["type"], i["value"] or ""
        if not n:
            continue
        if t == "password":
            fields[n] = pw
        elif t == "hidden":
            fields[n] = v
        elif t == "checkbox":
            fields[n] = v or "on"
        elif t == "radio":
            if n not in radios or i["checked"]:
                fields[n] = v or "on"; radios.add(n)
        elif t in ("submit", "image"):
            if not submit_set:
                fields[n] = v; submit_set = True
        elif t in ("button", "reset", "file"):
            pass
        elif t in ("text", "email", "tel", "number", "textarea") and not user_set:
            fields[n] = user; user_set = True
        else:
            fields[n] = v
    if not user_set:
        for k in fields:
            if re.search(r"(?i)user|login|email|^uid$|^id$", k) and not fields[k]:
                fields[k] = user; break
    log("Filling login form (" + ", ".join(fields) + ")")
    return submit(s, page, form, fields)

# ---------------------------------------------------------------- main check

def check_and_login(cfg, pw, check_url):
    s = Session()
    try:
        first = s.fetch(check_url)
    except Exception:
        return "nonet"
    if first.code == 204:
        return "online"
    log(f"Signed out by Wi-Fi (check returned {first.code}). Signing in...")
    try:
        page = follow(s, s.fetch(cfg["portal"]) if cfg.get("portal") else first)
        log(f"Login page: {page.url}")
        u = page.url.lower()
        if "httpclient.html" in u or "login.xml" in page.body or urllib.parse.urlsplit(page.url).port == 8090:
            sent = login_sophos(s, page, cfg["user"], pw)
        else:
            sent = False
            if "hexMD5(" in page.body and "sendin" in page.body.lower():
                sent = login_mikrotik(s, page, cfg["user"], pw)
            if not sent:
                sent = login_form(s, page, cfg["user"], pw)
        if not sent:
            log(f"Couldn't find a login form on {page.url}")
            return "failed"
        time.sleep(1.5)
        if s.fetch(check_url).code == 204:
            log("Signed back in")
            return "signedin"
        log("Still signed out after trying to log in")
        return "failed"
    except Exception as e:
        log(f"Login error: {e}")
        return "failed"


def load_cfg():
    try:
        return json.load(open(CONF))
    except Exception:
        return None


def setup():
    print("\n  WiFi Auto Login - setup")
    old = load_cfg() or {}
    user = input(f"  Wi-Fi username / roll number{' [' + old['user'] + ']' if old.get('user') else ''}: ").strip() or old.get("user", "")
    pw = getpass.getpass("  Wi-Fi password" + (" [Enter = keep saved]" if old else "") + ": ")
    portal = input("  Login page address (press Enter to auto-detect): ").strip() or old.get("portal", "")
    if not user or (not pw and not old):
        sys.exit("  Username and password are required.")
    cfg = {"user": user, "portal": portal}
    if pw:
        where = secret_store(user, pw)
        cfg["pass_in"] = where
        if where == "file":
            cfg["password"] = pw
            print("  (KDE Wallet not available - password saved in a file only you can read)")
        else:
            print("  Password saved in KDE Wallet.")
    else:
        cfg["pass_in"] = old.get("pass_in", "file")
        if "password" in old:
            cfg["password"] = old["password"]
    os.makedirs(CONF_DIR, exist_ok=True)
    fd = os.open(CONF, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
    with os.fdopen(fd, "w") as f:
        json.dump(cfg, f, indent=2)
    os.chmod(CONF, 0o600)
    return cfg


def main():
    global VERBOSE
    ap = argparse.ArgumentParser()
    ap.add_argument("--setup", action="store_true")
    ap.add_argument("--once", action="store_true")
    ap.add_argument("--check-url", default="http://connectivitycheck.gstatic.com/generate_204")
    a = ap.parse_args()
    VERBOSE = a.setup or a.once
    cfg = setup() if a.setup else load_cfg()
    if not cfg:
        sys.exit("Not set up yet. Run: wifi-auto-login.py --setup")
    pw = secret_get(cfg)
    if not pw:
        log("Couldn't read the password (KDE Wallet locked?). Run --setup again.")
    if a.setup or a.once:
        r = check_and_login(cfg, pw, a.check_url)
        print({"online": "  You're connected.", "signedin": "  Signed you in!", "nonet": "  No connection right now.",
               "failed": f"  Couldn't sign in - see {LOG}"}[r])
        return
    log("Started")
    fails = 0
    while True:
        r = check_and_login(cfg, pw, a.check_url)
        if r == "signedin":
            notify("Signed you back in to the Wi-Fi")
        fails = fails + 1 if r == "failed" else (fails if r == "nonet" else 0)
        if fails == 3:
            notify("Couldn't sign in to the Wi-Fi - check the log")
        time.sleep(300 if fails >= 3 else INTERVAL)


if __name__ == "__main__":
    main()
