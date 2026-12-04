#!/usr/bin/env bash
set -euo pipefail

if [[ $# -ne 1 ]]; then
  echo "Usage: bash scripts/github_upload.sh https://github.com/USER/REPOSITORY.git" >&2
  exit 2
fi
REMOTE="$1"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

if [[ ! -d .git ]]; then git init; fi
if ! git config user.name >/dev/null; then git config user.name "Aram Aoyal"; fi
if ! git config user.email >/dev/null; then
  echo "Set a Git commit email first: git config user.email 'YOUR_EMAIL'" >&2
  exit 2
fi

git add .
if ! git diff --cached --quiet; then
  git commit -m "Add PS-Link offline local translation engine"
else
  echo "No staged changes to commit."
fi

if git remote get-url origin >/dev/null 2>&1; then
  git remote set-url origin "$REMOTE"
else
  git remote add origin "$REMOTE"
fi

cat <<'NOTICE'
Review the repository status and destination before uploading.
Nothing will be pushed until you type PUSH exactly.
NOTICE
git status --short
read -r -p "Type PUSH to upload this commit to GitHub: " CONFIRM
if [[ "$CONFIRM" != "PUSH" ]]; then
  echo "Push cancelled. The local commit, if any, remains on this device."
  exit 0
fi
BRANCH="$(git branch --show-current)"
if [[ -z "$BRANCH" ]]; then BRANCH=main; git branch -M main; fi
git push -u origin "$BRANCH"
