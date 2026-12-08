# Runs the red/green evidence for sessions 8-13 and saves every output to ..\lending-e14-evidence\
# Needs only Docker Desktop running. If JDK 17+ or Maven are missing, a portable JDK 21 and
# Maven 3.9.9 are downloaded once to ..\lending-e14-tools\ (nothing is installed on the system).
# Run from the repository folder:
#   powershell -ExecutionPolicy Bypass -File scripts\run-red-green-evidence.ps1
# Only some sessions (tag prefixes; "mutant" for the session 13 mutation trial):
#   powershell -ExecutionPolicy Bypass -File scripts\run-red-green-evidence.ps1 -Only s11,s12,s13,mutant

param([string[]]$Only = @())

$ErrorActionPreference = "Continue"
$ProgressPreference = "SilentlyContinue"
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12

$repoFolder = Split-Path $PSScriptRoot -Parent
$parentFolder = Split-Path $repoFolder -Parent
$evidenceFolder = Join-Path $parentFolder "lending-e14-evidence"
$toolsFolder = Join-Path $parentFolder "lending-e14-tools"
New-Item -ItemType Directory -Force -Path $evidenceFolder, $toolsFolder | Out-Null
Set-Location $repoFolder

function Get-PortableTool($downloadUrl, $toolName) {
    $downloadedZip = Join-Path $toolsFolder "$toolName.zip"
    $unzipFolder = Join-Path $toolsFolder $toolName
    if (-not (Test-Path $unzipFolder)) {
        Write-Host "Downloading $toolName ..."
        Invoke-WebRequest -Uri $downloadUrl -OutFile $downloadedZip -UseBasicParsing -ErrorAction Stop
        Expand-Archive -Path $downloadedZip -DestinationPath $unzipFolder -Force -ErrorAction Stop
        Remove-Item $downloadedZip
    }
    return (Get-ChildItem $unzipFolder -Directory | Select-Object -First 1).FullName
}

# --- Java 17+ -------------------------------------------------------------------------------
$hasJava17 = $false
try {
    $javaVersionLine = (& java -version 2>&1 | Select-Object -First 1).ToString()
    if ($javaVersionLine -match '"(\d+)') { $hasJava17 = [int]$Matches[1] -ge 17 }
} catch { }
if (-not $hasJava17) {
    $portableJdk = Get-PortableTool "https://api.adoptium.net/v3/binary/latest/21/ga/windows/x64/jdk/hotspot/normal/eclipse" "jdk21"
    $env:JAVA_HOME = $portableJdk
    $env:Path = "$portableJdk\bin;" + $env:Path
}

# --- Maven -----------------------------------------------------------------------------------
$mavenCmd = (Get-Command mvn -ErrorAction SilentlyContinue).Source
if (-not $mavenCmd) {
    $portableMaven = Get-PortableTool "https://archive.apache.org/dist/maven/maven-3/3.9.9/binaries/apache-maven-3.9.9-bin.zip" "maven"
    $mavenCmd = Join-Path $portableMaven "bin\mvn.cmd"
}

# --- Docker ----------------------------------------------------------------------------------
& docker info *> $null
if ($LASTEXITCODE -ne 0) {
    Write-Host "Docker is not running. Open Docker Desktop, wait until it says 'Engine running', and run this script again." -ForegroundColor Red
    exit 1
}

# Docker Engine 29+ refuses the old API version used by default by Testcontainers 1.20 (HTTP 400).
# docker-java reads ~/.docker-java.properties, so this fixes every tag without changing the code.
$dockerJavaConfig = Join-Path $env:USERPROFILE ".docker-java.properties"
if (-not (Test-Path $dockerJavaConfig) -or -not (Select-String -Path $dockerJavaConfig -Pattern "^api.version" -Quiet)) {
    Add-Content -Path $dockerJavaConfig -Value "api.version=1.44" -Encoding ASCII
    Write-Host "Wrote api.version=1.44 to $dockerJavaConfig (needed for Docker Engine 29+)."
}

"java:   " + (& java -version 2>&1 | Select-Object -First 1)
"maven:  " + (& $mavenCmd -v 2>&1 | Select-Object -First 1)
"docker: " + (& docker version --format "{{.Server.Version}}" 2>&1)

$limitRuleFile = "src\main\java\lending\issues\domain\IssueRule.java"
$issueUseCaseFile = "src\main\java\lending\issues\application\IssueItemUseCase.java"

$evidenceRuns = @(
    @{ Tag = "s8-red";       Test = "IssueE14RaceTest";                    Expect = "FAIL" },
    @{ Tag = "s8-green";     Test = "IssueE14RaceTest";                    Expect = "PASS" },
    @{ Tag = "s9-red";       Test = "ModuleBoundaryTest";                  Expect = "FAIL" },
    @{ Tag = "s9-green";     Test = "";                                    Expect = "PASS" },
    @{ Tag = "s10-red";      Test = "LostResponseRetryTest";               Expect = "FAIL" },
    @{ Tag = "s10-green";    Test = "";                                    Expect = "PASS" },
    @{ Tag = "s11-refactor"; Test = "";                                    Expect = "PASS" },
    @{ Tag = "s11-red";      Test = "IssueRuleTest,OverdueApprovalTest";   Expect = "FAIL" },
    @{ Tag = "s11-green";    Test = "";                                    Expect = "PASS" },
    @{ Tag = "s12";          Test = "";                                    Expect = "PASS" },
    @{ Tag = "s13-red";      Test = "IssueRuleTest,ActiveIssueLimitTest";  Expect = "FAIL" },
    @{ Tag = "s13-unlocked"; Test = "ActiveIssueLimitTest";                Expect = "FAIL" },
    @{ Tag = "s13-green";    Test = "";                                    Expect = "PASS" },
    @{ Tag = "s13-green"; Log = "mutant-limit-boundary"; Test = "IssueRuleTest,ActiveIssueLimitTest"; Expect = "FAIL";
       MutateFile = $limitRuleFile;
       From = "return studentActiveIssues < MAX_ACTIVE_ISSUES_PER_STUDENT;";
       To = "return studentActiveIssues <= MAX_ACTIVE_ISSUES_PER_STUDENT;" },
    @{ Tag = "s13-green"; Log = "mutant-no-student-lock"; Test = "ActiveIssueLimitTest"; Expect = "FAIL";
       MutateFile = $issueUseCaseFile;
       From = "            issueRepository.lockIssuesOfStudent(issueCommand.studentId());";
       To = "            // mutant: student lock removed" }
)

# With "powershell -File", "-Only s11,s12" arrives as one string: split it on the commas.
$Only = @($Only | ForEach-Object { $_ -split "," } | ForEach-Object { $_.Trim() } | Where-Object { $_ })
if ($Only.Count -gt 0) {
    $evidenceRuns = @($evidenceRuns | Where-Object {
        $runName = if ($_.Log) { $_.Log } else { $_.Tag }
        @($Only | Where-Object { $runName.StartsWith($_) }).Count -gt 0
    })
    if ($evidenceRuns.Count -eq 0) {
        Write-Host "No run matches -Only $($Only -join ',')" -ForegroundColor Red
        exit 1
    }
}

$utf8NoBom = New-Object System.Text.UTF8Encoding $false
Write-Host "The first run downloads the dependencies and can take several minutes."
$summaryLines = @()
foreach ($evidenceRun in $evidenceRuns) {
    git checkout -q $evidenceRun.Tag
    $runName = if ($evidenceRun.Log) { $evidenceRun.Log } else { $evidenceRun.Tag }
    $runLogFile = Join-Path $evidenceFolder ($runName + ".txt")

    if ($evidenceRun.MutateFile) {
        $mutatedPath = Join-Path $repoFolder $evidenceRun.MutateFile
        $sourceText = [IO.File]::ReadAllText($mutatedPath)
        if (-not $sourceText.Contains($evidenceRun.From)) {
            Write-Host "$runName : mutation text not found, skipped" -ForegroundColor Red
            continue
        }
        [IO.File]::WriteAllText($mutatedPath, $sourceText.Replace($evidenceRun.From, $evidenceRun.To), $utf8NoBom)
        "MUTATION in $($evidenceRun.MutateFile): '$($evidenceRun.From.Trim())' -> '$($evidenceRun.To.Trim())'" |
            Out-File -FilePath $runLogFile -Encoding utf8
    } elseif (Test-Path $runLogFile) {
        Remove-Item $runLogFile
    }

    $global:LASTEXITCODE = 99
    if ($evidenceRun.Test) {
        & $mavenCmd -B "-Dtest=$($evidenceRun.Test)" test 2>&1 | Out-File -FilePath $runLogFile -Encoding utf8 -Append
    } else {
        & $mavenCmd -B test 2>&1 | Out-File -FilePath $runLogFile -Encoding utf8 -Append
    }
    $runResult = if ($LASTEXITCODE -eq 0) { "PASS" } else { "FAIL" }

    if ($evidenceRun.MutateFile) {
        git checkout -q -- $evidenceRun.MutateFile
    }
    $summaryLine = "{0,-24} {1,-36} result={2} expected={3}" -f $runName, $evidenceRun.Test, $runResult, $evidenceRun.Expect
    Write-Host $summaryLine
    $summaryLines += $summaryLine
}
git checkout -q main

$summaryFile = Join-Path $evidenceFolder "summary.txt"
"--- run $(Get-Date -Format s)" | Add-Content $summaryFile
$summaryLines | Add-Content $summaryFile
Write-Host "Logs saved in $evidenceFolder"
