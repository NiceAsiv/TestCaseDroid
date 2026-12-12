# Only run on a clean, disposable GitHub-hosted image.
$ErrorActionPreference = 'Stop'
if ($env:GITHUB_ACTIONS -ne 'true' -or $env:RUNNER_OS -ne 'Windows' -or $env:RUNNER_ENVIRONMENT -ne 'github-hosted') {
    throw 'Installer smoke test requires a GitHub-hosted Windows runner'
}
$version = (Get-Content -Raw "$PSScriptRoot/package.json" | ConvertFrom-Json).version
$package = (Resolve-Path "$PSScriptRoot/../target/TestCaseDroid-$version-desktop-full-win-x64.msi").Path
$previous = (Resolve-Path "$PSScriptRoot/../target/upgrade-fixture.msi").Path
$folder = Join-Path $env:ProgramFiles 'TestCaseDroid'
$link = Join-Path ([Environment]::GetFolderPath('CommonPrograms')) 'TestCaseDroid.lnk'

function Installed {
    Get-ItemProperty 'HKLM:\Software\Microsoft\Windows\CurrentVersion\Uninstall\*' |
        Where-Object DisplayName -eq 'TestCaseDroid'
}
function Installer($operation, $file, $step) {
    $log = Join-Path $env:RUNNER_TEMP "$step.log"
    $argsList = @($operation, ('"' + $file + '"'), '/qn', '/norestart', '/L*v', ('"' + $log + '"'))
    $p = Start-Process 'msiexec.exe' -ArgumentList $argsList -PassThru -Wait -WindowStyle Hidden
    if ($p.ExitCode -ne 0) {
        Select-String -LiteralPath $log -Pattern 'Return value 3' -Context 4,0 | Select-Object -First 3
        throw "$step failed with exit code $($p.ExitCode)"
    }
}
if ((Test-Path $folder) -or (Test-Path $link) -or (Installed)) { throw 'Unexpected pre-existing installation' }
$active = $null
try {
    Installer '/i' $previous 'install'
    $active = $previous
    if ((Installed).DisplayVersion -ne '0.0.1') { throw 'Missing upgrade fixture' }
    Installer '/i' $package 'upgrade'
    $active = $package
    if (@(Installed).Count -ne 1 -or (Installed).DisplayVersion -ne $version) { throw 'Upgrade registration failed' }
    if (!(Test-Path $link)) { throw 'Start menu shortcut missing' }
    $env:TCD_TEST_DESKTOP = $folder
    $env:TCD_REVIEW_JAR = (Resolve-Path "$PSScriptRoot/../target/ratio-demo.jar").Path
    npm.cmd run smoke
    if ($LASTEXITCODE -ne 0) { throw 'Installed desktop smoke test failed' }
} finally {
    if ($active) { Installer '/x' $active 'uninstall' }
}
if ((Test-Path "$folder\TestCaseDroid.exe") -or (Test-Path $link) -or (Installed)) { throw 'Uninstall left program entries behind' }
