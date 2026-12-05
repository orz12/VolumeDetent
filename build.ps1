param(
    [switch]$Install
)

$ErrorActionPreference = "Stop"
$Proj = Split-Path -Parent $MyInvocation.MyCommand.Path
$Sdk = Join-Path $env:LOCALAPPDATA "Android\Sdk"
$Bt = Join-Path $Sdk "build-tools\36.0.0"
$AndroidJar = Join-Path $Sdk "platforms\android-36\android.jar"
$ApiJar = Join-Path $Proj "lib\libxposed-api.jar"
$ServiceJar = Join-Path $Proj "lib\libxposed-service.jar"
$InterfaceJar = Join-Path $Proj "lib\libxposed-interface.jar"
$Out = Join-Path $Proj "out"
$Dist = Join-Path $Proj "dist"
$VerName = "1.4"
$VerCode = "5"

$props = cmd /c "java -XshowSettings:properties -version 2>&1"
$javaHome = ($props | Select-String "java.home = ").ToString().Split("=", 2)[1].Trim()
$Javac = Join-Path $javaHome "bin\javac.exe"
$Jar = Join-Path $javaHome "bin\jar.exe"
$Keytool = Join-Path $javaHome "bin\keytool.exe"

foreach ($f in @($Javac, $Jar, $Keytool, (Join-Path $Bt "aapt2.exe"), (Join-Path $Bt "zipalign.exe"),
        (Join-Path $Bt "lib\d8.jar"), (Join-Path $Bt "lib\apksigner.jar"), $AndroidJar, $ApiJar, $ServiceJar, $InterfaceJar)) {
    if (-not (Test-Path $f)) { throw "缺少构建依赖: $f" }
}

if (Test-Path $Out) { Remove-Item $Out -Recurse -Force }
New-Item -ItemType Directory -Force -Path (Join-Path $Out "classes"), (Join-Path $Out "dex"), $Dist | Out-Null

Write-Host "[1/6] aapt2"
& (Join-Path $Bt "aapt2.exe") compile --dir (Join-Path $Proj "res") -o (Join-Path $Out "res.zip")
& (Join-Path $Bt "aapt2.exe") link -o (Join-Path $Out "base.apk") -I $AndroidJar `
    --manifest (Join-Path $Proj "AndroidManifest.xml") -R (Join-Path $Out "res.zip") `
    --auto-add-overlay --min-sdk-version 28 --target-sdk-version 36 `
    --version-code $VerCode --version-name $VerName
if ($LASTEXITCODE -ne 0) { throw "aapt2 failed" }

Write-Host "[2/6] javac"
$sources = Get-ChildItem (Join-Path $Proj "src\main\java") -Recurse -Filter *.java | ForEach-Object { $_.FullName }
& $Javac -encoding UTF-8 --release 11 -classpath "$AndroidJar;$ApiJar;$ServiceJar;$InterfaceJar" -d (Join-Path $Out "classes") $sources
if ($LASTEXITCODE -ne 0) { throw "javac failed" }

Write-Host "[3/6] d8"
$classes = Get-ChildItem (Join-Path $Out "classes") -Recurse -Filter *.class | ForEach-Object { $_.FullName }
$classList = Join-Path $Out "classes.txt"
Set-Content -Path $classList -Value $classes -Encoding ascii
& java -cp (Join-Path $Bt "lib\d8.jar") com.android.tools.r8.D8 --release --min-api 28 `
    --lib $AndroidJar --lib $ApiJar --output (Join-Path $Out "dex") "@$classList" $ServiceJar $InterfaceJar
if ($LASTEXITCODE -ne 0) { throw "d8 failed" }

Write-Host "[4/6] package"
$unsigned = Join-Path $Out "unsigned.apk"
Copy-Item (Join-Path $Out "base.apk") $unsigned -Force
$dex = Join-Path $Out "dex\classes.dex"
& $Jar uf $unsigned -C (Join-Path $Out "dex") classes.dex
Push-Location (Join-Path $Proj "src\main\resources")
& $Jar uf $unsigned META-INF/xposed/module.prop META-INF/xposed/java_init.list META-INF/xposed/scope.list
Pop-Location
if (-not (Test-Path $dex)) { throw "missing classes.dex" }

Write-Host "[5/6] zipalign"
$aligned = Join-Path $Out "aligned.apk"
& (Join-Path $Bt "zipalign.exe") -f -p 4 $unsigned $aligned
if ($LASTEXITCODE -ne 0) { throw "zipalign failed" }

Write-Host "[6/6] sign"
$KeyDir = Join-Path $Proj ".keystore"
New-Item -ItemType Directory -Force -Path $KeyDir | Out-Null
$Ks = Join-Path $KeyDir "volumedetent.jks"
if (-not (Test-Path $Ks)) {
    & $Keytool -genkeypair -keystore $Ks -storepass android -keypass android `
        -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 `
        -dname "CN=VolumeDetent,O=Android,C=US" | Out-Null
}
$Apk = Join-Path $Dist "VolumeDetent-$VerName.apk"
& java -jar (Join-Path $Bt "lib\apksigner.jar") sign --ks $Ks --ks-pass pass:android `
    --key-pass pass:android --ks-key-alias androiddebugkey --min-sdk-version 28 `
    --out $Apk $aligned
if ($LASTEXITCODE -ne 0) { throw "apksigner failed" }
& java -jar (Join-Path $Bt "lib\apksigner.jar") verify --min-sdk-version 28 $Apk
Write-Host "OK $Apk"

if ($Install) {
    $adb = Join-Path $env:LOCALAPPDATA "Android\Sdk\platform-tools\adb.exe"
    if (-not (Test-Path $adb)) { throw "缺少 adb: $adb" }
    Write-Host "[7/7] install"
    & $adb install -r $Apk
    if ($LASTEXITCODE -ne 0) { throw "adb install failed" }
    Write-Host "Installed $Apk"
}
