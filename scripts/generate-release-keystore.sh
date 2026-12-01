#!/usr/bin/env bash
set -euo pipefail

KEYSTORE="${1:-anyshot-release.jks}"
ALIAS="${2:-upload}"

if [[ -f "$KEYSTORE" ]]; then
  echo "Keystore $KEYSTORE already exists. Refusing to overwrite (keeping it preserves seamless APK upgrades)."
  exit 1
fi

keytool -genkeypair -v \
  -keystore "$KEYSTORE" \
  -alias "$ALIAS" \
  -keyalg RSA \
  -keysize 4096 \
  -validity 10000 \
  -dname "CN=AnyShot Release, O=AnyShot, C=US"

echo ""
echo "Created $KEYSTORE."
echo "Store these 4 secrets in GitHub -> Settings -> Secrets and variables -> Actions:"
echo "  KEYSTORE_BASE64   = $(base64 -w 0 "$KEYSTORE" 2>/dev/null || base64 "$KEYSTORE" | tr -d '\n')"
echo "  KEYSTORE_PASSWORD = <password you entered>"
echo "  KEY_ALIAS         = $ALIAS"
echo "  KEY_PASSWORD      = <key password>"
echo ""
echo "NEVER commit $KEYSTORE to git and NEVER regenerate it after v3.0.0 ships."
