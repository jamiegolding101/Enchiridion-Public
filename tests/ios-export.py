"""Offline checks for the iPhone package safeguards. Synthetic inputs only."""
from datetime import datetime
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest.mock import patch
import plistlib
import runpy
import subprocess
import unittest

api = runpy.run_path(str(Path(__file__).resolve().parents[1] / "scripts/Export-iOS.py"))
bundle = api["BUNDLE"]
team = "X123456789"
profile = "11223344-5566-7788-99aa-bbccddeeff00"
identity = team + "." + bundle
entitlements = {"get-task-allow": False, "beta-reports-active": True,
                "application-identifier": identity, "com.apple.developer.team-identifier": team}
info = {"CFBundleIdentifier": bundle, "CFBundleVersion": "15", "CFBundleShortVersionString": "0.15",
        "CFBundleSupportedPlatforms": ["iPhoneOS"]}
now = datetime(2026, 12, 13)
data = {"UUID": profile, "TeamIdentifier": [team], "Platform": ["iOS"],
        "ExpirationDate": datetime(2099, 1, 1), "ApplicationIdentifierPrefix": [team],
        "Entitlements": entitlements}


class Export(unittest.TestCase):
    def test_offline_only(self):
        options = api["options"](team, profile)
        self.assertEqual(options["destination"], "export")
        self.assertEqual(options["method"], "app-store-connect")
        self.assertFalse(options["manageAppVersionAndBuildNumber"])
        self.assertEqual(options["provisioningProfiles"], {bundle: profile})
        for pair in [("wrong team", profile), (team, "bad uuid")]:
            with self.assertRaises(ValueError):
                api["options"](*pair)

    def test_profile(self):
        check = api["verify_profile"]
        check(data, team, profile, now)
        for change in [{"TeamIdentifier": ["X999999999"]}, {"UUID": "other"}, {"ExpirationDate": now},
                       {"Platform": ["macOS"]}, {"ProvisionedDevices": ["example"]}, {"ProvisionsAllDevices": True},
                       {"Entitlements": dict(entitlements, **{"application-identifier": team+".*"})},
                       {"Entitlements": dict(entitlements, **{"get-task-allow": True})},
                       {"Entitlements": dict(entitlements, **{"beta-reports-active": False})}]:
            with self.subTest(change=change), self.assertRaises(ValueError):
                check(dict(data, **change), team, profile, now)

    def test_exported_metadata(self):
        check = api["verify_release"]
        check(info, info, entitlements, team, identity)
        for change in [{"CFBundleVersion": "16"}, {"CFBundleShortVersionString": "0.16"},
                       {"CFBundleIdentifier": bundle+".nativetest"}, {"CFBundleSupportedPlatforms": ["iPhoneSimulator"]}]:
            with self.subTest(change=change), self.assertRaises(ValueError):
                check(dict(info, **change), info, entitlements, team, identity)
        for change in [{"get-task-allow": True}, {"application-identifier": "wrong"},
                       {"com.apple.developer.team-identifier": "different"}]:
            with self.subTest(change=change), self.assertRaises(ValueError):
                check(info, info, dict(entitlements, **change), team, identity)

    def test_local_export_sequence(self):
        commands = []

        def tool(cmd, check):
            commands.append(cmd)
            self.assertTrue(check)
            if cmd[0] == "xcodebuild":
                config = plistlib.loads(Path(cmd[-1]).read_bytes())
                self.assertEqual(config["destination"], "export")
                target = Path(cmd[cmd.index("-exportPath")+1])
                target.mkdir()
                (target / "sample.ipa").write_bytes(b"mock")
            elif cmd[0] == "ditto":
                target = Path(cmd[-1]) / "Payload/Enchiridion.app"
                target.mkdir(parents=True)
                (target / "Info.plist").write_bytes(plistlib.dumps(info))
            else:
                self.assertEqual(cmd[:2], ["codesign", "--verify"])

        def read(cmd):
            commands.append(cmd)
            if cmd[0] == "security":
                return plistlib.dumps(data)
            self.assertEqual(cmd[:3], ["codesign", "-d", "--entitlements"])
            return plistlib.dumps(entitlements)

        with TemporaryDirectory() as folder, patch.object(subprocess, "run", tool), patch.object(subprocess, "check_output", read):
            archive = Path(folder) / "Mock.xcarchive"
            app = archive / "Products/Applications/Enchiridion.app"
            app.mkdir(parents=True)
            (app / "Info.plist").write_bytes(plistlib.dumps(info))
            with patch("builtins.print"):
                api["export"](archive, team, profile)
            self.assertEqual([cmd[0] for cmd in commands], ["security", "xcodebuild", "ditto", "codesign", "security", "codesign"])
            self.assertNotIn("-allowProvisioningUpdates", commands[1])
            with self.assertRaises(ValueError):
                api["export"](archive, team, profile)


if __name__ == "__main__":
    unittest.main()
