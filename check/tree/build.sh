#!/bin/bash
# tree.jar for the phone. Only Android 9 needs it.
set -euo pipefail
(yes || true) | "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" --install "platforms;android-28" > /dev/null
P="$ANDROID_HOME/platforms/android-28"; mkdir -p tree-classes
LIBS="$P/android.jar:$P/uiautomator.jar:$P/optional/android.test.base.jar"
javac -nowarn -source 8 -target 8 -cp "$LIBS" -d tree-classes check/tree/Tree.java
"$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)/d8" --min-api 28 --lib "$P/android.jar" --classpath "$P/uiautomator.jar" --classpath "$P/optional/android.test.base.jar" --output tree.jar tree-classes/Tree.class
adb push tree.jar /data/local/tmp/tree.jar
