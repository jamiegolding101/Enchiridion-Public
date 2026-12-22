#!/usr/bin/env bash
# Run from repo root in a clean checkout. Never reuse this ephemeral test key.
set -euo pipefail
T="$ANDROID_HOME/build-tools/35.0.0"
A="$ANDROID_HOME/platforms/android-35/android.jar"
M=android/app/src/main
mkdir out
mkdir out/{classes,gen,dex}
python - <<'PY'
import pathlib,re
s=pathlib.Path('android/app/src/main/AndroidManifest.xml').read_text().replace('<manifest xmlns:', '<manifest package="au.equinoxsolstice.enchiridion.dev" xmlns:').replace('<uses-permission android:name="android.permission.INTERNET"/>','').replace('"Enchiridion"','"Enchiridion Recovery"').replace('@string/launcher_label','Enchiridion Recovery')
s=re.sub(r'<intent-filter>\s*<action android:name="android.intent.action.VIEW"/>.*?</intent-filter>', '', s, flags=re.S)
assert 'android.intent.action.VIEW' not in s and 'android.permission.INTERNET' not in s
pathlib.Path('out/AndroidManifest.xml').write_text(s)
PY
"$T/aapt2" compile --dir "$M/res" -o out/res.zip
"$T/aapt2" link -I "$A" --manifest out/AndroidManifest.xml --rename-manifest-package au.equinoxsolstice.enchiridion.recovery034 --version-code 38 --version-name 0.34.2 --min-sdk-version 26 --target-sdk-version 35 --java out/gen -o out/base.apk out/res.zip
echo 'class Compile { public static void main(String[] args){ System.exit(javax.tools.ToolProvider.getSystemJavaCompiler().run(null,null,null,args)); } }' > out/Compile.java
java out/Compile.java -source 17 -target 17 -classpath "$A" -d out/classes $(find "$M/java" out/gen -name '*.java')
CP=out/classes:"$JSON_JAR:$A":out/testclasses
mkdir -p out/testclasses
java out/Compile.java -source 17 -target 17 -classpath "$CP" -d out/testclasses tests/{RecoveryCheckTest,RestoreSafetyChecks,BackupWriteTest,BackupVerificationChecks,BackupCryptoChecks}.java
for suite in RecoveryCheckTest RestoreSafetyChecks BackupWriteTest BackupVerificationChecks BackupCryptoChecks; do java -cp "$CP" au.equinoxsolstice.enchiridion.dev.$suite; done
(cd out/classes && zip -qr ../classes.jar .)
java -cp "$T/lib/d8.jar" com.android.tools.r8.D8 --lib "$A" --min-api 26 --output out/dex out/classes.jar
(cd out/dex && zip -q ../base.apk classes*.dex)
"$T/zipalign" -f 4 out/base.apk out/aligned.apk
export PASS=$(python -c 'import secrets;print(secrets.token_hex(24))')
keytool -genkeypair -keystore out/test.p12 -alias enctest -keyalg RSA -keysize 3072 -validity 10000 -dname 'CN=Enchiridion Recovery' -storepass:env PASS
apk=out/Enchiridion-0.34.2-Recovery.apk
java -jar "$T/lib/apksigner.jar" sign --ks out/test.p12 --ks-pass env:PASS --out "$apk" out/aligned.apk
java -jar "$T/lib/apksigner.jar" verify --verbose "$apk"
"$T/zipalign" -c 4 "$apk"
"$T/aapt2" dump badging "$apk" | sed -n "1,3p"
"$T/aapt2" dump permissions "$apk" > out/permissions
if grep -q 'android.permission.INTERNET' out/permissions; then exit 1; fi
sha256sum "$apk" | tee "$apk.sha256"
