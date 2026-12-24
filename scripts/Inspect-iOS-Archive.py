"""Inspect only build metadata and release payloads. Never load a signing key."""
from pathlib import Path
import plistlib
import re
import sys


def require(ok, description):
    if not ok:
        raise ValueError("Archive check failed for " + description)


def inspect(archive, mode, project):
    require(mode in ("unsigned", "signed"), "signing mode")
    bundle = "au.equinoxsolstice.enchiridion"
    app = archive / "Products/Applications/Enchiridion.app"
    require(list(app.parent.glob("*.app")) == [app], "single application")
    metadata = plistlib.loads((archive / "Info.plist").read_bytes())
    props = metadata.get("ApplicationProperties", {})
    require(props.get("ApplicationPath") == "Applications/Enchiridion.app", "application path")
    info = plistlib.loads((app / "Info.plist").read_bytes())
    spec = project.read_text(encoding="utf-8")
    for key, field in (("MARKETING_VERSION", "CFBundleShortVersionString"),
                       ("CURRENT_PROJECT_VERSION", "CFBundleVersion")):
        expected = re.findall(r'^\s*' + key + r':\s*"?([0-9.]+)"?\s*$', spec, re.M)
        require(len(expected) == 1 and info.get(field) == expected[0] and props.get(field) == expected[0], key)
    require(info.get("CFBundleIdentifier") == props.get("CFBundleIdentifier") == bundle, "release identifier")
    require(info.get("CFBundleSupportedPlatforms") == ["iPhoneOS"], "device platform")
    # Face ID may only be requested after the user has read a clear purpose.
    reason = info.get("NSFaceIDUsageDescription")
    require(isinstance(reason, str) and "journal" in reason.lower(), "journal Face ID purpose")
    require(1 in info.get("UIDeviceFamily", []), "iPhone support")
    require(info.get("CFBundleIcons", {}).get("CFBundlePrimaryIcon", {}).get("CFBundleIconName") == "AppIcon", "app icon")
    require((app / "Assets.car").stat().st_size > 0, "asset catalog")
    require(info.get("CFBundleExecutable") == "Enchiridion", "release executable name")
    binary = (app / "Enchiridion").read_bytes()
    require(binary and all(marker not in binary for marker in
            (b"-OfflinePlanFixture", b"synthetic-access", b"fixture-model", b"synthetic-rotated")), "simulator test exclusion")
    require(not any(p.suffix in {".xctest", ".p12", ".p8", ".key", ".sqlite", ".draft"} for p in app.rglob("*")),
            "test bundles, private keys or journal files")
    if mode == "unsigned":
        require(not (app / "embedded.mobileprovision").exists(), "unexpected provisioning profile")
    else:
        require((app / "embedded.mobileprovision").is_file(), "signed device profile")
    print("PASS iPhone archive", info["CFBundleShortVersionString"], "build", info["CFBundleVersion"],
          "with release app, icon and no simulator credentials")


if __name__ == "__main__":
    inspect(Path(sys.argv[1]), sys.argv[2], Path(__file__).resolve().parents[1] / "ios/project.yml")
