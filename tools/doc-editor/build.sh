#!/bin/sh
# Builds the doc editor bundle (documents.edit) into the app's assets. Versions pinned in package.json + bun.lock,
# matching decocms/chat's web editor (CodeMirror 6, yjs 13, y-websocket 3, y-codemirror.next).
set -e
cd "$(dirname "$0")"
bun install --ignore-scripts --frozen-lockfile
bun build entry.js --outfile ../../app/src/main/assets/doc-editor.js --minify --target browser --format iife
