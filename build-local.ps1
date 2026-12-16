# Author: dishanhai
& {
    $ErrorActionPreference = 'Stop'
    $jdkHome = Join-Path ${env:ProgramFiles} 'Java\jdk-21.0.11'
    if (-not (Test-Path -LiteralPath (Join-Path $jdkHome 'bin\java.exe'))) {
        throw "JDK 21 not found: $jdkHome"
    }
    $env:JAVA_HOME = $jdkHome
    $env:TEMP = 'C:\jtmp'
    $env:TMP = 'C:\jtmp'
    $gradle = Join-Path $PSScriptRoot 'gradle-install\gradle-8.8\bin\gradle.bat'
    Push-Location $PSScriptRoot
    try {
        $statusScript = Join-Path $PSScriptRoot 'build-status.ps1'
        & $statusScript -Kind TEST -Message 'Running Forge build checks.'
        & $gradle build --offline --no-daemon
        $buildExit = $LASTEXITCODE
        if ($buildExit -ne 0) {
            & $statusScript -Kind FAIL -Message "Forge build exited with code $buildExit."
            exit $buildExit
        }
        & $statusScript -Kind OK -Message 'Forge build completed.'
    } finally { Pop-Location }
}
