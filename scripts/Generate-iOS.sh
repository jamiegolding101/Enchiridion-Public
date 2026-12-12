#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
xcrun swift scripts/Generate-iOS-Icon.swift build/ios-assets/Assets.xcassets
xcodegen generate --spec ios/project.yml
