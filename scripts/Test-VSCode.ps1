$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
Set-Location $projectRoot

$jdkPath = if ($env:JAVA_HOME -and (Test-Path (Join-Path $env:JAVA_HOME 'bin\javac.exe'))) {
    $env:JAVA_HOME
} else {
    $jdk = Get-ChildItem (Join-Path $env:ProgramFiles 'Java') -Directory -Filter 'jdk*' -ErrorAction SilentlyContinue |
        Sort-Object Name -Descending | Select-Object -First 1
    if (-not $jdk) { throw 'Install a JDK (Java 17 or newer), then set JAVA_HOME.' }
    $jdk.FullName
}

$classes = Join-Path $projectRoot 'target\test-classes'
New-Item -ItemType Directory -Force $classes | Out-Null
$sources = @(Get-ChildItem (Join-Path $projectRoot 'src\main\java') -Filter '*.java' -Recurse; Get-ChildItem (Join-Path $projectRoot 'src\test\java') -Filter '*.java' -Recurse) | ForEach-Object FullName
& (Join-Path $jdkPath 'bin\javac.exe') --add-modules jdk.httpserver -encoding UTF-8 -d $classes $sources
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
Push-Location $projectRoot
try { & (Join-Path $jdkPath 'bin\java.exe') --add-modules jdk.httpserver -cp $classes edu.guvi.banking.IntegrationChecks $classes; if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE } }
finally { Pop-Location }
