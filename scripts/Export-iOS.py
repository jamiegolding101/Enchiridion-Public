"""Export locally with preinstalled signing assets. No credentials or App Store upload."""
from datetime import datetime, timezone
from pathlib import Path
import hashlib
import plistlib
import re
import subprocess
import sys
import tempfile
import uuid

BUNDLE = "au.equinoxsolstice.enchiridion"


def require(value, reason):
    if not value:
        raise ValueError(reason)


def options(team, profile):
    require(re.fullmatch("[A-Z0-9]{10}", team), "Invalid team identifier")
    require(str(uuid.UUID(profile)) == profile.lower(), "Invalid profile UUID")
    return {
        "destination": "export",
        "method": "app-store-connect",
        "manageAppVersionAndBuildNumber": False,
        "teamID": team,
        "signingStyle": "manual",
        "signingCertificate": "Apple Distribution",
        "provisioningProfiles": {BUNDLE: profile},
    }


def verify_profile(data, team, profile, now):
    require(data["UUID"].lower() == profile.lower() and data["TeamIdentifier"] == [team],
            "Unexpected profile or team")
    require("iOS" in data["Platform"] and data["ExpirationDate"] > now, "Wrong platform or expired profile")
    require("ProvisionedDevices" not in data and not data.get("ProvisionsAllDevices"), "Device or enterprise profile")
    entitlements = data["Entitlements"]
    prefix = data["ApplicationIdentifierPrefix"][0]
    require(entitlements["application-identifier"] == prefix + "." + BUNDLE, "Wrong application")
    require(entitlements.get("get-task-allow") is False and entitlements.get("beta-reports-active") is True,
            "Expected an App Store distribution profile")


def verify_release(info, source, entitlements, team, identifier):
    for key in ("CFBundleShortVersionString", "CFBundleVersion", "CFBundleIdentifier"):
        require(info[key] == source[key], "Export changed " + key)
    require(info["CFBundleIdentifier"] == BUNDLE and info["CFBundleSupportedPlatforms"] == ["iPhoneOS"],
            "Unexpected app in export")
    require(entitlements["com.apple.developer.team-identifier"] == team and
            entitlements["application-identifier"] == identifier, "Unexpected signed identity")
    require(not entitlements.get("get-task-allow"), "Debug entitlement in distribution app")


def profile_for(app):
    return plistlib.loads(subprocess.check_output(
        ["security", "cms", "-D", "-i", str(app / "embedded.mobileprovision")]))


def export(archive, team, profile):
    settings = options(team, profile)
    source = archive / "Products/Applications/Enchiridion.app"
    verify_profile(profile_for(source), team, profile, datetime.now(timezone.utc).replace(tzinfo=None))
    output = archive.parent / "Export"
    require(not output.exists(), "Choose a fresh archive for each export")
    config = archive.parent / "ExportOptions.plist"
    with config.open("xb") as stream:
        plistlib.dump(settings, stream)
    subprocess.run(["xcodebuild", "-exportArchive", "-archivePath", str(archive),
                    "-exportPath", str(output), "-exportOptionsPlist", str(config)], check=True)
    ipa, = output.glob("*.ipa")
    with tempfile.TemporaryDirectory(dir=archive.parent) as folder:
        subprocess.run(["ditto", "-x", "-k", str(ipa), folder], check=True)
        app, = (Path(folder) / "Payload").glob("*.app")
        subprocess.run(["codesign", "--verify", "--deep", "--strict", str(app)], check=True)
        embedded = profile_for(app)
        verify_profile(embedded, team, profile, datetime.now(timezone.utc).replace(tzinfo=None))
        entitlements = plistlib.loads(subprocess.check_output(["codesign", "-d", "--entitlements", "-", str(app)]))
        verify_release(plistlib.loads((app / "Info.plist").read_bytes()),
                       plistlib.loads((source / "Info.plist").read_bytes()), entitlements, team,
                       embedded["Entitlements"]["application-identifier"])
    print("Checked signed local IPA", ipa, "SHA-256", hashlib.sha256(ipa.read_bytes()).hexdigest())
    print("No upload, submission or invitations performed.")


if __name__ == "__main__":
    if sys.platform != "darwin" or len(sys.argv) != 4:
        raise SystemExit("Use Archive-iOS.sh --distribution with a configured Mac runner.")
    export(Path(sys.argv[1]), sys.argv[2], sys.argv[3])
