#!/usr/bin/env bash
set -euo pipefail
mode="$1"
candidate="$2"
report="$3"
[[ "$mode" == rehearsal || "$mode" == official ]] || exit 2
sdk="$ANDROID_HOME"
tools="$sdk/build-tools/36.0.0"
work=$(mktemp -d "$RUNNER_TEMP/pillbox-upgrade.XXXXXX")
emulator_pid=
cleanup() {
  if [[ -n "$emulator_pid" ]]; then kill "$emulator_pid" 2>/dev/null || true; fi
  rm -rf -- "$work"
}
trap cleanup EXIT
mkdir -p "$(dirname "$report")"
exec > >(tee "$report") 2>&1
# Pinned public v0.3.0 baseline. Only v0.4.0 calls this test; do not silently
# replace the prior version or use unrelated snapshots.
curl --fail --silent --show-error --location --retry 3 -o "$work/previous-original.apk" \
  https://github.com/yingjiedev/PILLBOX/releases/download/v0.3.0/PILLBOX-0.3.0.apk
echo "616ed170dbf2f9a487b8e1e0b8c68543fa17abf0bf5def5439f6955d583cedc2  $work/previous-original.apk" | sha256sum -c -
certificate=cce8c7524514afb4329039c9b8672c748233c60e1f807240e8f24e36f8076821
"$tools/apksigner" verify --print-certs "$work/previous-original.apk" | tee "$work/previous-cert.txt"
grep -q "Signer #1 certificate SHA-256 digest: $certificate" "$work/previous-cert.txt"
if [[ "$mode" == rehearsal ]]; then
  # Only in unprivileged PR CI. Ephemeral key and APKs never uploaded.
  keytool -genkeypair -keystore "$work/test.p12" -storetype PKCS12 -storepass synthetic-test-only \
    -keypass synthetic-test-only -alias synthetic -keyalg RSA -keysize 2048 -validity 1 \
    -dname 'CN=Disposable PILLBOX CI' >/dev/null
  for item in previous candidate; do
    input="$candidate"
    if [[ "$item" == previous ]]; then input="$work/previous-original.apk"; fi
    "$tools/zipalign" -P 16 -f 4 "$input" "$work/$item-aligned.apk"
    "$tools/apksigner" sign --ks "$work/test.p12" --ks-key-alias synthetic \
      --ks-pass pass:synthetic-test-only --key-pass pass:synthetic-test-only \
      --out "$work/$item.apk" "$work/$item-aligned.apk"
  done
  previous="$work/previous.apk"
  candidate="$work/candidate.apk"
else
  previous="$work/previous-original.apk"
  "$tools/apksigner" verify --print-certs "$candidate" | tee "$work/candidate-cert.txt"
  grep -q "Signer #1 certificate SHA-256 digest: $certificate" "$work/candidate-cert.txt"
fi
"$tools/aapt" dump badging "$previous" | grep -E "^package: name='com.pillbox.app' versionCode='3' versionName='0.3.0'"
"$tools/aapt" dump badging "$candidate" | grep -E "^package: name='com.pillbox.app' versionCode='4' versionName='0.4.0'"
"$sdk/cmdline-tools/latest/bin/sdkmanager" 'system-images;android-35;default;x86_64'
export ANDROID_USER_HOME="$work/android"
export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd"
mkdir -p "$ANDROID_AVD_HOME"
echo no | "$sdk/cmdline-tools/latest/bin/avdmanager" create avd --force --name pillbox-upgrade --path "$ANDROID_AVD_HOME/pillbox-upgrade.avd" --package 'system-images;android-35;default;x86_64' --device pixel_5
if [[ -e /dev/kvm && ! -w /dev/kvm ]]; then sudo chmod a+rw /dev/kvm; fi
"$sdk/emulator/emulator" -accel-check
adb="$sdk/platform-tools/adb"
"$adb" start-server
nohup "$sdk/emulator/emulator" -avd pillbox-upgrade -no-window -no-audio -no-snapshot -no-boot-anim -gpu swangle -feature -Vulkan -memory 3072 -cores 2 -show-kernel > "$work/emulator.log" 2>&1 &
emulator_pid=$!
for attempt in $(seq 1 120); do
  if ! kill -0 "$emulator_pid" 2>/dev/null; then tail -100 "$work/emulator.log"; exit 1; fi
  if [[ $("$adb" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r') == 1 ]]; then break; fi
  sleep 3
done
[[ $("$adb" shell getprop sys.boot_completed | tr -d '\r') == 1 ]]
"$adb" shell svc power stayon true
"$adb" shell wm dismiss-keyguard
"$adb" shell wm size 750x1634
"$adb" shell wm density 320
"$adb" shell settings put global window_animation_scale 0
"$adb" shell settings put global transition_animation_scale 0
"$adb" shell settings put global animator_duration_scale 0
"$adb" shell am start -W -a android.intent.action.MAIN -c android.intent.category.HOME
sleep 5
python3 .github/scripts/android_upgrade_smoke.py "$adb" "$previous" "$candidate" --previous-code 3 --candidate-code 4
