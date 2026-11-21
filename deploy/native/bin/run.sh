#!/usr/bin/env bash
set -euo pipefail
runtime_root=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd -P)
config_file=${SP_CONFIG_FILE:-"$runtime_root/config/server.env"}
[[ -r "$config_file" ]] || { printf 'Missing readable config: %s\n' "$config_file" >&2; exit 1; }
# Parse data, never source/eval operator-controlled credentials as shell code.
declare -A seen=()
while IFS= read -r line || [[ -n "$line" ]]; do
  line=${line%$'\r'}
  [[ -z "$line" || "$line" == \#* ]] && continue
  [[ "$line" =~ ^([A-Z][A-Z0-9_]*)=(.*)$ ]] || { printf 'Invalid config line\n' >&2; exit 1; }
  key=${BASH_REMATCH[1]}; value=${BASH_REMATCH[2]}
  [[ "$key" == SP_* || "$key" == SPRING_PROFILES_ACTIVE ]] || { printf 'Unsupported config key: %s\n' "$key" >&2; exit 1; }
  [[ ! -v seen[$key] ]] || { printf 'Duplicate config key: %s\n' "$key" >&2; exit 1; }
  seen[$key]=1
  export "$key=$value"
done < "$config_file"
for key in SP_SCHOOL_CODE SP_DB_URL SP_DB_USER SP_DB_PASSWORD; do
  [[ -n "${!key:-}" && "${!key}" != CHANGE_ME ]] || { printf 'Configure %s first\n' "$key" >&2; exit 1; }
done
heap_mb=${SP_HEAP_MB:-512}
[[ "$heap_mb" =~ ^[0-9]{3,4}$ && "$heap_mb" -ge 128 && "$heap_mb" -le 8192 ]] || { printf 'SP_HEAP_MB must be 128..8192\n' >&2; exit 1; }
java_cmd=java
[[ -z "${JAVA_HOME:-}" ]] || java_cmd="$JAVA_HOME/bin/java"
command -v "$java_cmd" >/dev/null || { printf 'Java 25 runtime required\n' >&2; exit 1; }
java_info=$("$java_cmd" -XshowSettings:properties -version 2>&1)
[[ "$java_info" =~ java\.specification\.version[[:space:]]*=[[:space:]]*25($|[[:space:]]) ]] || { printf 'Java 25 required; set JAVA_HOME to the Java 25 runtime\n' >&2; exit 1; }
cd -- "$runtime_root"
[[ -r server.jar ]] || { printf 'Missing server.jar; use package-runtime.ps1\n' >&2; exit 1; }
mkdir -p -- "${SP_LOG_DIR:-logs}"
exec "$java_cmd" -Xms64m "-Xmx${heap_mb}m" -XX:MaxDirectMemorySize=96m -XX:ReservedCodeCacheSize=96m -jar server.jar "$@"
