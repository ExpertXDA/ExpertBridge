param(
 [string[]]$Tasks=@(':core:test',':paper:build',':example:build',':fabric:build'),
 [string]$StageDir='C:\codex-work\expertbridge-build'
)
$ErrorActionPreference='Stop'
$bridgeRoot=Split-Path $PSScriptRoot -Parent
$bridgeBuild=[IO.Path]::GetFullPath($StageDir)
if ($bridgeBuild.TrimEnd('\').Equals($bridgeRoot,[StringComparison]::OrdinalIgnoreCase) -or
    $bridgeBuild.StartsWith($bridgeRoot+'\',[StringComparison]::OrdinalIgnoreCase)) {
 throw 'The staging directory must be outside the source tree'
}
New-Item -ItemType Directory -Force $bridgeBuild | Out-Null
& robocopy $bridgeRoot $bridgeBuild /E /XD build .gradle run evidence dist /NFL /NDL /NJH /NJS | Out-Null
if($LASTEXITCODE -ge 8){throw 'Source sync failed'}
$env:JAVA_HOME='C:\Program Files\Eclipse Adoptium\jdk-21.0.8.9-hotspot'
Push-Location $bridgeBuild
try { & .\gradlew.bat @Tasks --console=plain; $bridgeResult=$LASTEXITCODE } finally { Pop-Location }
foreach($bridgeModule in @('animation-example','visual-examples','status-example','ui-example','api','core','paper','example','fabric','neoforge','velocity','docs-example')){
 if(Test-Path "$bridgeBuild\$bridgeModule\build\libs"){New-Item -ItemType Directory -Force "$bridgeRoot\$bridgeModule\build\libs" | Out-Null;Copy-Item "$bridgeBuild\$bridgeModule\build\libs\*" "$bridgeRoot\$bridgeModule\build\libs" -Force}
 if(Test-Path "$bridgeBuild\$bridgeModule\build\test-results"){New-Item -ItemType Directory -Force "$bridgeRoot\evidence\tests\$bridgeModule" | Out-Null;Copy-Item "$bridgeBuild\$bridgeModule\build\test-results\*" "$bridgeRoot\evidence\tests\$bridgeModule" -Recurse -Force}
}
exit $bridgeResult


