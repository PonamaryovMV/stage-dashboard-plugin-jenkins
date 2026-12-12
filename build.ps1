param(
    [Parameter(ValueFromRemainingArguments = $true)]
    [string[]]$MavenArgs
)

if (-not $MavenArgs -or $MavenArgs.Count -eq 0) {
    $MavenArgs = @("package")
}

$ErrorActionPreference = "Continue"
$workspace = (Get-Location).Path
$image = "maven:3.9-eclipse-temurin-17"
$m2Volume = "jenkins-plugin-m2"

$resilientFlags = @(
    "-Dmaven.resolver.transport=wagon",
    "-Dmaven.wagon.http.retryHandler.count=5",
    "-Dmaven.wagon.httpconnectionManager.ttlSeconds=25"
)

$isDependencyGoal = ($MavenArgs -join " ") -match "dependency:"
$maxAttempts = 3
$exitCode = 1

for ($attempt = 1; $attempt -le $maxAttempts; $attempt++) {
    Write-Host "Running in Docker ($image) [attempt $attempt/$maxAttempts]: mvn $($resilientFlags -join ' ') $($MavenArgs -join ' ')" -ForegroundColor Cyan

    $outputLines = docker run --rm `
        -v "${workspace}:/workspace" `
        -v "${m2Volume}:/root/.m2" `
        -w /workspace `
        $image `
        mvn @resilientFlags @MavenArgs 2>&1 | ForEach-Object {
            $line = $_.ToString()
            Write-Host $line
            $line
        }

    $exitCode = $LASTEXITCODE
    if ($exitCode -eq 0) {
        break
    }

    $outputText = $outputLines -join "`n"
    $isTransferError = $outputText -match "(?i)(Premature end of Content-Length|Could not transfer|Connection reset|Read timed out|wagon|Failed to collect dependencies|Could not resolve dependencies|PluginResolutionException)"

    if (($isDependencyGoal -or $isTransferError) -and $attempt -lt $maxAttempts) {
        $delaySec = $attempt * 3
        Write-Warning "Maven exited with code $exitCode during dependency download. Retrying in ${delaySec}s (attempt $($attempt + 1)/$maxAttempts)..."
        Start-Sleep -Seconds $delaySec
        continue
    }

    break
}

exit $exitCode
