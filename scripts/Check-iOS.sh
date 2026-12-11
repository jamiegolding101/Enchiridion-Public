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
xcrun swiftc ios/JournalModels.swift ios/AiSummarySource.swift tests/ios-ai-summaries.swift \
  -o build/ios-checks/ai-summary-checks
build/ios-checks/ai-summary-checks
xcrun swiftc ios/JournalModels.swift ios/ReviewModels.swift tests/ios-reviews.swift \
  -o build/ios-checks/review-checks
build/ios-checks/review-checks
xcodegen generate --spec ios/project.yml
xcodebuild -project ios/Enchiridion.xcodeproj -scheme Enchiridion \
  -configuration Debug -sdk iphonesimulator -destination 'generic/platform=iOS Simulator' \
  -derivedDataPath build/ios-checks/DerivedData CODE_SIGNING_ALLOWED=NO build
echo 'PASS: Foundation checks and unsigned iPhone simulator build. Device and TestFlight checks remain separate.'
