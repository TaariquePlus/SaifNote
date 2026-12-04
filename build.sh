#!/bin/bash
# SaifNote build helper — runs Gradle with the VM's egress proxy.
# Proxy credentials are parsed from the environment at runtime and are never
# written to disk or printed. Usage: ./build.sh assembleDebug
set -e
cd "$(dirname "$0")"
export JAVA_HOME=/home/hatch/workspace/tools/jdk-17.0.21.1+2
export ANDROID_HOME=/home/hatch/workspace/tools/android-sdk
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export PATH="$JAVA_HOME/bin:$PATH"
read -r PROXY_HOST PROXY_PORT PROXY_USER PROXY_PASS <<EOF
$(python3 -c "import os,urllib.parse; u=urllib.parse.urlparse(os.environ.get('https_proxy','')); print(u.hostname or '', u.port or '', u.username or '', u.password or '')")
EOF
exec /home/hatch/workspace/tools/gradle-8.7/bin/gradle \
  -Dhttps.proxyHost="$PROXY_HOST" -Dhttps.proxyPort="$PROXY_PORT" \
  -Dhttps.proxyUser="$PROXY_USER" -Dhttps.proxyPassword="$PROXY_PASS" \
  -Dhttp.proxyHost="$PROXY_HOST" -Dhttp.proxyPort="$PROXY_PORT" \
  -Dhttp.proxyUser="$PROXY_USER" -Dhttp.proxyPassword="$PROXY_PASS" \
  -Dhttps.nonProxyHosts="localhost|127.0.0.1" \
  -Dhttp.nonProxyHosts="localhost|127.0.0.1" \
  "$@"
