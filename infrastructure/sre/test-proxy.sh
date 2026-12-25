#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."

tmp=$(mktemp -d)
suffix=$(printf '%s' "${tmp##*.}" | tr '[:upper:]' '[:lower:]')
prefix="loginguard-proxy-$suffix"
network="$prefix"
frontend="$prefix-frontend"
first="$prefix-first"
second="$prefix-second"

cleanup() {
    docker rm -f "$frontend" "$first" "$second" >/dev/null 2>&1 || true
    docker network rm "$network" >/dev/null 2>&1 || true
    docker image rm "$frontend" >/dev/null 2>&1 || true
    rm -rf "$tmp"
}
trap cleanup EXIT

git archive HEAD frontend | tar -xf - -C "$tmp"
cp infrastructure/sre/packaging/frontend.Dockerfile "$tmp/frontend/Dockerfile"
cp infrastructure/sre/packaging/frontend.dockerignore "$tmp/frontend/.dockerignore"
cp infrastructure/sre/packaging/nginx.conf "$tmp/frontend/nginx.conf"
docker build -t "$frontend" "$tmp/frontend"
docker network create "$network" >/dev/null

start_backend() {
    docker run --detach --name "$1" --network "$network" --network-alias backend \
        --user 101:101 busybox:1.37 sh -ec '
            mkdir -p /tmp/http/api
            printf "%s" "$1" > /tmp/http/api/health
            exec httpd -f -p 8080 -h /tmp/http
        ' _ "$2" >/dev/null
}

wait_for_proxy() {
    local expected=$1
    local attempt
    for attempt in {1..30}; do
        if [[ $(docker exec "$frontend" wget -q -T 2 -O - http://127.0.0.1:8080/api/health 2>/dev/null) == "$expected" ]]; then
            return 0
        fi
        sleep 1
    done
    docker logs "$frontend" >&2
    printf 'Proxy did not reach the %s backend.\n' "$expected" >&2
    return 1
}

start_backend "$first" first
docker run --detach --name "$frontend" --network "$network" "$frontend" >/dev/null
test "$(docker exec "$frontend" id -u)" -ne 0
wait_for_proxy first

# Overlap the containers so Docker cannot assign the replacement the old IP.
start_backend "$second" replacement
docker rm -f "$first" >/dev/null
wait_for_proxy replacement
echo "Non-root Nginx reached the replacement backend."
