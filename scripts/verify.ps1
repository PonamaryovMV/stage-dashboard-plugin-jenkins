param(
    [switch]$CheckChangelog,
    [switch]$SkipGraphUpdate
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
Push-Location $root
try {
    $failed = $false

    # 1. ES Module syntax check
    Write-Host "[1/7] Checking ES module syntax..." -ForegroundColor Cyan
    Get-ChildItem "src\main\webapp\js\*.js" | ForEach-Object {
        Get-Content -Raw $_.FullName | node --check --input-type=module
        if ($LASTEXITCODE -ne 0) {
            Write-Error "Syntax error in $($_.Name)"
            $failed = $true
        }
    }

    # 2. Node.js unit tests
    Write-Host "[2/7] Running JS unit tests (node --test)..." -ForegroundColor Cyan
    $jsTests = Get-ChildItem "test-js\*.test.mjs" -ErrorAction SilentlyContinue
    if ($jsTests) {
        node --test ($jsTests | ForEach-Object { $_.FullName })
        if ($LASTEXITCODE -ne 0) { $failed = $true }
    }

    # 3. Jelly CSP & XSS audit
    Write-Host "[3/7] Auditing .jelly files for CSP & escape-by-default..." -ForegroundColor Cyan
    Get-ChildItem -Recurse "src\main\resources" -Filter "*.jelly" | ForEach-Object {
        $content = Get-Content -Raw $_.FullName
        if ($content -notmatch "escape-by-default='true'") {
            Write-Host "FAIL: Missing escape-by-default='true' in $($_.FullName)" -ForegroundColor Red
            $failed = $true
        }
        $inlineScripts = [regex]::Matches($content, "<script(?![^>]*\bsrc=)[^>]*>")
        if ($inlineScripts.Count -gt 0) {
            Write-Host "FAIL: Inline <script> without src= in $($_.FullName)" -ForegroundColor Red
            $failed = $true
        }
        if ($content -match "\son[a-z]+\s*=") {
            Write-Host "FAIL: Inline event handler (on*=) in $($_.FullName)" -ForegroundColor Red
            $failed = $true
        }
    }

    # 4. i18n key parity
    Write-Host "[4/7] Checking i18n key parity (Messages.properties vs Messages_ru.properties)..." -ForegroundColor Cyan
    $enKeys = Get-Content "src\main\resources\io\jenkins\plugins\fleetstages\Messages.properties" |
        Where-Object { $_ -match "^[^#\s][^=]*=" } | ForEach-Object { ($_ -split "=", 2)[0].Trim() }
    $ruKeys = Get-Content "src\main\resources\io\jenkins\plugins\fleetstages\Messages_ru.properties" |
        Where-Object { $_ -match "^[^#\s][^=]*=" } | ForEach-Object { ($_ -split "=", 2)[0].Trim() }
    $i18nDiff = Compare-Object $enKeys $ruKeys
    if ($i18nDiff) {
        Write-Host "FAIL: i18n key mismatch:" -ForegroundColor Red
        $i18nDiff | Format-Table -AutoSize
        $failed = $true
    }

    # 5. Java <-> JS icon key parity
    Write-Host "[5/7] Checking Java <-> JS icon key parity..." -ForegroundColor Cyan
    $registryRaw = Get-Content -Raw "src\main\webapp\js\icon-registry.js"
    $jsIcons = [regex]::Matches($registryRaw, "(?m)^\s{2}([a-z0-9]+):") | ForEach-Object { $_.Groups[1].Value }
    $ruleRaw = Get-Content -Raw "src\main\java\io\jenkins\plugins\fleetstages\config\IconMappingRule.java"
    $javaRuleIcons = [regex]::Matches($ruleRaw, 'new IconMappingRule\([^,]+,\s*"[^"]+",\s*"[^"]+",\s*"([a-z0-9]+)"\)') | ForEach-Object { $_.Groups[1].Value }
    $matcherRaw = Get-Content -Raw "src\main\java\io\jenkins\plugins\fleetstages\service\StageIconMatcher.java"
    $javaMatcherIcons = [regex]::Matches($matcherRaw, 'return\s+"([a-z0-9]+)"') | ForEach-Object { $_.Groups[1].Value }
    $allJavaIcons = ($javaRuleIcons + $javaMatcherIcons) | Sort-Object -Unique
    $missingIcons = $allJavaIcons | Where-Object { $_ -notin $jsIcons }
    if ($missingIcons) {
        Write-Host "FAIL: Icon keys used in Java but missing in icon-registry.js: $($missingIcons -join ', ')" -ForegroundColor Red
        $failed = $true
    }

    # 6. ADR-001 check
    Write-Host "[6/7] Checking ADR-001 (no pipeline-graph-view in pom.xml)..." -ForegroundColor Cyan
    $pom = Get-Content -Raw "pom.xml"
    if ($pom -match "<artifactId>\s*pipeline-graph-view\s*</artifactId>") {
        Write-Host "FAIL: ADR-001 violation: pipeline-graph-view found in pom.xml" -ForegroundColor Red
        $failed = $true
    }

    # 6b. data-* attribute contract & dead i18n keys (#A68)
    Write-Host "[6b/7] Checking data-* contract and unused i18n keys..." -ForegroundColor Cyan
    foreach ($jsFile in @("src\main\webapp\js\icon-pack-c.js", "src\main\webapp\js\timeline-renderer.js", "src\main\webapp\js\tiles-renderer.js")) {
        $jsRaw = Get-Content -Raw $jsFile
        if ($jsRaw -match 'data-stage-node=') {
            foreach ($reqAttr in @('data-job=', 'data-build=', 'data-node-id=', 'data-stage-name=')) {
                if ($jsRaw -notmatch [regex]::Escape($reqAttr)) {
                    Write-Host "FAIL: $jsFile defines data-stage-node= but is missing $reqAttr" -ForegroundColor Red
                    $failed = $true
                }
            }
        }
    }
    Get-ChildItem -Recurse "src\main\resources" -Filter "*.jelly" | ForEach-Object {
        $jellyRaw = Get-Content -Raw $_.FullName
        if ($jellyRaw -match 'id="jfs-root"') {
            foreach ($reqAttr in @('data-api-runs=', 'data-root-url=', 'data-title=', 'data-limit=')) {
                if ($jellyRaw -notmatch [regex]::Escape($reqAttr)) {
                    Write-Host "FAIL: $($_.Name) defines #jfs-root but is missing $reqAttr" -ForegroundColor Red
                    $failed = $true
                }
            }
        }
    }
    $cardsCss = Get-Content -Raw "src\main\webapp\css\jfs-cards.css"
    if ($cardsCss -notmatch '\.jfs-graph-wrap\s+svg\s*\{[^}]*flex-shrink\s*:\s*0') {
        Write-Host "FAIL: jfs-cards.css .jfs-graph-wrap svg must keep flex-shrink: 0 (#A90 zoom guard)" -ForegroundColor Red
        $failed = $true
    }
    $logCss = Get-Content -Raw "src\main\webapp\css\jfs-log-drawer.css"
    if ($logCss -notmatch '\.jfs-log-unified\s*\{[^}]*position\s*:\s*relative' -or $logCss -notmatch '\.jfs-log-unified\s*\{[^}]*overflow-anchor\s*:\s*none') {
        Write-Host "FAIL: jfs-log-drawer.css .jfs-log-unified must keep position: relative and overflow-anchor: none (#A91)" -ForegroundColor Red
        $failed = $true
    }
    $allMainSrc = (Get-ChildItem -Recurse "src\main\webapp\js","src\main\java","src\main\resources" -Include *.js,*.java,*.jelly | Get-Content -Raw) -join "`n"
    $deadKeys = $enKeys | Where-Object { $allMainSrc -notmatch [regex]::Escape($_) }
    if ($deadKeys.Count -gt 0) {
        Write-Host "  WARN: Unused i18n keys ($($deadKeys.Count)): $($deadKeys -join ', ')" -ForegroundColor Yellow
    }

    # 7. Auto-update graphify AST graph (0 LLM tokens)
    if (-not $SkipGraphUpdate -and -not $failed) {
        Write-Host "[7/7] Updating graphify AST graph (--code-only)..." -ForegroundColor Cyan
        $uvDir = (uv tool dir 2>$null)
        $py = if ($uvDir) { Join-Path $uvDir.Trim() "graphifyy\Scripts\python.exe" } else { "" }
        if (-not $py -or -not (Test-Path $py)) { $py = "python" }
        & $py -c "import graphify" 2>$null
        if ($LASTEXITCODE -eq 0) {
            $prevEap = $ErrorActionPreference
            $ErrorActionPreference = "Continue"
            & $py -m graphify . --update --no-viz --code-only 2>&1 | Out-String -Stream | Select-Object -Last 4
            $ErrorActionPreference = $prevEap
            if ($LASTEXITCODE -ne 0) {
                Write-Host "WARN: graphify update exited with $LASTEXITCODE" -ForegroundColor Yellow
            }
        } else {
            Write-Host "  graphify not installed, skipping." -ForegroundColor DarkGray
        }
    }

    # Optional: CHANGELOG check for pre-commit
    if ($CheckChangelog) {
        $staged = git diff --cached --name-only 2>$null
        $srcChanged = $staged | Where-Object { $_ -match "^src/" }
        if ($srcChanged -and ($staged -notcontains "CHANGELOG.md")) {
            Write-Host "WARN: src/ files staged without CHANGELOG.md. Remember AGENTS.md Mandatory Change Tracking!" -ForegroundColor Yellow
        }
    }

    if ($failed) {
        Write-Host "VERIFICATION FAILED." -ForegroundColor Red
        exit 1
    }
    Write-Host "ALL CONTRACT & JS CHECKS PASSED." -ForegroundColor Green
    exit 0
} finally {
    Pop-Location
}
