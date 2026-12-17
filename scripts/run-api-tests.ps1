param(
    [switch]$ExistingStack,
    [ValidateRange(1,3)][int]$Runs = 3,
    [string]$MavenRepository = "",
    [string]$FaultAuthUrl = "",
    [switch]$SkipStatusFaults,
    [switch]$KeepStack
)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
Push-Location $root
$evidence = Join-Path $root 'services/api-tests/target/evidence'
New-Item -ItemType Directory -Force -Path $evidence | Out-Null
try {
    if (-not $ExistingStack) {
        & docker compose -p smp-lab5 -f compose.api-tests.yaml up --build -d --wait --wait-timeout 240
        if ($LASTEXITCODE -ne 0) { throw 'Docker Compose failed to start the lab 5 stack' }
    }
    $arguments = @('-f', 'services/pom.xml', '-Papi-tests', 'test', '-B', '-ntp', '-Dcheckstyle.skip=true')
    if ($FaultAuthUrl) { $arguments += "-Dapi.authFault=$FaultAuthUrl" }
    if ($MavenRepository) { $arguments += "-Dmaven.repo.local=$MavenRepository" }
    if (-not $ExistingStack) {
        foreach ($pair in @(@('gateway',18080),@('cards',18081),@('switch',18082),@('auth',18083),@('merchant',18084),@('logger',18088),@('terminal',18085),@('bin',18096),@('authFault',18093))) {
            $arguments += "-Dapi.$($pair[0])=http://localhost:$($pair[1])"
        }
    }
    $reportDirectory = Join-Path $root 'services/api-tests/target/surefire-reports'
    $testDirectory = Join-Path $root 'services/api-tests/src/test/java/com/processing/api'
    $mainClasses = @(Get-ChildItem -LiteralPath $testDirectory -Filter '*Test.java' -File | ForEach-Object { $_.BaseName })
    $outageClasses = @('OutageContractsIT', 'RateLimitIT')
    $httpClasses = @(Get-ChildItem -LiteralPath $testDirectory -Filter '*IT.java' -File |
        Where-Object { $_.BaseName -notin $outageClasses } | ForEach-Object { $_.BaseName })

    function Save-StageResults([string]$stage, [string[]]$classes, [int]$exitCode) {
        $folder = Join-Path $round $stage
        New-Item -ItemType Directory -Force -Path $folder | Out-Null
        $count = 0
        foreach ($class in $classes) {
            $file = Join-Path $reportDirectory "TEST-com.processing.api.$class.xml"
            if (-not (Test-Path -LiteralPath $file) -or (Get-Item -LiteralPath $file).LastWriteTimeUtc -lt $start) {
                throw "No current report for $class in run $run. See $round"
            }
            if ($stage -ne 'http-status' -or $exitCode -ne 0) {
                Copy-Item -LiteralPath $file -Destination $folder
            }
            [xml]$xml = Get-Content -LiteralPath $file -Raw -Encoding utf8
            $suite = $xml.testsuite
            if ([int]$suite.tests -le 0 -or [int]$suite.errors -or [int]$suite.failures -or
                ([int]$suite.skipped -and -not ($ExistingStack -and -not $FaultAuthUrl -and $class -eq 'AuthorizationFailuresTest'))) {
                throw "$class did not pass all checks in run $run. See $round"
            }
            $count += [int]$suite.tests - [int]$suite.skipped
        }
        if ($exitCode -ne 0) { throw "Run $run, $stage failed. See $round" }
        Write-Host "Run $run, $stage passed $count tests"
        return $count
    }

    $results = @()
    for ($run = 1; $run -le $Runs; $run++) {
        $round = Join-Path $evidence "full/run-$run"
        New-Item -ItemType Directory -Force -Path $round | Out-Null
        $start = [DateTime]::UtcNow
        & mvn @arguments 2>&1 | Tee-Object -FilePath (Join-Path $round 'main.txt')
        $main = Save-StageResults 'main' $mainClasses $LASTEXITCODE
        $http = 0
        $outages = 0
        if (-not $SkipStatusFaults) {
            $statusArguments = @('scripts/run-http-status-tests.py', '--runs', '1', '--round-number', [string]$run)
            if ($run -gt 1) { $statusArguments += '--skip-build' }
            if ($MavenRepository) { $statusArguments += @('--maven-repository', $MavenRepository) }
            if (-not $ExistingStack) {
                $statusArguments += @('--database-url', 'jdbc:postgresql://localhost:15432/smp_db',
                    '--existing-gateway', 'http://localhost:18080', '--cards-url', 'http://localhost:18081',
                    '--bin-url', 'http://localhost:18096')
            }
            $start = [DateTime]::UtcNow
            & python @statusArguments
            $http = Save-StageResults 'http-status' $httpClasses $LASTEXITCODE
        }
        if (-not $ExistingStack) {
            # Faults only affect the isolated smp-lab5 project.
            $outageArguments = $arguments + @('-Dtest=OutageContractsIT,RateLimitIT', '-Dapi.rate=http://localhost:18094',
                '-Dapi.isolatedOutages=true', "-Dapi.projectRoot=$root")
            $start = [DateTime]::UtcNow
            & mvn @outageArguments 2>&1 | Tee-Object -FilePath (Join-Path $round 'outages.txt')
            $outages = Save-StageResults 'outages' $outageClasses $LASTEXITCODE
        }
        $results += [ordered]@{run=$run; main=$main; http=$http; outages=$outages; passed=($main+$http+$outages)}
        ConvertTo-Json -InputObject $results | Set-Content -LiteralPath (Join-Path $evidence 'full/summary.json') -Encoding utf8
    }
} finally {
    if (-not $ExistingStack) {
        & docker compose -p smp-lab5 -f compose.api-tests.yaml logs --no-color *> (Join-Path $evidence 'compose.txt')
        if (-not $KeepStack) {
            # Only the isolated smp-lab5 project and its test volume are removed.
            & docker compose -p smp-lab5 -f compose.api-tests.yaml down --volumes
        }
    }
    Pop-Location
}
