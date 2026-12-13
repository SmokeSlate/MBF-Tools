param([Parameter(Mandatory = $true)][string]$AgentPath)
$ErrorActionPreference = 'Stop'
$source = Get-Item -LiteralPath $AgentPath
$root = Split-Path -Parent $PSScriptRoot
$code = Get-Content -Raw -LiteralPath (Join-Path $root 'app/src/main/java/org/sm0ke/mbftools/QuestAgent.kt')
if ($code -notmatch 'const val AGENT_SHA256 = "([0-9a-f]{64})"') {
    throw "Missing agent pin."
}
$pin = $Matches[1]
if ($source.Length -ne 14813272 -or (Get-FileHash -LiteralPath $source.FullName -Algorithm SHA256).Hash -ne $pin) {
    throw "Agent differs from the verified Quest build. See web/README.md."
}
$folder = Join-Path $root 'app/local-agent'
$null = New-Item -ItemType Directory -Path $folder -Force
$target = Join-Path $folder 'mbf-agent'
if ($source.FullName -ne $target) {
    Copy-Item -LiteralPath $source.FullName -Destination $target -Force
}
if ((Get-FileHash -LiteralPath $target -Algorithm SHA256).Hash -ne $pin) {
    throw "Agent staging failed."
}
Write-Output "Verified Android asset $target"
