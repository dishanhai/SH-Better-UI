# Author: dishanhai
[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidateSet('OK', 'FAIL', 'TEST')][string] $Kind,
    [Parameter(Mandatory)][string] $Message
)

$line = "[$Kind] $Message"
if ([Console]::IsOutputRedirected -or (Test-Path Env:NO_COLOR) -or $env:CI) {
    Write-Host $line
} else {
    $colors = @{ OK = 'Green'; FAIL = 'Red'; TEST = 'Cyan' }
    Write-Host $line -ForegroundColor $colors[$Kind]
}
