#!/usr/bin/env bash
set -euo pipefail
ip=$(multipass info eval-01 --format json | python3 -c 'import json,sys; print(json.load(sys.stdin)["info"]["eval-01"]["ipv4"][0])')
mkdir -p "$HOME/.ssh"
chmod 700 "$HOME/.ssh"
cat > "$HOME/.ssh/eval-01.conf" <<CONFIG
Host eval-01
    HostName $ip
    User sre
    IdentityFile ~/.ssh/sre-multipass-key
    IdentitiesOnly yes
    ServerAliveInterval 30
Host *
CONFIG
chmod 600 "$HOME/.ssh/eval-01.conf"
python3 - <<'PY'
from pathlib import Path
p=Path.home()/".ssh/config"
line="Include ~/.ssh/eval-01.conf"
text=p.read_text() if p.exists() else ""
if line not in text.splitlines():
    p.write_text(line+"\n"+text)
    p.chmod(0o600)
PY
echo "SSH alias configured for $ip"
