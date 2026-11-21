#!/usr/bin/env bash
set -euo pipefail
umask 077
school_code=${1:-}; server_dns=${2:-}
[[ "$school_code" =~ ^[A-Za-z0-9_-]{1,64}$ && "$server_dns" =~ ^[A-Za-z0-9.-]+$ ]] || { printf 'Usage: bash init-deployment.sh SCHOOL_CODE SERVER_DNS\n' >&2; exit 1; }
deploy_root=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)
cd -- "$deploy_root"
for tool in openssl keytool; do
  command -v "$tool" >/dev/null || { printf 'Required tool: %s\n' "$tool" >&2; exit 1; }
done
[[ ! -e secrets && ! -e backup-secrets && ! -e .env ]] || { printf 'Already initialized; refusing to overwrite keys\n' >&2; exit 1; }
mkdir -m 700 secrets
mkdir -m 700 backup-secrets
mkdir -m 755 secrets/tls
random_key() { openssl rand -base64 32; }
for name in master jwt broker; do random_key > "secrets/$name.key"; done
random_key > backup-secrets/backup.key
chmod 444 backup-secrets/backup.key
random_key > secrets/admin-initial.password
broker_key=$(cat secrets/broker.key)
node_cookie=$(random_key)
config=$(<emqx/sp.conf.template)
config=${config//__BROKER_KEY__/$broker_key}
config=${config//__NODE_COOKIE__/$node_cookie}
printf '%s\n' "$config" > secrets/emqx.conf
trust_password=$(random_key)
{
  printf 'SP_SCHOOL_CODE=%s\n' "$school_code"
  printf 'SP_DB_PASSWORD=%s\n' "$(random_key)"
  printf 'MYSQL_ROOT_PASSWORD=%s\n' "$(random_key)"
  printf 'SP_EMQX_DASHBOARD_PASSWORD=%s\n' "$(random_key)"
  printf 'SP_TRUST_STORE_PASSWORD=%s\n' "$trust_password"
  printf 'SP_RUNTIME_PROFILE=lean\nSP_CLOUD_ENABLED=false\nSP_CLOUD_BASE_URL=\nSP_CLOUD_ENROLLMENT_CODE=\n'
} > .env
openssl req -x509 -newkey rsa:3072 -nodes -keyout secrets/ca.key -out secrets/tls/ca.crt -days 3650 -subj /CN=ClassAegis-Campus-CA
openssl req -newkey rsa:3072 -nodes -keyout secrets/tls/server.key -out secrets/tls/server.csr -subj "/CN=$server_dns"
printf 'subjectAltName=DNS:%s,DNS:emqx,DNS:localhost,IP:127.0.0.1\nextendedKeyUsage=serverAuth\n' "$server_dns" > secrets/tls/ext.cnf
openssl x509 -req -in secrets/tls/server.csr -CA secrets/tls/ca.crt -CAkey secrets/ca.key -CAcreateserial -out secrets/tls/server.crt -days 365 -extfile secrets/tls/ext.cnf
export SP_INIT_TRUST_PASSWORD="$trust_password"
keytool -importcert -noprompt -alias campus-ca -file secrets/tls/ca.crt -keystore secrets/mqtt-trust.p12 -storetype PKCS12 -storepass:env SP_INIT_TRUST_PASSWORD
unset SP_INIT_TRUST_PASSWORD
# The host parent remains 0700. Read-only bind mounts must be readable by container UIDs.
chmod 444 secrets/master.key secrets/jwt.key secrets/broker.key secrets/admin-initial.password secrets/emqx.conf secrets/mqtt-trust.p12 secrets/tls/server.key secrets/tls/server.crt secrets/tls/ca.crt
printf 'Initialized %s; .env is 0600, secrets/ is 0700. Back up CA/master keys separately.\n' "$school_code"
