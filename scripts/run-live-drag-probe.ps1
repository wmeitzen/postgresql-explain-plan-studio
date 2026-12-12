#Requires -Version 5.1
$ErrorActionPreference = "Stop"
$RepoRoot = Resolve-Path (Join-Path $PSScriptRoot "..")
Set-Location $RepoRoot
& .\mvnw.cmd -q -DskipTests test-compile
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
$jar = Get-ChildItem target\postgresql-explain-plan-studio-*.jar |
	Where-Object { $_.Name -notmatch 'sources|javadoc|shaded' } |
	Sort-Object LastWriteTime -Descending |
	Select-Object -First 1
if (-not $jar) {
	Write-Error "No jar"
	exit 1
}
$RunDir = Join-Path $RepoRoot "target\run"
$RunJar = Join-Path $RunDir "peps-dev.jar"
if (-not (Test-Path -LiteralPath $RunDir)) {
	New-Item -ItemType Directory -Path $RunDir | Out-Null
}
Copy-Item -LiteralPath $jar.FullName -Destination $RunJar -Force
Write-Host "Using $RunJar (copy of $($jar.Name))"
Write-Host "Exact plan: all_cellline_view (copy 2) (json)"
& java -cp "$RunJar;target\test-classes" com.williammeitzen.peps.gui.LiveDragBarProbe
exit $LASTEXITCODE
