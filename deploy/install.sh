#!/usr/bin/env bash
set -euo pipefail
umask 077

school=${1:-}
host=${2:-}
if [[ $# != 2 || ! "$school" =~ ^[A-Za-z0-9_-]{1,64}$ ||
      ! "$host" =~ ^[A-Za-z0-9]([A-Za-z0-9.-]*[A-Za-z0-9])?$ ]]; then
  printf 'Usage: bash install.sh SCHOOL_CODE SERVER_DNS\n' >&2
  exit 2
fi
cd -- "$(dirname -- "${BASH_SOURCE[0]}")"

for tool in docker openssl keytool curl flock; do
  command -v "$tool" >/dev/null || { printf 'Required tool: %s\n' "$tool" >&2; exit 1; }
done
docker compose version >/dev/null
docker info >/dev/null
exec 9>.install.lock
flock -n 9 || { printf 'Installation already running in this directory.\n' >&2; exit 1; }

if [[ -f SHA256SUMS ]]; then
  sha256sum -c SHA256SUMS
elif [[ ! -f server.jar ]]; then
  docker build -f ../server/Dockerfile --target artifact --output "type=local,dest=./.install-build" ..
  mv -- .install-build/server.jar ./server.jar
  rmdir -- .install-build
fi
if [[ ! -f .env ]]; then
  bash init-deployment.sh "$school" "$host"
fi
if ! grep -Fxq "SP_SCHOOL_CODE=$school" .env ||
   ! openssl verify -verify_hostname "$host" -CAfile secrets/tls/ca.crt secrets/tls/server.crt >/dev/null; then
  printf 'Existing deployment does not match the school or DNS name. Check .env and certificates.\n' >&2
  exit 1
fi

docker compose config --quiet
docker compose build server
docker compose up --wait --wait-timeout 180 mysql
sql() {
  docker compose exec -T mysql sh -ec 'export MYSQL_PWD="$MYSQL_PASSWORD"; exec mysql --batch --skip-column-names -u "$MYSQL_USER" "$MYSQL_DATABASE" -e "$1"' sh "$1"
}
accounts=0
if [[ $(sql "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='sys_user'") == 1 ]]; then
  accounts=$(sql 'SELECT COUNT(*) FROM sys_user')
fi
if [[ "$accounts" == 0 ]]; then
  docker compose run --rm --no-deps server --init-admin --server.port=0 \
    --sp.admin-username=admin --sp.admin-password-file=/app/secrets/admin-initial.password
fi
docker compose up --wait --wait-timeout 240
curl --fail --silent --show-error --retry 5 --retry-connrefused --max-time 10 \
  --cacert secrets/tls/ca.crt --resolve "$host:443:127.0.0.1" --noproxy "$host" "https://$host/" -o /dev/null
docker compose ps
printf 'Console: https://%s/\nMQTT TLS: %s:8883\n' "$host" "$host"
if [[ "$accounts" == 0 ]]; then
  printf 'Initial administrator: admin\nPassword file: %s/secrets/admin-initial.password\n' "$PWD"
fi
