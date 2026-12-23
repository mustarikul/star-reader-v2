#!/usr/bin/env bash
set -euo pipefail

# Publishes a new signed Star Reader release via GitHub Actions.
# Usage: ./scripts/release.sh "Short summary of changes"

MESSAGE="${1:-Release Star Reader update}"
BRANCH="$(git rev-parse --abbrev-ref HEAD)"

if [ "$BRANCH" != "main" ]; then
  echo "Switch to the main branch before publishing a release (currently on: $BRANCH)."
  exit 1
fi

if ! git diff --quiet || ! git diff --cached --quiet; then
  git add -A
  git commit -m "$MESSAGE"
fi

echo "Pushing $BRANCH to trigger signed release build..."
git push origin "$BRANCH"

if command -v gh >/dev/null 2>&1; then
  echo "Waiting for GitHub Actions workflow to register..."
  sleep 4
  RUN_ID="$(gh run list --workflow release.yml --limit 1 --json databaseId --jq '.[0].databaseId')"
  if [ -n "$RUN_ID" ]; then
    echo "Watching release workflow run #$RUN_ID..."
    gh run watch "$RUN_ID"
    echo "Latest published release:"
    gh release view --json tagName,url,assets
  fi
else
  echo "Install GitHub CLI (gh) to watch release progress automatically."
fi
