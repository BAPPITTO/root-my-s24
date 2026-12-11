#!/bin/sh
# Sync docs/PRIVACY.md from the repository into the App assets (the in-App Privacy Policy page renders this copy).
# Run this after changing the policy to keep the GitHub and in-App versions in sync.
set -eu
ROOT=$(cd "$(dirname "$0")/.." && pwd)
cp "$ROOT/docs/PRIVACY.md" "$ROOT/app/src/main/assets/privacy.md"
echo "synced: docs/PRIVACY.md -> app/src/main/assets/privacy.md"
