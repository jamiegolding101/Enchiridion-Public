#!/bin/bash
# Produce and inspect a local Xcode archive. No provisioning changes or uploads.
set -euo pipefail
umask 077
cd "$(dirname "$0")/.."
if [[ $(uname -s) != Darwin ]]; then
  echo "Archiving requires a Mac with Xcode." >&2
  exit 1
fi
if [[ $# == 1 && $1 == --unsigned ]]; then
  mode=unsigned
  options=(CODE_SIGNING_ALLOWED=NO)
elif [[ $# == 2 && $1 == --team && $2 =~ ^[A-Z0-9]{10}$ ]]; then
  mode=signed
  options=(CODE_SIGN_STYLE=Automatic "DEVELOPMENT_TEAM=$2")
elif [[ $# == 3 && $1 == --distribution && $2 =~ ^[A-Z0-9]{10}$ && $3 =~ ^[a-fA-F0-9]{8}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{12}$ ]]; then
  mode=signed
  options=(CODE_SIGN_STYLE=Manual "DEVELOPMENT_TEAM=$2" "CODE_SIGN_IDENTITY=Apple Distribution" "PROVISIONING_PROFILE_SPECIFIER=$3")
else
  echo 'Use --unsigned, --team TEAMID or --distribution TEAMID PROFILE_UUID with existing signing assets.' >&2
  exit 2
fi

bash scripts/Generate-iOS.sh
mkdir -p build/ios-archives
work=$(mktemp -d "$PWD/build/ios-archives/$mode.XXXXXXXX")
archive="$work/Enchiridion.xcarchive"
xcodebuild -project ios/Enchiridion.xcodeproj -scheme Enchiridion \
  -configuration Release -sdk iphoneos -destination 'generic/platform=iOS' \
  -derivedDataPath build/ios-checks/Device -archivePath "$archive" \
  "${options[@]}" archive

app="$archive/Products/Applications/Enchiridion.app"
plutil -lint "$archive/Info.plist" "$app/Info.plist"
xcrun lipo "$app/Enchiridion" -verify_arch arm64
python3 scripts/Inspect-iOS-Archive.py "$archive" "$mode"
if [[ $mode == signed ]]; then
  codesign --verify --strict --deep "$app"
  codesign -dv --verbose=4 "$app" 2>&1 | grep -Fx "TeamIdentifier=$2"
  echo 'PASS local signature and team.'
  if [[ $1 == --distribution ]]; then
    python3 scripts/Export-iOS.py "$archive" "$2" "$3"
  fi
else
  echo 'PASS unsigned device archive. It cannot be installed on a phone.'
fi
echo "$archive"
