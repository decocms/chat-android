#!/usr/bin/env bash
# Checks that R8 left what the app's native libraries look up by name over JNI.
# Native code finds these at run time (FindClass, RegisterNatives), so a release build
# without them installs, launches and passes the smoke test, then aborts the process
# the moment the feature runs. Each line below is a crash we shipped once:
#   - org.jni_zero.JniZero: libjingle_peerconnection_so (calls). Missing = every call
#     aborts with "ClassNotFoundException: org.jni_zero.JniZero" (#42).
#   - mlkit_vision_mediapipe.zzhr.zzb(J)[[B, a native method: libxeno_native (ML Kit
#     selfie segmentation, the call's background blur). Missing = turning the camera on
#     with blur aborts in register_natives.cc.
# Usage: scripts/check-r8-jni.sh app/build/outputs/apk/release/app-release.apk
set -euo pipefail

apk=${1:?usage: check-r8-jni.sh <release apk>}
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}
dexdump=$(ls -d "$sdk"/build-tools/* | sort -V | tail -1)/dexdump

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
unzip -q -o "$apk" 'classes*.dex' -d "$work"
dump="$work/dump.txt"
for dex in "$work"/classes*.dex; do "$dexdump" "$dex" >> "$dump"; done

failed=0

# A class R8 must keep under its own name.
need_class() {
  if grep -q "Class descriptor  : '$1'" "$dump"; then
    echo "ok   $1"
  else
    echo "MISSING class $1 ($2)"; failed=1
  fi
}

# A native method R8 must keep: name, signature and the NATIVE flag, inside its class.
need_native() {
  local class=$1 name=$2 type=$3
  if awk -v c="Class descriptor  : '$class'" -v n="name          : '$name'" -v t="type          : '$type'" '
      index($0, "Class descriptor") { inside = index($0, c) > 0; next }
      inside && index($0, n) { named = 1; next }
      inside && named && index($0, t) { typed = 1; next }
      inside && named && typed && /access/ && /NATIVE/ { found = 1; exit }
      /name          :/ { named = 0; typed = 0 }
      END { exit found ? 0 : 1 }' "$dump"; then
    echo "ok   $class.$name$type (native)"
  else
    echo "MISSING native $class.$name$type ($4)"; failed=1
  fi
}

need_class 'Lorg/jni_zero/JniZero;' 'calls: libjingle_peerconnection_so'
need_class 'Lorg/webrtc/PeerConnectionFactory;' 'calls: libjingle_peerconnection_so'
need_native 'Lcom/google/android/gms/internal/mlkit_vision_mediapipe/zzhr;' 'zzb' '(J)[[B' 'background blur: libxeno_native'

if [ "$failed" -ne 0 ]; then
  echo "R8 removed or renamed something native code needs: add a -keep rule in app/proguard-rules.pro."
  exit 1
fi
