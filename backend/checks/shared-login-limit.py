"""Run the login rate-limit contract against two LoginGuard JVMs and disposable stores."""

import argparse
import concurrent.futures
import contextlib
import http.cookiejar
import json
import os
from pathlib import Path
import re
import secrets
import socket
import subprocess
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request

WINDOW = 12
ATTEMPTS = 3
MAX_KEYS = 2
FIXED_KEY = "loginguard:login:fixed-window"
BUCKET_PREFIX = f"loginguard:login:{{token-bucket:{ATTEMPTS}:{WINDOW * 1000}:{MAX_KEYS}}}"
BUCKET_KEY = BUCKET_PREFIX + ":state"
BUCKET_EXPIRY = BUCKET_PREFIX + ":expiry"
EMAIL = "rate-limit-check@example.test"


def command(*args, env=None):
    return subprocess.check_output(args, text=True, env=env, timeout=90).strip()


def wait_until(probe, seconds):
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        if result := probe():
            return result
        time.sleep(0.1)
    raise AssertionError(f"Condition did not become true within {seconds} seconds")


def container(stack, image, port, *options, env=None, host_port=""):
    container_id = command(
        "docker", "run", "-d", "-p", f"127.0.0.1:{host_port}:{port}", *options, image, env=env
    )
    stack.callback(command, "docker", "rm", "-fv", container_id)
    endpoint = command("docker", "port", container_id, f"{port}/tcp")
    return container_id, endpoint.rsplit(":", 1)[1]


def start_app(stack, jar, work, mode, replica, env):
    logfile = work / f"{mode}-{replica}.log"
    with logfile.open("w") as output:
        process = subprocess.Popen(
            ["java", "-jar", jar, "--server.port=0", "--server.address=127.0.0.1"],
            env={**env, "LOGINGUARD_LOGIN_RATE_LIMIT_STORE": mode},
            stdout=output,
            stderr=subprocess.STDOUT,
        )

    def stop():
        if process.poll() is None:
            process.terminate()
            try:
                process.wait(timeout=15)
            except subprocess.TimeoutExpired:
                process.kill()
                process.wait(timeout=5)

    def port():
        log = logfile.read_text()
        if process.poll() is not None:
            raise RuntimeError(f"{mode} replica {replica} exited during startup\n{log}")
        match = re.search(r"Tomcat started on port (\d+)", log)
        return match and match[1]

    stack.callback(stop)
    return f"http://127.0.0.1:{wait_until(port, 45)}"


class Browser:
    def __init__(self, base):
        self.base = base
        self.opener = urllib.request.build_opener(
            urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar())
        )

    def request(self, path, body=None, headers=None):
        request = urllib.request.Request(self.base + path, body, headers or {})
        try:
            response = self.opener.open(request, timeout=5)
        except urllib.error.HTTPError as error:
            response = error
        with response:
            return response.code, response.headers, response.read()

    def prepare_login(self, email, password):
        status, _, payload = self.request("/api/csrf")
        assert status == 200, status
        csrf = json.loads(payload)
        body = urllib.parse.urlencode({"email": email, "password": password}).encode()
        headers = {csrf["headerName"]: csrf["token"]}
        return lambda: self.request("/api/login", body, headers)


def assert_limit(algorithm, mode, bases, redis):
    clients = [Browser(bases[index % 2]) for index in range(8)]
    logins = [client.prepare_login(EMAIL, "wrong password") for client in clients]

    def seconds_into_window():
        if mode == "memory":
            return time.time() % WINDOW
        seconds, micros = map(int, redis("TIME").splitlines())
        return (seconds + micros / 1_000_000) % WINDOW

    fixed = algorithm == "fixed-window"
    if fixed:
        wait_until(lambda: seconds_into_window() < 4, WINDOW + 2)
    # Submit once on each replica before racing the remaining HTTP requests.
    first = [logins[0](), logins[1]()]
    assert [response[0] for response in first] == [401, 401], first
    expiry = redis("PEXPIRETIME", FIXED_KEY) if fixed and mode == "redis" else None
    with concurrent.futures.ThreadPoolExecutor() as pool:
        results = first + list(pool.map(lambda login: login(), logins[2:]))

    statuses = [response[0] for response in results]
    allowance = ATTEMPTS if mode == "redis" else ATTEMPTS * 2
    assert sorted(statuses) == [401] * allowance + [429] * (len(logins) - allowance), statuses
    if mode == "memory":
        for group in (statuses[::2], statuses[1::2]):
            assert sorted(group) == [401, 401, 401, 429], group
    delays = [int(headers["Retry-After"]) for status, headers, _ in results if status == 429]
    max_delay = WINDOW if fixed else WINDOW // ATTEMPTS
    assert all(0 < delay <= max_delay for delay in delays), delays
    print(f"{mode}: {statuses.count(401)} admitted, {statuses.count(429)} throttled", flush=True)

    retry_at = time.monotonic() + max(delays)
    if mode == "redis":
        second = Browser(bases[1]).prepare_login("another@example.test", "wrong password")()
        third_login = Browser(bases[0]).prepare_login("at-capacity@example.test", "wrong password")
        third = third_login()
        assert second[0] == 401 and third[0] == 429, (second[0], third[0])
        key = FIXED_KEY if fixed else BUCKET_KEY
        assert redis("HLEN", key) == "2"
        assert 0 < int(redis("PTTL", key)) <= WINDOW * 1000
        if fixed:
            assert int(expiry) > 0 and redis("PEXPIRETIME", key) == expiry
            wait_until(lambda: redis("EXISTS", key) == "0", WINDOW + 2)
        else:
            assert redis("ZCARD", BUCKET_EXPIRY) == "2"
            time.sleep(int(third[1]["Retry-After"]))
            assert redis("EXISTS", key) == "1"
            assert third_login()[0] == 401
        print("redis: independent email and shared key capacity confirmed", flush=True)

    # Respect the advertised delay for the same email even if the key expired sooner.
    time.sleep(max(0, retry_at - time.monotonic()))
    return clients[0]


def main(jar, algorithm):
    password = secrets.token_urlsafe(32)
    env = {
        **os.environ,
        "POSTGRES_DB": "loginguard_check",
        "POSTGRES_USER": "loginguard_check",
        "POSTGRES_PASSWORD": password,
        "SPRING_PROFILES_ACTIVE": "local-demo",
        "LOGINGUARD_DEMO_EMAIL": EMAIL,
        "LOGINGUARD_DEMO_PASSWORD": password,
        "LOGINGUARD_LOGIN_RATE_LIMIT_ALGORITHM": algorithm,
        "LOGINGUARD_LOGIN_RATE_LIMIT_ATTEMPTS": str(ATTEMPTS),
        "LOGINGUARD_LOGIN_RATE_LIMIT_WINDOW": f"{WINDOW}s",
        "LOGINGUARD_LOGIN_RATE_LIMIT_MAX_KEYS": str(MAX_KEYS),
        "LOGINGUARD_LOGIN_RATE_LIMIT_REDIS_KEY_SECRET": secrets.token_urlsafe(32),
        "SPRING_DATA_REDIS_HOST": "127.0.0.1",
        "SPRING_DATA_REDIS_DATABASE": "0",
    }
    env.pop("SPRING_DATA_REDIS_URL", None)
    with tempfile.TemporaryDirectory() as directory, contextlib.ExitStack() as stores:
        postgres, env["POSTGRES_PORT"] = container(
            stores, "postgres:17", 5432, "--env", "POSTGRES_DB", "--env", "POSTGRES_USER",
            "--env", "POSTGRES_PASSWORD", env=env
        )
        wait_until(
            lambda: subprocess.run(
                ["docker", "exec", postgres, "pg_isready", "-h", "127.0.0.1"],
                stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=5
            ).returncode == 0, 30
        )
        # Docker may assign a different port after restart when it chooses the mapping.
        with socket.socket() as listener:
            listener.bind(("127.0.0.1", 0))
            redis_port = listener.getsockname()[1]
        redis_id, env["SPRING_DATA_REDIS_PORT"] = container(
            stores, "redis:8-alpine", 6379, host_port=redis_port
        )

        def redis(*args):
            return command("docker", "exec", redis_id, "redis-cli", "--raw", *args)

        for mode in ("memory", "redis"):
            with contextlib.ExitStack() as apps:
                bases = [start_app(apps, jar, Path(directory), mode, replica, env) for replica in (1, 2)]
                browser = assert_limit(algorithm, mode, bases, redis)
                assert browser.prepare_login(EMAIL, password)()[0] == 204
                if mode == "redis":
                    keys = (FIXED_KEY,) if algorithm == "fixed-window" else (BUCKET_KEY, BUCKET_EXPIRY)
                    wait_until(lambda: redis("EXISTS", *keys) == "0", WINDOW + 2)
                    print("redis: state expired after idle time", flush=True)
                    command("docker", "stop", "-t", "1", redis_id)
                    for base in bases:
                        fresh = Browser(base)
                        assert fresh.request("/api/health")[0] == 200
                        assert fresh.prepare_login(EMAIL, password)()[0] == 503
                    assert browser.request("/api/account")[0] == 200
                    command("docker", "start", redis_id)
                    login = Browser(bases[1])
                    wait_until(lambda: login.prepare_login(EMAIL, password)()[0] == 204, 15)
                    print("redis: 503 on both replicas during outage, health and session intact, login recovered")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("jar", type=Path)
    parser.add_argument("--algorithm", choices=("token-bucket", "fixed-window"), default="token-bucket")
    args = parser.parse_args()
    main(args.jar.resolve(strict=True), args.algorithm)
