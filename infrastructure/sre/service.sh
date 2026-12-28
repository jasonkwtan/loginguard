#!/usr/bin/env bash
set -euo pipefail
action=${1:?Usage: service.sh start|stop|status|logs}
case "$action" in
  start) args=(up -d --wait) ;;
  stop) args=(stop) ;;
  status) args=(ps) ;;
  logs) args=(logs --tail=100) ;;
  *) echo "Unknown action: $action" >&2; exit 1 ;;
esac
multipass exec eval-01 -- sudo docker compose --env-file /opt/loginguard/shared/.env -f /opt/loginguard/current/infrastructure/sre/compose.yaml "${args[@]}"
