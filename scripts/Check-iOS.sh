#!/bin/bash
# Run on macOS with Xcode and XcodeGen. No signing credentials or journal data.
set -euo pipefail
cd "$(dirname "$0")/.."
if [[ "$(uname -s)" != Darwin ]]; then
  echo 'iPhone compilation requires macOS and Xcode.' >&2
  exit 1
fi
command -v xcodegen >/dev/null || { echo 'XcodeGen is required.' >&2; exit 1; }
xcodebuild -version
mkdir -p build/ios-checks
xcrun swiftc ios/ChatPlan.swift ios/ChatPlanClient.swift ios/ChatPlanSession.swift tests/ios-chat-plan.swift \
  -o build/ios-checks/plan-checks
build/ios-checks/plan-checks
xcrun swiftc ios/JournalModels.swift ios/ReviewModels.swift ios/AiSummarySource.swift tests/ios-ai-summaries.swift \
  -o build/ios-checks/ai-summary-checks
build/ios-checks/ai-summary-checks
xcrun swiftc ios/JournalModels.swift ios/ReviewModels.swift tests/ios-reviews.swift \
  -o build/ios-checks/review-checks
build/ios-checks/review-checks
bash scripts/Generate-iOS.sh
xcodebuild -project ios/Enchiridion.xcodeproj -scheme Enchiridion \
  -configuration Release -sdk iphoneos -destination 'generic/platform=iOS' \
  -derivedDataPath build/ios-checks/Device CODE_SIGNING_ALLOWED=NO build
device_app="build/ios-checks/Device/Build/Products/Release-iphoneos/Enchiridion.app"
test -s "$device_app/Assets.car"
test -s "$device_app/Enchiridion"
test "$(plutil -extract CFBundleIdentifier raw "$device_app/Info.plist")" = au.equinoxsolstice.enchiridion
test "$(plutil -extract CFBundleIcons.CFBundlePrimaryIcon.CFBundleIconName raw "$device_app/Info.plist")" = AppIcon
echo 'PASS unsigned iPhone device compilation and icon packaging'
xcodebuild -project ios/Enchiridion.xcodeproj -scheme Enchiridion \
  -configuration Debug -sdk iphonesimulator -destination 'generic/platform=iOS Simulator' \
  -derivedDataPath build/ios-checks/DerivedData CODE_SIGNING_ALLOWED=NO build
echo 'PASS: Foundation checks and unsigned iPhone simulator build.'
if [[ "${1:-}" == --ui ]]; then
  # Select an available iPhone on this disposable runner; never target a phone.
  task_simulator="$(xcrun simctl list devices available -j | python3 -c 'import json,sys; devices=json.load(sys.stdin)["devices"]; phones=[d["udid"] for group in devices.values() for d in group if d.get("isAvailable") and d["name"].startswith("iPhone")]; print(phones[0] if phones else "")')"
  [[ -n "$task_simulator" ]] || { echo 'No available iPhone simulator.' >&2; exit 1; }
  task_result="build/ios-checks/JournalFlow-$(date -u +%Y%m%dT%H%M%SZ)-$$.xcresult"
  # Let the simulator attach its normal local application identity for
  # Keychain access. No provisioning profile or distribution key is used.
  xcodebuild -project ios/Enchiridion.xcodeproj -scheme Enchiridion \
    -configuration Debug -destination "platform=iOS Simulator,id=$task_simulator" \
    -derivedDataPath build/ios-checks/DerivedData -resultBundlePath "$task_result" \
    -parallel-testing-enabled NO CODE_SIGNING_ALLOWED=YES CODE_SIGN_IDENTITY=- test
  echo 'PASS: Synthetic iPhone simulator journal flow. Physical-device and TestFlight checks remain separate.'
fi
