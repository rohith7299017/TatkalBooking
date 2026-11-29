#!/usr/bin/env bash
# Generates a DEV-ONLY RSA key pair used to sign and verify JWTs (RS256).
# Never reuse these keys outside local development.
set -euo pipefail

KEY_DIR="${1:-keys}"
PRIVATE_KEY="$KEY_DIR/private.pem"
PUBLIC_KEY="$KEY_DIR/public.pem"

mkdir -p "$KEY_DIR"

# Refuse to overwrite: replacing a key invalidates every token it has signed.
if [[ -e "$PRIVATE_KEY" || -e "$PUBLIC_KEY" ]]; then
  echo "Keys already exist in '$KEY_DIR'. Delete them manually if you really want new ones." >&2
  exit 1
fi

# genpkey writes PKCS#8 ("BEGIN PRIVATE KEY"), the format Spring's key converter expects.
# (genrsa can emit PKCS#1, "BEGIN RSA PRIVATE KEY", which Spring rejects.)
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "$PRIVATE_KEY"

# Derive the public key (X.509 / "BEGIN PUBLIC KEY") from the private key.
openssl rsa -pubout -in "$PRIVATE_KEY" -out "$PUBLIC_KEY"

# Owner-only permissions (has no effect on Windows, harmless there).
chmod 600 "$PRIVATE_KEY" 2>/dev/null || true

echo "Created:"
echo "  $PRIVATE_KEY  ($(head -n 1 "$PRIVATE_KEY"))"
echo "  $PUBLIC_KEY   ($(head -n 1 "$PUBLIC_KEY"))"