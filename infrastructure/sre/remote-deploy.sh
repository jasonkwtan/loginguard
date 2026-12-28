#!/usr/bin/env bash
set -euo pipefail
sha=${1:?}
archive=${2:?}
[[ "$sha" =~ ^[0-9a-f]{40}$ && "$archive" == /tmp/loginguard-"$sha"-*.tar ]] || exit 1
base=/opt/loginguard
release="$base/releases/$sha-$(date +%s)"
install -d -m 755 "$base/releases" "$base/shared"
umask 077
if [[ ! -f "$base/shared/.env" ]]; then
  printf 'POSTGRES_PASSWORD=%s\nDEMO_PASSWORD=%s\n' "$(openssl rand -hex 24)" "$(openssl rand -hex 24)" > "$base/shared/.env"
fi
mkdir "$release"
tar -xf "$archive" -C "$release"
rm "$archive"
cd "$release/infrastructure/sre"
docker compose --env-file "$base/shared/.env" up -d --build --wait --wait-timeout 300
ln -sfn "$release" "$base/current"
echo "Deployed $sha to $release"
