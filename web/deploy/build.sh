#!/bin/bash
# Legacy Docker ignores Dockerfile.dockerignore. Stream the same allowlist
# from the repository root, without staging the working tree or any secrets.
set -euo pipefail
cd "$(dirname "$0")/../.."
sed -n 's/^!//p' web/deploy/Dockerfile.dockerignore |
  sed 's|/\*\*$||' |
  while read -r path; do
    for file in $path; do printf '%s\n' "$file"; done
  done |
  tar --exclude=web/app/src/generated -cf - web/deploy/Dockerfile -T - |
  docker build -f web/deploy/Dockerfile "$@" -
