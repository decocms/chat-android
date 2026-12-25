#!/bin/sh
# Builds the doc canvas bundle (chat.doc-canvas) into the app's assets. Its source is decocms/chat's web canvas
# (web/features/canvas/bundle.ts, the same editor as the web panel), so this builds from a checkout of it:
#   tools/canvas-editor/build.sh <path to decocms/chat> [ref]
# with the repo's pinned bun (package.json packageManager). The asset's first line says which commit it came from.
set -e
chat=${1:?usage: build.sh <path to a decocms/chat checkout> [ref]}
out="$(cd "$(dirname "$0")/../.." && pwd)/app/src/main/assets/canvas-editor.js"
cd "$chat"
[ -n "$2" ] && git checkout --quiet "$2"
[ -z "$(git status --porcelain -- web/features/canvas shared)" ] || { echo "canvas source has local changes" >&2; exit 1; }
bun install --frozen-lockfile >/dev/null
bun run build:canvas-editor
{ echo "/* decocms/chat $(git rev-parse HEAD) web/features/canvas/bundle.ts (tools/canvas-editor/build.sh) */"; cat dist/canvas-editor.js; } > "$out"
echo "$out"
