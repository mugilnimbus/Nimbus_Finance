[CmdletBinding()]
param(
    [switch]$NoVersionBump,
    [switch]$SkipChecks,
    [string]$ReleaseDirectory
)

$ErrorActionPreference = "Stop"
$projectRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
. (Join-Path $PSScriptRoot "use-java.ps1")
Use-NimbusJava -ProjectRoot $projectRoot

# Fail before changing version files when the Android SDK has not been configured.
if ([string]::IsNullOrWhiteSpace($env:ANDROID_HOME) -and
    [string]::IsNullOrWhiteSpace($env:ANDROID_SDK_ROOT) -and
    -not (Test-Path -LiteralPath (Join-Path $projectRoot "local.properties"))) {
    throw "Configure ANDROID_HOME or local.properties with your Android SDK before building."
}

if ([string]::IsNullOrWhiteSpace($env:NIMBUS_CONTRACT_REPOSITORY)) {
    $contractPom = Join-Path (Split-Path (Split-Path $projectRoot -Parent) -Parent) ".packages\com\nimbus\mobile\nimbus-ai-contract\1.0.0\nimbus-ai-contract-1.0.0.pom"
    if (-not (Test-Path -LiteralPath $contractPom)) {
        throw "Nimbus AI contract 1.0.0 is not published. Build the sibling Nimbus_Mobile_AI_Runtime project first."
    }
}

$appBuild = Join-Path $projectRoot "app\build.gradle.kts"
$rootBuild = Join-Path $projectRoot "build.gradle.kts"
$appText = [IO.File]::ReadAllText($appBuild)
$versionMatch = [regex]::Match($appText, 'versionName\s*=\s*"(\d+)\.(\d+)\.(\d+)"')
$codeMatch = [regex]::Match($appText, 'versionCode\s*=\s*(\d+)')
if (-not $versionMatch.Success -or -not $codeMatch.Success) {
    throw "Finance versionName/versionCode could not be read."
}

if (-not $NoVersionBump) {
    $version = "{0}.{1}.{2}" -f $versionMatch.Groups[1].Value, $versionMatch.Groups[2].Value, ([int]$versionMatch.Groups[3].Value + 1)
    $code = [int]$codeMatch.Groups[1].Value + 1
    $appText = [regex]::Replace($appText, 'versionName\s*=\s*"\d+\.\d+\.\d+"', "versionName = `"$version`"", 1)
    $appText = [regex]::Replace($appText, 'versionCode\s*=\s*\d+', "versionCode = $code", 1)
    [IO.File]::WriteAllText($appBuild, $appText, (New-Object Text.UTF8Encoding($false)))
    $rootText = [IO.File]::ReadAllText($rootBuild)
    $rootText = [regex]::Replace($rootText, '(?m)^version\s*=\s*"\d+\.\d+\.\d+"', "version = `"$version`"", 1)
    [IO.File]::WriteAllText($rootBuild, $rootText, (New-Object Text.UTF8Encoding($false)))
} else {
    $version = $versionMatch.Groups[1].Value + "." + $versionMatch.Groups[2].Value + "." + $versionMatch.Groups[3].Value
    $code = [int]$codeMatch.Groups[1].Value
}

Push-Location $projectRoot
try {
    $tasks = @(
        ":app:assembleDebug"
    )
    if (-not $SkipChecks) {
        $tasks = @(
            ":app:testDebugUnitTest",
            ":app:lintDebug"
        ) + $tasks
    }
    & .\gradlew.bat @tasks --dependency-verification=strict
    if ($LASTEXITCODE -ne 0) { throw "Nimbus Finance Gradle build failed." }
} finally {
    Pop-Location
}

if ([string]::IsNullOrWhiteSpace($ReleaseDirectory)) {
    $ReleaseDirectory = Join-Path (Split-Path $projectRoot -Parent) "var\dist"
}
New-Item -ItemType Directory -Path $ReleaseDirectory -Force | Out-Null
$sourceApk = Join-Path $projectRoot "app\build\outputs\apk\debug\app-debug.apk"
$releaseApk = Join-Path $ReleaseDirectory "Nimbus-Finance-v$version.apk"
Copy-Item -LiteralPath $sourceApk -Destination $releaseApk -Force

$checksumPath = Join-Path $ReleaseDirectory "SHA256SUMS.txt"
Get-ChildItem -LiteralPath $ReleaseDirectory -Filter "Nimbus-*.apk" -File |
    Sort-Object Name |
    ForEach-Object { "{0}  {1}" -f (Get-FileHash -LiteralPath $_.FullName -Algorithm SHA256).Hash, $_.Name } |
    Set-Content -LiteralPath $checksumPath -Encoding utf8

Write-Host "Nimbus Finance $version (versionCode $code) built."
Write-Host $releaseApk
