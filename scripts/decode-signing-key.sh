#!/usr/bin/env bash
# Writes the fixed signing key from the GitHub Secrets (SIGNING_KEYSTORE_BASE64, SIGNING_KEY_ALIAS, SIGNING_PASSWORD) to
# $RUNNER_TEMP, which GitHub empties after the job, outside the workspace, so no artifact upload can pick it up. Prints
# file=<path> to $GITHUB_OUTPUT. Only names of secrets are printed, never their values.
#
# Without the keystore nothing is written: the build falls back to the committed debug key, and scripts/check-apk.sh fails.
set -euo pipefail

if [ -z "${SIGNING_KEYSTORE_BASE64:-}" ]; then
  echo "::warning::Secret SIGNING_KEYSTORE_BASE64 is not available; the APK will be signed with the debug key and the signing check will fail"
  exit 0
fi
MISSING=0
for NAME in SIGNING_KEY_ALIAS SIGNING_PASSWORD; do
  if [ -z "${!NAME:-}" ]; then
    echo "::error::Secret $NAME is not set, but SIGNING_KEYSTORE_BASE64 is; all three signing secrets are required"
    MISSING=1
  fi
done
[ "$MISSING" -eq 0 ] || exit 1
# Readable only by the runner's user.
umask 077
KEYSTORE="$RUNNER_TEMP/release.p12"
if ! printf '%s' "$SIGNING_KEYSTORE_BASE64" | tr -d '[:space:]' | base64 --decode > "$KEYSTORE"; then
  echo "::error::Secret SIGNING_KEYSTORE_BASE64 is not valid base64"
  exit 1
fi
echo "file=$KEYSTORE" >> "$GITHUB_OUTPUT"
