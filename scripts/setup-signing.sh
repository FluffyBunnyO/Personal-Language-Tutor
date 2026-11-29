#!/usr/bin/env bash
# One-time setup: creates the app signing key and stores it as GitHub Actions secrets.
# Android only accepts updates signed with the SAME key, so keep the generated .jks somewhere safe.
#
# Requirements: keytool (any JDK), gh (GitHub CLI, logged in), run from inside the repo.
set -euo pipefail

ALIAS="profe"
OUT="${1:-$HOME/profe-release.jks}"

if [ -e "$OUT" ]; then
  echo "Using existing keystore at $OUT"
  read -r -s -p "Keystore password: " PASS; echo
else
  PASS="$(openssl rand -base64 24 | tr -d '/+=' | cut -c1-24)"
  keytool -genkeypair -v -keystore "$OUT" -alias "$ALIAS" -keyalg RSA -keysize 4096 -validity 36500 \
    -storepass "$PASS" -keypass "$PASS" -dname "CN=Profe, O=Personal" >/dev/null
  echo "Created $OUT"
  echo "Keystore password (save it in your password manager): $PASS"
fi

base64 < "$OUT" | tr -d '\n' | gh secret set PROFE_KEYSTORE_BASE64
printf '%s' "$PASS" | gh secret set PROFE_KEYSTORE_PASSWORD
printf '%s' "$PASS" | gh secret set PROFE_KEY_PASSWORD
printf '%s' "$ALIAS" | gh secret set PROFE_KEY_ALIAS
echo "Secrets set. Push to main (or run the 'Build & release APK' workflow) to publish a release."
