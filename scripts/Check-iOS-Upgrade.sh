#!/bin/bash
# Only run in a disposable macOS runner. Never reuse a personal simulator.
set -euo pipefail
cd "$(dirname "$0")/.."
[[ "${GITHUB_ACTIONS:-}" == true && "${RUNNER_OS:-}" == macOS ]]
base="$PWD/build/baseline-ios"
[[ "$(git -C "$base" rev-parse HEAD)" == 5db9d36fe8e56a4cc99509d22abfce43bb79168e5022e45a73487b86c1793b35 ]]
# Replace only the UI driver in the disposable copy, keeping all 0.14 app sources intact.
cp tests/ios-ui/JournalFlowTests.swift "$base/tests/ios-ui/JournalFlowTests.swift"
(cd "$base" && bash scripts/Generate-iOS.sh)
git -C "$base" diff --exit-code -- ios/

phone=$(xcrun simctl list devices available -j | python3 -c '
import json,sys
print(next(d["deviceTypeIdentifier"]+" "+runtime for runtime, devices in json.load(sys.stdin)["devices"].items()
           for d in devices if d.get("isAvailable") and d["name"].startswith("iPhone") and d.get("deviceTypeIdentifier")))')
read -r device_type runtime <<< "$phone"
target=$(xcrun simctl create "Journal migration $GITHUB_RUN_ID" "$device_type" "$runtime")
[[ "$target" =~ ^[A-Fa-f0-9-]{36}$ ]]
bundle=au.equinoxsolstice.enchiridion.nativetest
ensure_booted() {
  # Xcode can shut down a simulator it started when its test action ends.
  # Keep using the same UDID and wait for CoreSimulator before each lookup.
  xcrun simctl bootstatus "$target" -b >&2
}
run_stage() {
  local root="$1" method="$2" version="$3" installed
  ensure_booted
  xcodebuild -project "$root/ios/Enchiridion.xcodeproj" -scheme Enchiridion \
    -configuration Debug -destination "platform=iOS Simulator,id=$target" \
    -derivedDataPath "$root/build/ios-checks/DerivedData" \
    -only-testing:"EnchiridionUITests/JournalFlowTests/$method" \
    -parallel-testing-enabled NO CODE_SIGNING_ALLOWED=YES CODE_SIGN_IDENTITY=- test | tee "build/ios-checks/$method.log"
  grep -E "Test Case .* $method.* passed" "build/ios-checks/$method.log"
  ensure_booted
  installed=$(xcrun simctl get_app_container "$target" "$bundle" app)
  local actual
  actual=$(plutil -extract CFBundleShortVersionString raw "$installed/Info.plist")
  [[ "$actual" == "$version" ]] || { echo "::error::Expected version $version after $method, found $actual"; exit 1; }
  echo "PASS installed simulator version $version, $method"
}
state_digest() {
  local container
  ensure_booted || return 1
  container=$(xcrun simctl get_app_container "$target" "$bundle" data) || return 1
  [[ -n "$container" ]] || return 1
  (cd "$container/Library/Application Support" && \
   shasum -a 256 NativeJournal/*.json EnchiridionAiSummaries/summaries.json)
}
run_stage "$base" testUpgradeSeed 0.14
before=$(state_digest)
run_stage "$PWD" testUpgradeReopen "$(awk -F '"' '/MARKETING_VERSION:/ {print $2}' ios/project.yml)"
after=$(state_digest)
[[ -n "$before" && "$before" == "$after" ]] || { echo '::error::Journal or summary changed during upgrade'; exit 1; }
echo "PASS in-place iPhone simulator upgrade with identical journal and saved reply files"
