$ErrorActionPreference='Stop'
$root=$PWD.Path
$tools='E:\Lucy\deepseek-harness 工作区'
$bt="$tools\dsha_build\tools\bt\android-14"
$jdk=if(Test-Path "$root\work\jdk\bin\javac.exe"){"$root\work\jdk\bin"}else{"$tools\build_toolchain\jdk-17.0.21+9\bin"}
$api="C:\android-sdk-tmp\platforms\android-34\android.jar"
$lib="$root\outputs\qyin-liquid-glass\assets\android"
$env:TEMP="$root\work"
$env:TMP=$env:TEMP
$dir=New-Item -ItemType Directory -Path ("work/build"+[DateTime]::Now.Ticks)
Set-Location $dir.FullName
function Assert-Result{if($LASTEXITCODE){throw "Build error $LASTEXITCODE"}}
New-Item -ItemType Directory -Path classes,assets,dex | Out-Null
if($env:RELAY_STAGE_HTML){Copy-Item -LiteralPath $env:RELAY_STAGE_HTML -Destination "assets\Relay.html"}else{Copy-Item "$root\outputs\Relay\Relay.html" assets}
Copy-Item "$root\work\relay\contact1.png" assets
# Keep assets flat. This aapt2 on Windows emits literal backslashes inside subfolders.
foreach($edge in 720,1080,1220,1440){
 foreach($layer in 'contact0','contact1','bloom','lens'){
  Copy-Item "$root\outputs\Relay\materials\$edge-$layer.png" assets
 }
}
Copy-Item "$root\outputs\qyin-liquid-glass\LICENSE-MIT" assets
Copy-Item "$root\work\relay\AndroidManifest.xml" .
& "$bt\aapt2.exe" compile --dir "$root\work\relay\res" -o resources.zip
Assert-Result
& "$bt\aapt2.exe" link resources.zip -I $api --manifest AndroidManifest.xml -A assets -o lite.apk
Assert-Result
$src=@("core/GlassStyle","core/GlassMotion","core/GlassLens","core/GlassShader","view/GlassFrame","view/GlassButton") | ForEach-Object { Join-Path $lib "$_.java" }
& "$jdk\javac.exe" -source 8 -target 8 -encoding utf-8 -classpath $api -d classes "$root\work\relay\src\Main.java" "$root\work\relay\src\SettingsSheet.java" "$root\work\relay\src\TouchFeedback.java" "$root\work\relay\src\ShareLibrary.java" "$root\work\relay\src\MobileFiles.java" "$root\work\relay\src\Notes.java" "$root\work\relay\src\NoteOverlay.java" "$root\work\relay\src\InboxStore.java" "$root\work\relay\src\IncomingShare.java" "$root\work\relay\src\DirectLink.java" "$root\work\relay\src\FlashDiscovery.java" "$root\work\relay\src\TransferJobs.java" "$root\work\relay\src\FlashInvite.java" $src
Assert-Result
& "$jdk\jar.exe" cf lib.jar -C classes .
Assert-Result
& "$jdk\java.exe" -cp "$bt\lib\d8.jar" com.android.tools.r8.D8 --lib $api --min-api 26 --output dex lib.jar
Assert-Result
& "$jdk\jar.exe" uf lite.apk -C dex classes.dex
Assert-Result
& "$bt\zipalign.exe" -f 4 lite.apk ready.apk
Assert-Result
$key="$root\work\relay\sign.jks"
if(!(Test-Path $key)){
 & "$jdk\keytool.exe" -genkeypair -keystore $key -alias prismtest -dname "CN=Relay Prototype" -validity 365 -keyalg RSA -keysize 2048 -storepass android -keypass android
 Assert-Result
}
& "$jdk\java.exe" -jar "$bt\lib\apksigner.jar" sign --ks $key --ks-pass pass:android --out test.apk ready.apk
Assert-Result
& "$jdk\java.exe" -jar "$bt\lib\apksigner.jar" verify test.apk
Assert-Result
Add-Type -AssemblyName System.IO.Compression.FileSystem
$archive=[IO.Compression.ZipFile]::OpenRead((Resolve-Path 'test.apk').Path)
try {
 foreach($edge in 720,1080,1220,1440){
  foreach($layer in 'contact0','contact1','bloom','lens'){
   if(!$archive.GetEntry("assets/$edge-$layer.png")){throw "Missing material $edge-$layer"}
  }
 }
} finally { $archive.Dispose() }
Copy-Item test.apk "$root\outputs\Relay\Relay.apk" -Force
& "$bt\aapt.exe" dump permissions test.apk

