param([string]$JavaHome = $env:JAVA_HOME)
$ErrorActionPreference = 'Stop'
if (!$JavaHome) { throw 'Supply -JavaHome or set JAVA_HOME.' }
$repoRoot = Split-Path $PSScriptRoot -Parent
$nativeSuffix = if ($IsWindows) { '.exe' } else { '' }
$checks = Join-Path $repoRoot ('build/checks/' + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $checks -Force | Out-Null
$base = Join-Path $repoRoot 'apps/arc-helper/java/local/arcvolume'
$files = @('YamahaClient.java','YamahaDiscovery.java','CecReceiverName.java') | ForEach-Object { Join-Path $base $_ }
$files += Join-Path $repoRoot 'tests/YamahaClientCheck.java'
& (Join-Path $JavaHome "bin/javac$nativeSuffix") --release 8 -d $checks @files
if ($LASTEXITCODE -ne 0) { throw 'Test compilation failed.' }
& (Join-Path $JavaHome "bin/java$nativeSuffix") -cp $checks local.arcvolume.YamahaClientCheck
if ($LASTEXITCODE -ne 0) { throw 'Tests failed.' }
