param(
    [string]$Ref = "upstream/master"
)

$ErrorActionPreference = "Stop"
$RepoDir = Split-Path -Parent $PSScriptRoot
Push-Location $RepoDir
try {
    $status = git status --porcelain
    if ($status) {
        Write-Error "Working tree is not clean. Commit or stash changes before syncing upstream."
    }

    Write-Host "Fetching upstream (HTTP/1.1)..." -ForegroundColor Cyan
    git -c http.version=HTTP/1.1 fetch --tags upstream

    $current = (git rev-parse --abbrev-ref HEAD).Trim()
    if ($current -ne "custom/main") {
        Write-Host "Switching from $current to custom/main..." -ForegroundColor Yellow
        git checkout custom/main
    }

    Write-Host "Fast-forwarding local master to upstream/master..." -ForegroundColor Cyan
    git fetch upstream master:master

    Write-Host "Merging $Ref into custom/main..." -ForegroundColor Cyan
    git merge --no-edit $Ref

    Write-Host "`nUpstream sync complete! Review with 'git log -n 5' and run:" -ForegroundColor Green
    Write-Host "  .\gradlew.bat testDebugUnitTest assembleDebug" -ForegroundColor Green
} finally {
    Pop-Location
}
