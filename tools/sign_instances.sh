#!/usr/bin/env bash
set -euo pipefail

# ORCA Instance List Signing Utility (ECDSA P-256 / SHA256withECDSA)
# Never commit *.pem or *.key private keys to version control.

CMD="${1:-}"

case "$CMD" in
  genkey)
    PRIV_OUT="${2:-orca-instances-private.pem}"
    PUB_OUT="${3:-orca-instances-public.pem}"
    openssl ecparam -name prime256v1 -genkey -noout -out "$PRIV_OUT"
    chmod 600 "$PRIV_OUT"
    openssl ec -in "$PRIV_OUT" -pubout -out "$PUB_OUT"
    echo "Private key saved to: $PRIV_OUT (KEEP OFFLINE - NEVER COMMIT)"
    echo "Public key saved to : $PUB_OUT"
    echo "Base64 SPKI DER for InstancesVerifier.DEFAULT_PUBLIC_KEY_BASE64:"
    openssl ec -pubin -in "$PUB_OUT" -outform DER 2>/dev/null | base64 -w 0
    echo ""
    ;;

  sign)
    JSON_FILE="${2:-instances.json}"
    PRIV_KEY="${3:-orca-instances-private.pem}"
    SIG_OUT="${4:-${JSON_FILE}.sig}"
    TMP_RAW="$(mktemp)"
    trap 'rm -f "$TMP_RAW"' EXIT
    openssl dgst -sha256 -sign "$PRIV_KEY" -out "$TMP_RAW" "$JSON_FILE"
    base64 -w 0 "$TMP_RAW" > "$SIG_OUT"
    echo "" >> "$SIG_OUT"
    echo "Signed $JSON_FILE -> $SIG_OUT"
    ;;

  verify)
    JSON_FILE="${2:-instances.json}"
    PUB_KEY="${3:-orca-instances-public.pem}"
    SIG_FILE="${4:-${JSON_FILE}.sig}"
    TMP_RAW="$(mktemp)"
    trap 'rm -f "$TMP_RAW"' EXIT
    tr -d '\r\n ' < "$SIG_FILE" | base64 --decode > "$TMP_RAW"
    openssl dgst -sha256 -verify "$PUB_KEY" -signature "$TMP_RAW" "$JSON_FILE"
    ;;

  *)
    echo "Usage:"
    echo "  $0 genkey [private.pem] [public.pem]"
    echo "  $0 sign   [instances.json] [private.pem] [instances.json.sig]"
    echo "  $0 verify [instances.json] [public.pem] [instances.json.sig]"
    exit 1
    ;;
esac
