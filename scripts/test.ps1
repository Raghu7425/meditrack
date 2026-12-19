<#
.SYNOPSIS
    Builds MediTrack, runs TestRunner, then tests the real CLI end-to-end in separate JVM processes.
.DESCRIPTION
    Stage 1: TestRunner - unit, integration, concurrency and in-process end-to-end tests.
    Stage 2: two real "java ... Main" processes fed with piped keyboard input:
             session 1 registers, books, completes, bills and pays, then exits (auto-save);
             session 2 restarts with --loadData and checks everything came back from disk.
    Exit code 0 means everything passed.
#>
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$out = Join-Path $root 'out'

& (Join-Path $PSScriptRoot 'build.ps1')
if ($LASTEXITCODE -ne 0) { exit 1 }

Write-Host "`n### Stage 1/2: TestRunner"
& java -cp $out com.airtribe.meditrack.test.TestRunner
if ($LASTEXITCODE -ne 0) { Write-Host "TestRunner FAILED"; exit 1 }

Write-Host "`n### Stage 2/2: CLI end-to-end (real JVM processes, piped input, restart with --loadData)"
$script:failures = 0
function Assert-Contains([string]$text, [string]$expected) {
    if ($text.Contains($expected)) { Write-Host "  [PASS] $expected" }
    else { Write-Host "  [FAIL] missing: $expected"; $script:failures++ }
}

$dataDir = Join-Path ([IO.Path]::GetTempPath()) ("meditrack-e2e-" + [guid]::NewGuid().ToString('N'))
$day = (Get-Date).AddDays(2).ToString('yyyy-MM-dd')
try {
    $session1 = @(
        '2', '1', 'Dr. Script Heart', '45', '9100000001', '', '2', '600', '12', '0',   # register doctor D001
        '1', '1', 'Script Patient', '36', '9100000002', '', 'Migraine', '0',          # register patient P001
        '3', '1', 'P001', 'D001', "$day 11:00", 'Headache review',                     # book A001
        '8', 'A001', 'y', '0',                                                         # complete + bill B001
        '4', '2', 'B001', 'CASH', '0',                                                 # pay
        '0')                                                                           # save & exit
    $out1 = ($session1 | & java -cp $out com.airtribe.meditrack.Main --dataDir $dataDir) -join "`n"
    if ($LASTEXITCODE -ne 0) { Write-Host "  [FAIL] session 1 exit code $LASTEXITCODE"; $script:failures++ }
    Assert-Contains $out1 'Doctor registered successfully: D001 - Dr. Script Heart (Cardiology)'
    Assert-Contains $out1 'Patient registered successfully: P001 - Script Patient'
    Assert-Contains $out1 "Appointment booked successfully: A001 on $day 11:00 with Dr. Script Heart"
    Assert-Contains $out1 'INVOICE B001'
    Assert-Contains $out1 'Payment of INR 630.00 received for bill B001 via CASH.'
    Assert-Contains $out1 'Data saved to'
    foreach ($f in 'patients.csv', 'doctors.csv', 'appointments.csv', 'bills.csv') {
        if (Test-Path (Join-Path $dataDir $f)) { Write-Host "  [PASS] $f written" }
        else { Write-Host "  [FAIL] $f missing"; $script:failures++ }
    }

    $session2 = @('3', '2', '0', '4', '5', '0', '6', '0')
    $out2 = ($session2 | & java -cp $out com.airtribe.meditrack.Main --loadData --dataDir $dataDir) -join "`n"
    if ($LASTEXITCODE -ne 0) { Write-Host "  [FAIL] session 2 exit code $LASTEXITCODE"; $script:failures++ }
    Assert-Contains $out2 'Loaded 1 patient(s), 1 doctor(s), 1 appointment(s), 1 bill(s)'
    Assert-Contains $out2 'COMPLETED | Headache review'
    Assert-Contains $out2 'PAID'
    Assert-Contains $out2 'Revenue collected   : INR 630.00'

    $help = (& java -cp $out com.airtribe.meditrack.Main --help) -join "`n"
    Assert-Contains $help 'Usage: java -cp out com.airtribe.meditrack.Main [options]'

    $ErrorActionPreference = 'Continue'
    & java -cp $out com.airtribe.meditrack.Main --bogus 2>&1 | Out-Null
    $badExit = $LASTEXITCODE
    $ErrorActionPreference = 'Stop'
    if ($badExit -eq 2) { Write-Host "  [PASS] unknown option exits with code 2" }
    else { Write-Host "  [FAIL] unknown option exit code was $badExit"; $script:failures++ }
}
finally {
    Remove-Item -Recurse -Force $dataDir -ErrorAction SilentlyContinue
}

if ($script:failures -gt 0) { Write-Host "`nCLI END-TO-END: $($script:failures) FAILURE(S)"; exit 1 }
Write-Host "`nCLI END-TO-END: ALL CHECKS PASSED"
exit 0
