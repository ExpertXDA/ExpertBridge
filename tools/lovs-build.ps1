param([switch]$Forge, [switch]$Online)
$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot -Parent
if ($root -ne 'C:\Users\kiril\codex-work\lovs-port-20261111\ExpertBridge') { throw 'This verifier is restricted to the isolated Lovs workspace' }
$env:JAVA_HOME='C:\Program Files\Eclipse Adoptium\jdk-21.0.8.9-hotspot'
$lockFile=Join-Path $root '.lovs-build.lock'
$lock=$null
try {
 $lock=[IO.File]::Open($lockFile,[IO.FileMode]::OpenOrCreate,[IO.FileAccess]::ReadWrite,[IO.FileShare]::None)
 $dir=if($Forge){Join-Path $root 'forge'}else{$root}
 $tasks=if($Forge){@('build','-g',(Join-Path $root '.gradle-forge-isolated'))}else{@(':api:test',':core:test',':paper:build',':example:build',':fabric:build',':neoforge:build')}
 if(-not $Online){$tasks+='--offline'}
 $tasks+=@('--console=plain','--stacktrace')
 Push-Location $dir
 try { & .\gradlew.bat @tasks; $result=$LASTEXITCODE } finally { Pop-Location }
 if($result -ne 0){throw "Gradle failed with exit code $result"}
} finally {if($lock){$lock.Dispose()}}
