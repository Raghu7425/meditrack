<#
.SYNOPSIS
    Generates the JavaDoc HTML into docs\javadoc (open docs\javadoc\index.html).
.DESCRIPTION
    Looks for javadoc on PATH, then in %JAVA_HOME%\bin, then in the newest JDK under
    C:\Program Files\Java (Oracle's installer only puts java/javac on PATH).
#>
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$target = Join-Path $root 'docs\javadoc'

$javadoc = (Get-Command javadoc -ErrorAction SilentlyContinue).Source
if (-not $javadoc -and $env:JAVA_HOME -and (Test-Path (Join-Path $env:JAVA_HOME 'bin\javadoc.exe'))) {
    $javadoc = Join-Path $env:JAVA_HOME 'bin\javadoc.exe'
}
if (-not $javadoc) {
    $javadoc = Get-ChildItem 'C:\Program Files\Java\*\bin\javadoc.exe' -ErrorAction SilentlyContinue |
        Sort-Object FullName -Descending | Select-Object -First 1 -ExpandProperty FullName
}
if (-not $javadoc) { Write-Error 'javadoc not found: install a JDK (not only a JRE) or set JAVA_HOME'; exit 1 }

if (Test-Path $target) { Remove-Item -Recurse -Force $target }
& $javadoc -d $target -sourcepath (Join-Path $root 'src\main\java') -subpackages com.airtribe.meditrack `
    --release 17 -encoding UTF-8 -docencoding UTF-8 -charset UTF-8 -Xdoclint:all,-missing -quiet `
    -windowtitle 'MediTrack API' -doctitle 'MediTrack 1.0.0 - Clinic &amp; Appointment Management API'
if ($LASTEXITCODE -ne 0) { Write-Error "javadoc failed"; exit 1 }
Write-Host "JavaDoc written to $target\index.html"
