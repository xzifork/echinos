#!/usr/bin/env bash
# certificates.sh DIR: a certificate authority of its own for this one run (DIR/ca.pem), and GitHub's names signed by it
# (DIR/server.pem).
set -euo pipefail
cd "$1"
openssl req -x509 -newkey rsa:2048 -nodes -days 2 -subj "/CN=End-to-end tests" -keyout ca.key -out ca.pem \
  -addext basicConstraints=critical,CA:TRUE -addext keyUsage=critical,keyCertSign 2> /dev/null
openssl req -newkey rsa:2048 -nodes -subj "/CN=github.com" -keyout server.key -out server.csr 2> /dev/null
openssl x509 -req -in server.csr -CA ca.pem -CAkey ca.key -CAcreateserial -days 2 -out server.crt 2> /dev/null \
  -extfile <(echo "subjectAltName=DNS:api.github.com,DNS:github.com,DNS:release-assets.githubusercontent.com")
cat server.key server.crt > server.pem
