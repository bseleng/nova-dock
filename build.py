#!/usr/bin/env python3
"""Offline Android SDK and NDK build; no Gradle downloads or external libraries."""
import os
import pathlib
import shutil
import subprocess
import sys
import zipfile
import xml.etree.ElementTree as ET

ROOT=pathlib.Path(__file__).resolve().parent
VERSION=ET.parse(ROOT/"AndroidManifest.xml").getroot().get("{http://schemas.android.com/apk/res/android}versionName")
sdk_default=pathlib.Path.home()/("Library/Android/sdk" if sys.platform=="darwin" else "Android/Sdk")
SDK=pathlib.Path(os.environ.get("ANDROID_SDK_ROOT") or os.environ.get("ANDROID_HOME") or sdk_default)
java_home=os.environ.get("NOVA_JAVA_HOME") or os.environ.get("JAVA_HOME")
if not java_home and sys.platform=="darwin":
    java_home=subprocess.check_output(["/usr/libexec/java_home","-v","17"],text=True).strip()
if not java_home:
    javac=shutil.which("javac")
    if not javac: raise SystemExit("JDK 17 not found. Set NOVA_JAVA_HOME or JAVA_HOME.")
    java_home=str(pathlib.Path(javac).resolve().parent.parent)
JAVA=pathlib.Path(java_home)
BT=SDK/"build-tools/35.0.0"
ANDROID=SDK/"platforms/android-35/android.jar"
BUILD=pathlib.Path(os.environ.get("NOVA_BUILD_DIR",str(ROOT/"build")))
NDK_VERSION="28.2.13676358"
NDK=pathlib.Path(os.environ.get("NOVA_NDK_ROOT",str(SDK/"ndk"/NDK_VERSION)))
compilers=list(NDK.glob("toolchains/llvm/prebuilt/*/bin/aarch64-linux-android26-clang"))
if len(compilers)!=1:
    raise SystemExit(f"Install Android NDK {NDK_VERSION} or set NOVA_NDK_ROOT to its directory.")
APK=pathlib.Path(os.environ.get("NOVA_APK_PATH",str(ROOT/"dist"/f"Nova-Dock-{VERSION}.apk")))
if BUILD.resolve()==ROOT or BUILD.resolve() in ROOT.parents:
    raise SystemExit("NOVA_BUILD_DIR must be a dedicated build directory.")
def run(*args): subprocess.run([str(a) for a in args],check=True,env={**os.environ,"JAVA_HOME":str(JAVA)})
if BUILD.exists(): shutil.rmtree(BUILD)
(BUILD/"classes").mkdir(parents=True)
(BUILD/"dex").mkdir()
(BUILD/"generated").mkdir()
run(BT/"aapt2","compile","--dir",ROOT/"res","-o",BUILD/"resources.zip")
run(BT/"aapt2","link","-o",BUILD/"unsigned.apk","-I",ANDROID,"--manifest",ROOT/"AndroidManifest.xml","--java",BUILD/"generated",BUILD/"resources.zip")
sources=list((ROOT/"src").rglob("*.java"))+list((BUILD/"generated").rglob("*.java"))
run(JAVA/"bin/javac","-encoding","UTF-8","-source","8","-target","8","-bootclasspath",str(ANDROID)+os.pathsep+str(BT/"core-lambda-stubs.jar"),"-d",BUILD/"classes",*sources)
with zipfile.ZipFile(BUILD/"classes.jar","w") as jar:
    for f in (BUILD/"classes").rglob("*.class"): jar.write(f,f.relative_to(BUILD/"classes"))
run(BT/"d8","--min-api","26","--lib",ANDROID,"--output",BUILD/"dex",BUILD/"classes.jar")
run(compilers[0],"-std=c17","-D_GNU_SOURCE","-O2","-Wall","-Wextra","-Werror",
    "-fPIC","-shared","-fvisibility=hidden","-Wl,--no-undefined",ROOT/"native/gip_pad.c",
    "-llog","-o",BUILD/"libnova_gip.so")
with zipfile.ZipFile(BUILD/"unsigned.apk","a",zipfile.ZIP_DEFLATED) as apk:
    apk.write(BUILD/"dex/classes.dex","classes.dex")
    apk.write(BUILD/"libnova_gip.so","lib/arm64-v8a/libnova_gip.so")
run(BT/"zipalign","-f","4",BUILD/"unsigned.apk",BUILD/"aligned.apk")
KEY=ROOT/"keys/local-development.p12"
if not KEY.exists():
    KEY.parent.mkdir(exist_ok=True)
    run(JAVA/"bin/keytool","-genkeypair","-keystore",KEY,"-storetype","PKCS12","-storepass","android","-keypass","android","-alias","nova-dock","-keyalg","RSA","-keysize","3072","-validity","10000","-dname","CN=Nova Dock local development")
APK.parent.mkdir(parents=True,exist_ok=True)
run(BT/"apksigner","sign","--ks",KEY,"--ks-pass","pass:android","--ks-key-alias","nova-dock","--out",APK,BUILD/"aligned.apk")
run(BT/"apksigner","verify","--verbose",APK)
test_sources=[ROOT/"src/local/nova/dock"/name for name in ("StableConnection.java","Profile.java","SettingChanges.java","ControlState.java","OutputMode.java","OutputSpec.java","OutputTransaction.java","GlobalChanges.java","LogBuffer.java","LogEvent.java","LegacyText.java","AnalogScrollState.java","PressGate.java","HoldState.java","GipProtocol.java","VibrationChord.java")]
test_sources+=list((ROOT/"test").rglob("*.java"))
run(JAVA/"bin/javac","-encoding","UTF-8","-d",BUILD/"tests",*test_sources)
run(JAVA/"bin/java","-cp",BUILD/"tests","local.nova.dock.StableConnectionTest")
run(JAVA/"bin/java","-cp",BUILD/"tests","local.nova.dock.SettingChangesTest")
run(JAVA/"bin/java","-cp",BUILD/"tests","local.nova.dock.ControlStateTest")
run(JAVA/"bin/java","-cp",BUILD/"tests","local.nova.dock.LogBufferTest")
run(JAVA/"bin/java","-cp",BUILD/"tests","local.nova.dock.GlobalChangesTest")
run(JAVA/"bin/java","-cp",BUILD/"tests","local.nova.dock.OutputTransactionTest")
run(JAVA/"bin/java","-cp",BUILD/"tests","local.nova.dock.OutputSpecTest")
run(JAVA/"bin/java","-cp",BUILD/"tests","local.nova.dock.AnalogScrollStateTest")
run(JAVA/"bin/java","-cp",BUILD/"tests","local.nova.dock.ProfileControllerTest")
run(JAVA/"bin/java","-cp",BUILD/"tests","local.nova.dock.PressGateTest")
run(JAVA/"bin/java","-cp",BUILD/"tests","local.nova.dock.HoldStateTest")
run(JAVA/"bin/java","-cp",BUILD/"tests","local.nova.dock.GipProtocolTest")
run(JAVA/"bin/java","-cp",BUILD/"tests","local.nova.dock.VibrationChordTest")
print(APK)
