param(
    [string]$AndroidSdkRoot = $env:ANDROID_HOME,
    [string]$JavaHome = $env:JAVA_HOME,
    [string]$BuildToolsVersion = '34.0.0',
    [string]$SigningKeystore,
    [string]$SigningAlias = 'tvtoolkit'
)
$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path $PSScriptRoot -Parent
if (!$AndroidSdkRoot) { throw 'Supply -AndroidSdkRoot or set ANDROID_HOME.' }
if (!$JavaHome) { throw 'Supply -JavaHome or set JAVA_HOME to JDK 17.' }
$nativeSuffix = if ($IsWindows) { '.exe' } else { '' }
$sdkTools = Join-Path $AndroidSdkRoot "build-tools/$BuildToolsVersion"
$androidJar = Join-Path $AndroidSdkRoot 'platforms/android-34/android.jar'
foreach ($required in @($androidJar, (Join-Path $JavaHome "bin/javac$nativeSuffix"),
    (Join-Path $sdkTools "aapt2$nativeSuffix"), (Join-Path $sdkTools 'lib/d8.jar'),
    (Join-Path $sdkTools 'lib/apksigner.jar'))) {
    if (!(Test-Path -LiteralPath $required)) { throw "Missing prerequisite: $required" }
}
function Invoke-BuildTool([string]$program, [string[]]$arguments) {
    & $program @arguments
    if ($LASTEXITCODE -ne 0) { throw "Build failed: $([IO.Path]::GetFileName($program)), exit $LASTEXITCODE" }
}
$java = Join-Path $JavaHome "bin/java$nativeSuffix"
$javac = Join-Path $JavaHome "bin/javac$nativeSuffix"
$jar = Join-Path $JavaHome "bin/jar$nativeSuffix"
if (!$SigningKeystore) { $SigningKeystore = Join-Path $repoRoot '.local/signing/development.p12' }
$env:TV_TOOLKIT_STORE_PASS = if ($env:TV_SIGNING_STORE_PASSWORD) { $env:TV_SIGNING_STORE_PASSWORD } else { 'android' }
if (!(Test-Path -LiteralPath $SigningKeystore)) {
    $keyParent = Split-Path ([IO.Path]::GetFullPath($SigningKeystore)) -Parent
    New-Item -ItemType Directory -Path $keyParent -Force | Out-Null
    Invoke-BuildTool (Join-Path $JavaHome "bin/keytool$nativeSuffix") @('-genkeypair',
        '-keystore', $SigningKeystore, '-storetype', 'PKCS12', '-storepass:env', 'TV_TOOLKIT_STORE_PASS',
        '-keypass:env', 'TV_TOOLKIT_STORE_PASS', '-alias', $SigningAlias, '-keyalg', 'RSA',
        '-keysize', '2048', '-validity', '3650', '-dname', 'CN=ARC Volume Development')
}
$apps = @('arc-helper')
foreach ($module in $apps) {
    $sourceRoot = Join-Path $repoRoot "apps/$module"
    $outputRoot = Join-Path $repoRoot "build/$module"
    # Unique intermediates avoid stale classes without deleting any existing directory.
    $temporaryRoot = Join-Path $outputRoot ([Guid]::NewGuid().ToString('N'))
    $classes = Join-Path $temporaryRoot 'classes'
    $dex = Join-Path $temporaryRoot 'dex'
    New-Item -ItemType Directory -Path $classes,$dex -Force | Out-Null
    $sources = @(Get-ChildItem -LiteralPath (Join-Path $sourceRoot 'java') -Filter '*.java' -Recurse | ForEach-Object { $_.FullName })
    Invoke-BuildTool $javac (@('-encoding','UTF-8','--release','8','-classpath',$androidJar,'-d',$classes) + $sources)
    $classJar = Join-Path $temporaryRoot 'classes.jar'
    Invoke-BuildTool $jar @('cf',$classJar,'-C',$classes,'.')
    Invoke-BuildTool $java @('-cp',(Join-Path $sdkTools 'lib/d8.jar'),'com.android.tools.r8.D8',
        '--lib',$androidJar,'--min-api','26','--output',$dex,$classJar)
    $resources = Join-Path $temporaryRoot 'resources.zip'
    $unsigned = Join-Path $temporaryRoot 'unsigned.apk'
    $aligned = Join-Path $temporaryRoot 'aligned.apk'
    $apk = Join-Path $outputRoot "$module.apk"
    Invoke-BuildTool (Join-Path $sdkTools "aapt2$nativeSuffix") @('compile','--dir',(Join-Path $sourceRoot 'res'),'-o',$resources)
    Invoke-BuildTool (Join-Path $sdkTools "aapt2$nativeSuffix") @('link','-I',$androidJar,'--manifest',
        (Join-Path $sourceRoot 'AndroidManifest.xml'),'-o',$unsigned,$resources)
    Invoke-BuildTool $jar @('uf',$unsigned,'-C',$dex,'classes.dex')
    Invoke-BuildTool (Join-Path $sdkTools "zipalign$nativeSuffix") @('-f','4',$unsigned,$aligned)
    $signer = Join-Path $sdkTools 'lib/apksigner.jar'
    Invoke-BuildTool $java @('-jar',$signer,'sign','--ks',$SigningKeystore,'--ks-key-alias',$SigningAlias,
        '--ks-pass','env:TV_TOOLKIT_STORE_PASS','--key-pass','env:TV_TOOLKIT_STORE_PASS','--out',$apk,$aligned)
    Invoke-BuildTool $java @('-jar',$signer,'verify','--verbose',$apk)
    Write-Output "Built: $apk"
}
