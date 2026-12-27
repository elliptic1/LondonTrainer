#!/bin/sh
set -eu
export PATH="/opt/homebrew/bin:/usr/local/bin:$PATH"
if [ -z "${JAVA_HOME:-}" ]; then
    for jdk in "$(/usr/libexec/java_home -v 17 2>/dev/null || true)" \
        /opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home \
        "/Applications/Android Studio.app/Contents/jbr/Contents/Home"; do
        if [ -x "$jdk/bin/java" ]; then
            export JAVA_HOME="$jdk"
            break
        fi
    done
fi
if [ -z "${ANDROID_HOME:-}" ] && [ -d "$HOME/Library/Android/sdk" ]; then
    export ANDROID_HOME="$HOME/Library/Android/sdk"
fi
cd "$SRCROOT/.."
exec ./gradlew :shared:embedAndSignAppleFrameworkForXcode
