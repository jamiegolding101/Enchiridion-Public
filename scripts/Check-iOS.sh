#!/bin/bash
# --models needs only Swift and Foundation. Device builds require Xcode.
set -euo pipefail
cd "$(dirname "$0")/.."
if [[ "${1:-}" == --models ]]; then
  compiler=(swiftc)
else
  if [[ "$(uname -s)" != Darwin ]]; then
    echo 'iPhone compilation requires macOS and Xcode. Use --models for offline Foundation checks.' >&2
    exit 1
  fi
  command -v xcodegen >/dev/null || { echo 'XcodeGen is required.' >&2; exit 1; }
  xcodebuild -version
  compiler=(xcrun swiftc)
fi
mkdir -p build/ios-checks
"${compiler[@]}" ios/JournalModels.swift ios/ReviewModels.swift ios/AiSummarySource.swift tests/ios-ai-summaries.swift \
  -o build/ios-checks/ai-summary-checks
build/ios-checks/ai-summary-checks
"${compiler[@]}" ios/JournalModels.swift ios/ReviewModels.swift tests/ios-reviews.swift \
  -o build/ios-checks/review-checks
build/ios-checks/review-checks
"${compiler[@]}" ios/JournalModels.swift ios/ReviewModels.swift ios/AiSummarySource.swift \
  ios/AppointmentReport.swift ios/ReportArchive.swift tests/ios-reports.swift -o build/ios-checks/report-checks
build/ios-checks/report-checks
if [[ "${1:-}" == --models ]]; then
  "${compiler[@]}" -frontend -parse -swift-version 5 ios/*.swift tests/ios-ui/*.swift tests/ios-pdf/*.swift
  echo 'PASS offline models and source parsing. Xcode build and UI tests still required.'
  exit 0
fi
xcrun swiftc ios/ChatPlan.swift ios/ChatPlanClient.swift ios/ChatPlanSession.swift tests/ios-chat-plan.swift \
  -o build/ios-checks/plan-checks
build/ios-checks/plan-checks
bash scripts/Archive-iOS.sh --unsigned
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
    -skip-testing:EnchiridionUITests/JournalFlowTests/testUpgradeSeed \
    -skip-testing:EnchiridionUITests/JournalFlowTests/testUpgradeReopen \
    -parallel-testing-enabled NO CODE_SIGNING_ALLOWED=YES CODE_SIGN_IDENTITY=- test
  echo 'PASS: Synthetic iPhone simulator journal flow. Physical-device and TestFlight checks remain separate.'
fi
