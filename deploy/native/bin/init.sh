#!/usr/bin/env bash
set -euo pipefail
umask 077
runtime_root=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd -P)
command -v openssl >/dev/null || { printf 'OpenSSL required\n' >&2; exit 1; }
[[ ! -e "$runtime_root/secrets" && ! -e "$runtime_root/config/server.env" ]] || { printf 'Already initialized; refusing to replace keys or config\n' >&2; exit 1; }
mkdir -- "$runtime_root/secrets"
for name in master.key jwt.key broker.key backup.key admin-initial.password; do
  openssl rand -base64 32 > "$runtime_root/secrets/$name"
done
cp -- "$runtime_root/config/server.env.example" "$runtime_root/config/server.env"
mkdir -p -- "$runtime_root/logs"
mkdir -p -- "$runtime_root/data/backups"
printf 'Generated independent keys and config. Set DB credentials and provision MQTT TLS before starting.\n'
