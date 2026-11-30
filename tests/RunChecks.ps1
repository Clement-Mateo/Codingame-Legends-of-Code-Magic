$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
& (Join-Path $root 'build-codingame.ps1') -Check

$temp = (Resolve-Path -LiteralPath ([IO.Path]::GetTempPath())).Path
$classes = Join-Path $temp ('locm-tests-' + [guid]::NewGuid())
New-Item -ItemType Directory -Path $classes | Out-Null
$classes = (Resolve-Path -LiteralPath $classes).Path
try {
    $sources = @(Get-ChildItem -LiteralPath (Join-Path $root 'src') -Filter '*.java' -File -Recurse |
        ForEach-Object FullName)
    javac -encoding UTF-8 -d $classes $sources (Join-Path $PSScriptRoot 'RegressionChecks.java')
    if ($LASTEXITCODE -ne 0) { throw 'Compilation des régressions échouée.' }
    java -cp $classes RegressionChecks
    if ($LASTEXITCODE -ne 0) { throw 'Une régression a échoué.' }
    javac -encoding UTF-8 -d $classes (Join-Path $root 'codingame/Player.java')
    if ($LASTEXITCODE -ne 0) { throw 'Compilation de l’export CodinGame échouée.' }
} finally {
    if ((Split-Path -Parent $classes) -eq $temp -and (Split-Path -Leaf $classes) -like 'locm-tests-*') {
        Remove-Item -LiteralPath $classes -Recurse -Force
    }
}
