<#
Loads KEY=VALUE lines from the repository's .env (ignored by git) into the current
PowerShell process, so check.ps1 and the evaluation scripts started from the same
command can read them. If .env sets JAVA_HOME, its bin goes first on PATH.
Only variable names are printed, never values.

Usage (dot-source it in the same command as the check):
  . .\scripts\load-env.ps1; powershell -ExecutionPolicy Bypass -File scripts\check.ps1 -PostgresIt
#>
$envFile = Join-Path (Split-Path -Parent $PSScriptRoot) '.env'
if (-not (Test-Path -LiteralPath $envFile)) {
    Write-Host "load-env: $envFile not found, nothing loaded"
    return
}
$loaded = @()
foreach ($line in Get-Content -LiteralPath $envFile -Encoding UTF8) {
    $text = $line.Trim()
    if ($text -eq '' -or $text.StartsWith('#')) { continue }
    $eq = $text.IndexOf('=')
    if ($eq -lt 1) { continue }
    $name = $text.Substring(0, $eq).Trim()
    $value = $text.Substring($eq + 1).Trim()
    if ($value -eq '') { continue }
    [Environment]::SetEnvironmentVariable($name, $value, 'Process')
    $loaded += $name
}
if ($env:JAVA_HOME -and (Test-Path -LiteralPath (Join-Path $env:JAVA_HOME 'bin\java.exe'))) {
    $env:PATH = (Join-Path $env:JAVA_HOME 'bin') + ';' + $env:PATH
}
Write-Host ("load-env: loaded " + ($loaded -join ', '))
