#!/usr/bin/env bash
# Create isolated internal identities for a new business-services deployment.
set -euo pipefail
umask 077
: "${BUSINESS_TLS_DIR:?}" "${BUSINESS_TLS_PASSWORD:?}" "${AUTHORIZATION_CLIENT_KEY_STORE_FILE:?}" "${AUTHORIZATION_CLIENT_KEY_STORE_PASSWORD:?}"
mkdir -p "$BUSINESS_TLS_DIR"
cd "$BUSINESS_TLS_DIR"
for artifact in ai-service.p12 business-trust.p12 data-peer.p12; do
  [[ ! -e "$artifact" ]] || { echo "Identity already exists: $artifact" >&2; exit 1; }
done
alias_name=$(keytool -list -keystore "$AUTHORIZATION_CLIENT_KEY_STORE_FILE" -storepass:env AUTHORIZATION_CLIENT_KEY_STORE_PASSWORD -storetype PKCS12 -J-Duser.language=en | awk -F, '/PrivateKeyEntry/{print $1; exit}')
keytool -exportcert -alias "$alias_name" -keystore "$AUTHORIZATION_CLIENT_KEY_STORE_FILE" -storepass:env AUTHORIZATION_CLIENT_KEY_STORE_PASSWORD -file data-service.cer
keytool -importcert -noprompt -alias data-service -file data-service.cer -keystore data-peer.p12 -storetype PKCS12 -storepass:env BUSINESS_TLS_PASSWORD
for service in ai-service curriculum-service; do
  keytool -genkeypair -alias service -keyalg RSA -keysize 3072 -validity 365 -dname CN=$service -ext SAN=dns:$service -keystore $service.p12 -storetype PKCS12 -storepass:env BUSINESS_TLS_PASSWORD
  keytool -exportcert -alias service -keystore $service.p12 -storepass:env BUSINESS_TLS_PASSWORD -file $service.cer
  keytool -importcert -noprompt -alias $service -file $service.cer -keystore business-trust.p12 -storetype PKCS12 -storepass:env BUSINESS_TLS_PASSWORD
done
