[CmdletBinding()]
param(
    [string]$UnsignedApk = (Join-Path $PSScriptRoot '../app/build/outputs/apk/release/app-release-unsigned.apk'),
    [string]$OutputDirectory = (Join-Path $PSScriptRoot '../outputs')
)

$ErrorActionPreference = 'Stop'
$root = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..')).Path
$buildTools = Join-Path $env:ANDROID_HOME 'build-tools/36.0.0'
$source = (Resolve-Path -LiteralPath $UnsignedApk).Path
$keystore = Join-Path $root '.release-signing/bibletoday-release.p12'
$passwordPath = Join-Path $root '.release-signing/password.dpapi'
$expectedSigner = 'fd52d5d16ea0980f6526d87451083fc4bb034f0be1fc4ff227a9113b470d1a10'

if (!(Test-Path -LiteralPath $keystore -PathType Leaf) -or !(Test-Path -LiteralPath $passwordPath -PathType Leaf)) {
    throw 'The original release key and its protected password are required to sign an update.'
}

$metadata = (& "$buildTools/aapt2.exe" dump badging $source) -join "`n"
if ($LASTEXITCODE -ne 0 -or $metadata -match '(?m)^application-debuggable' -or
    $metadata -notmatch "(?m)^package: name='org\.bibletoday\.app' versionCode='\d+' versionName='(\d+\.\d+\.\d+)'") {
    throw 'Expected a non-debug Bible Today APK with a numeric release version.'
}
$version = $Matches[1]
$outputRoot = (New-Item -ItemType Directory -Force -Path $OutputDirectory).FullName
$output = Join-Path $outputRoot "BibleToday-$version-release.apk"
if (Test-Path -LiteralPath $output) { throw "Release APK already exists at $output" }

$staged = Join-Path $outputRoot ('.signing-' + [guid]::NewGuid().ToString('N') + '.apk')
$protected = (Get-Content -LiteralPath $passwordPath -Raw).Trim() | ConvertTo-SecureString
$previousSecret = $env:BIBLE_TODAY_RELEASE_SECRET
try {
    $env:BIBLE_TODAY_RELEASE_SECRET = [Net.NetworkCredential]::new('', $protected).Password
    & "$buildTools/apksigner.bat" sign --ks $keystore --ks-key-alias bibletoday-release `
        --ks-pass env:BIBLE_TODAY_RELEASE_SECRET --v4-signing-enabled false --out $staged $source
    if ($LASTEXITCODE -ne 0) { throw 'APK signing failed.' }

    & "$buildTools/zipalign.exe" -c -P 16 4 $staged
    if ($LASTEXITCODE -ne 0) { throw 'APK alignment verification failed.' }

    $report = (& "$buildTools/apksigner.bat" verify --verbose --print-certs $staged) -join "`n"
    if ($LASTEXITCODE -ne 0 -or $report -notmatch "(?m)^Signer #1 certificate SHA-256 digest: $expectedSigner$") {
        throw 'APK signature verification failed.'
    }
    Move-Item -LiteralPath $staged -Destination $output
    Get-FileHash -LiteralPath $output -Algorithm SHA256
} finally {
    $env:BIBLE_TODAY_RELEASE_SECRET = $previousSecret
    $protected.Dispose()
    if (Test-Path -LiteralPath $staged) { Remove-Item -LiteralPath $staged }
}
