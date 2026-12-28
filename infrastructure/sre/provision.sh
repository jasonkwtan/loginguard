#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
command -v multipass >/dev/null || { echo "Install Multipass first" >&2; exit 1; }
if multipass info eval-01 >/dev/null 2>&1; then
  echo "eval-01 already exists. Use multipass start eval-01 if stopped." >&2
  exit 1
fi
mkdir -p "$HOME/.ssh"
chmod 700 "$HOME/.ssh"
key="$HOME/.ssh/sre-multipass-key"
if [[ ! -f "$key" ]]; then
  ssh-keygen -q -t ed25519 -N '' -C sre-multipass -f "$key"
fi
tmp=$(mktemp)
trap 'rm -f "$tmp"' EXIT
python3 - "$key.pub" "$tmp" <<'PY'
from pathlib import Path
import sys
template = Path("infrastructure/sre/cloud-init.yaml").read_text()
Path(sys.argv[2]).write_text(template.replace("@SSH_KEY@", Path(sys.argv[1]).read_text().strip()))
PY
multipass launch 26.04 --name eval-01 --cpus 4 --memory 8G --disk 60G --cloud-init "$tmp" --timeout 1800
# Cloud-init may report a recoverable interface rename warning on Multipass.
status=0
multipass exec eval-01 -- cloud-init status --wait || status=$?
if (( status > 2 || status == 1 )); then
  echo "Cloud-init failed; inspect cloud-init status --long in the guest." >&2
  exit "$status"
fi
multipass exec eval-01 -- systemctl is-active --quiet docker ssh
bash infrastructure/sre/ssh-config.sh
