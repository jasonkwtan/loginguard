"""Run as root inside the lab to check authentication through the Nginx HTTP ingress."""
import http.cookiejar
import json
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

env = dict(line.split("=", 1) for line in Path("/opt/loginguard/shared/.env").read_text().splitlines())
jar = http.cookiejar.CookieJar()
client = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(jar))


def request(path, data=None, headers=None):
    req = urllib.request.Request("http://127.0.0.1:8088" + path, data=data, headers=headers or {})
    try:
        with client.open(req, timeout=15) as response:
            return response.status, response.read()
    except urllib.error.HTTPError as error:
        return error.code, error.read()


def csrf():
    status, body = request("/api/csrf")
    assert status == 200
    token = json.loads(body)
    return {token["headerName"]: token["token"]}


assert request("/")[0] == 200
assert json.loads(request("/api/health")[1])["status"] == "UP"
assert request("/api/account")[0] == 401
credentials = urllib.parse.urlencode({"email": "demo@example.test", "password": env["DEMO_PASSWORD"]}).encode()
assert request("/api/login", credentials, csrf())[0] == 204
status, body = request("/api/account")
assert status == 200 and b"demo@example.test" in body
assert request("/api/logout", b"", csrf())[0] == 204
assert request("/api/account")[0] == 401
print("Health, anonymous access, sign-in, account and sign-out passed.")
