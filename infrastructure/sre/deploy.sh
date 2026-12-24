#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
revision=${1:?Usage: deploy.sh APP_REVISION [INFRASTRUCTURE_REVISION]}
infra_revision=${2:-HEAD}
sha=$(git rev-parse --verify "${revision}^{commit}")
infra_sha=$(git rev-parse --verify "${infra_revision}^{commit}")
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/bundle/infrastructure/sre" "$tmp/infra"
git archive "$sha" backend frontend | tar -xf - -C "$tmp/bundle"
git archive "$infra_sha" infrastructure/sre | tar -xf - -C "$tmp/infra"
infra="$tmp/infra/infrastructure/sre"
cp "$infra"/compose.yaml "$tmp/bundle/infrastructure/sre/compose.yaml"
cp "$infra"/packaging/backend.Dockerfile "$tmp/bundle/backend/Dockerfile"
cp "$infra"/packaging/backend.dockerignore "$tmp/bundle/backend/.dockerignore"
cp "$infra"/packaging/frontend.Dockerfile "$tmp/bundle/frontend/Dockerfile"
cp "$infra"/packaging/frontend.dockerignore "$tmp/bundle/frontend/.dockerignore"
cp "$infra"/packaging/nginx.conf "$tmp/bundle/frontend/nginx.conf"
printf '%s\n' "$sha" > "$tmp/bundle/GIT_REVISION"
printf '%s\n' "$infra_sha" > "$tmp/bundle/INFRASTRUCTURE_REVISION"
COPYFILE_DISABLE=1 tar -cf "$tmp/bundle.tar" -C "$tmp/bundle" .
remote="/tmp/loginguard-${sha}-$$.tar"
scp "$tmp/bundle.tar" "eval-01:$remote"
ssh eval-01 sudo -n bash -s -- "$sha" "$remote" \
  < "$infra/remote-deploy.sh"