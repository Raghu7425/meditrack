<#
.SYNOPSIS
    Runs MediTrack (builds first if needed). Arguments are passed to the application.
.EXAMPLE
    .\scripts\run.ps1 --seed
    .\scripts\run.ps1 --loadData
#>
$root = Split-Path -Parent $PSScriptRoot
$out = Join-Path $root 'out'
if (-not (Test-Path (Join-Path $out 'com\airtribe\meditrack\Main.class'))) {
    & (Join-Path $PSScriptRoot 'build.ps1')
    if ($LASTEXITCODE -ne 0) { exit 1 }
}
if ($MyInvocation.ExpectingInput) {
    # Input was piped into this script (e.g. a demo script): forward it to the application.
    $input | & java -cp $out com.airtribe.meditrack.Main @args
} else {
    # Interactive use: java reads the console directly.
    & java -cp $out com.airtribe.meditrack.Main @args
}
exit $LASTEXITCODE
