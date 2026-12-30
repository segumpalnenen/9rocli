#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"

export JAVA_HOME="$HOME/jdk-21"
export PATH="$JAVA_HOME/bin:$PATH"

TOKEN_FILE="$HOME/.cache/move2link-proxy-token"
mkdir -p "$HOME/.cache"

TOKEN="$(echo "${https_proxy:-${HTTPS_PROXY:-}}" | sed -E 's|.*://[^:]+:([^@]+)@.*|\1|')"
if [ -z "$TOKEN" ]; then
  echo "build.sh: tidak ada https_proxy di env, lanjut tanpa refresh token" >&2
else
  printf '%s' "$TOKEN" > "$TOKEN_FILE"
  chmod 600 "$TOKEN_FILE"
fi

python3 tools/forward-proxy.py --stop >/dev/null 2>&1 || true
sleep 1
python3 tools/forward-proxy.py --start >/dev/null 2>&1 || true
sleep 1
if ! (ss -ltn 2>/dev/null | grep -q "127.0.0.1:3129"); then
  echo "build.sh: proxy lokal 127.0.0.1:3129 tidak jalan!" >&2
  tail -n 5 "$HOME/.cache/move2link-forward-proxy.log" 2>/dev/null || true
  exit 1
fi

export GRADLE_USER_HOME="$HOME/.gradle"
export GRADLE_OPTS="-Djava.net.preferIPv4Stack=true"
export JAVA_TOOL_OPTIONS="-Djava.net.preferIPv4Stack=true -Dhttp.proxyHost=127.0.0.1 -Dhttp.proxyPort=3129 -Dhttps.proxyHost=127.0.0.1 -Dhttps.proxyPort=3129 -Dhttp.nonProxyHosts=localhost|127.0.0.1 -Dhttps.nonProxyHosts=localhost|127.0.0.1"
TRUSTSTORE="$HOME/.cache/9rocli-truststore.jks"
if [ -f /usr/local/share/ca-certificates/hatch-egress-ca.crt ] && [ ! -f "$TRUSTSTORE" ]; then
  cp "$JAVA_HOME/lib/security/cacerts" "$TRUSTSTORE"
  "$JAVA_HOME/bin/keytool" -importcert -noprompt -trustcacerts -alias hatch-egress-ca-current -file /usr/local/share/ca-certificates/hatch-egress-ca.crt -keystore "$TRUSTSTORE" -storepass changeit >/dev/null 2>&1 || rm -f "$TRUSTSTORE"
fi
if [ -f "$TRUSTSTORE" ]; then
  export JAVA_TOOL_OPTIONS="$JAVA_TOOL_OPTIONS -Djavax.net.ssl.trustStore=$TRUSTSTORE -Djavax.net.ssl.trustStorePassword=changeit"
fi

"$HOME/gradle-8.7/bin/gradle" --stop >/dev/null 2>&1 || true
sleep 1

GRADLE_BIN="$HOME/gradle-8.7/bin/gradle"
if [ "$#" -eq 0 ]; then
  set -- assembleDebug
fi
if [ -x ./gradlew ]; then
  exec ./gradlew "$@"
else
  exec "$GRADLE_BIN" "$@"
fi
