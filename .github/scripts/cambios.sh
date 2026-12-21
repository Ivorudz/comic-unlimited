#!/usr/bin/env bash
# Lista de cambios de una compilación: los títulos de los commits desde la Release anterior del mismo tipo.
# Uso: cambios.sh PREFIJO   ("v" para el iPhone, "android-v" para Android).
# Va en las notas de cada Release, ANTES de "## Novedades" (la app solo lee lo que está después de "## Novedades").
set -u
PREFIX="$1"
REPO="${REPO:-$GITHUB_REPOSITORY}"
SHA="${SHA:-$GITHUB_SHA}"
PREV=$(gh api "repos/$REPO/releases?per_page=50" \
  --jq "[.[] | select((.tag_name | startswith(\"$PREFIX\")) and .target_commitish != \"$SHA\")] | sort_by(.created_at) | last | .tag_name // empty" 2>/dev/null || true)
if [ -z "$PREV" ]; then
  echo "- (primera compilación con lista de cambios)"
  exit 0
fi
LIST=$(gh api "repos/$REPO/compare/$PREV...$SHA" --jq '.commits[] | .commit.message | split("\n")[0]' 2>/dev/null \
  | grep -v '^Merge ' | sed 's/^/- /' || true)
if [ -z "$LIST" ]; then
  echo "- Sin cambios de código desde $PREV (se volvió a compilar)."
else
  echo "$LIST"
  echo
  echo "_Desde $PREV._"
fi
