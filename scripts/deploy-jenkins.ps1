param(
    [string]$HpiPath = "target\fleet-stages.hpi",
    [string]$SmokeApiPath = "job/fleet-demo/fleet-stages/api/runs",
    [int]$WaitTimeoutSeconds = 120
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
Push-Location $root
try {
    if (-not (Test-Path ".env.local")) {
        throw ".env.local not found in repository root."
    }
    if (-not (Test-Path $HpiPath)) {
        throw "Artifact $HpiPath not found. Run .\build.ps1 package -DskipTests first."
    }

    $envMap = @{}
    Get-Content ".env.local" | ForEach-Object {
        if ($_ -match "^\s*([A-Za-z0-9_]+)\s*=\s*(.+?)\s*$") {
            $envMap[$matches[1]] = $matches[2]
        }
    }

    $baseUrl = ($envMap["JENKINS_URL"] -replace "/+$", "")
    $user = $envMap["JENKINS_USER"]
    $token = $envMap["JENKINS_TOKEN"]
    if (-not $baseUrl -or -not $user -or -not $token) {
        throw "JENKINS_URL, JENKINS_USER, and JENKINS_TOKEN must be set in .env.local."
    }

    $authArg = "${user}:${token}"

    Write-Host "[1/4] Fetching Jenkins CSRF crumb from $baseUrl..." -ForegroundColor Cyan
    $crumbJson = curl.exe -sS -u $authArg "$baseUrl/crumbIssuer/api/json"
    $crumbObj = $crumbJson | ConvertFrom-Json
    $crumbHeader = "$($crumbObj.crumbRequestField):$($crumbObj.crumb)"

    Write-Host "[2/4] Uploading $HpiPath..." -ForegroundColor Cyan
    $uploadStatus = curl.exe -sS -o NUL -w "%{http_code}" -u $authArg -H $crumbHeader `
        -F "name=@$HpiPath" -F "pluginUrl=" "$baseUrl/pluginManager/uploadPlugin"
    if ($uploadStatus -notmatch "^(200|302)$") {
        throw "Plugin upload failed with HTTP $uploadStatus"
    }

    Write-Host "[3/4] Triggering safeRestart..." -ForegroundColor Cyan
    $restartStatus = curl.exe -sS -o NUL -w "%{http_code}" -u $authArg -H $crumbHeader `
        -X POST "$baseUrl/safeRestart"
    if ($restartStatus -notmatch "^(200|302|503)$") {
        throw "safeRestart returned unexpected HTTP $restartStatus"
    }

    Write-Host "[4/4] Waiting for Jenkins to come back online (timeout ${WaitTimeoutSeconds}s)..." -ForegroundColor Cyan
    $deadline = (Get-Date).AddSeconds($WaitTimeoutSeconds)
    $ready = $false
    while ((Get-Date) -lt $deadline) {
        Start-Sleep -Seconds 3
        $code = curl.exe -sS -o NUL -w "%{http_code}" -u $authArg "$baseUrl/$SmokeApiPath" 2>$null
        if ($code -eq "200") {
            $ready = $true
            break
        }
        Write-Host "  waiting... (HTTP $code)" -ForegroundColor DarkGray
    }

    if (-not $ready) {
        throw "Jenkins did not return HTTP 200 on /$SmokeApiPath within ${WaitTimeoutSeconds}s"
    }

    $assetCode = curl.exe -sS -o NUL -w "%{http_code}" -u $authArg "$baseUrl/plugin/fleet-stages/js/fleet-app.js"
    Write-Host "DEPLOY & SMOKE CHECK PASSED: /$SmokeApiPath -> HTTP 200, fleet-app.js -> HTTP $assetCode" -ForegroundColor Green
} finally {
    Pop-Location
}
