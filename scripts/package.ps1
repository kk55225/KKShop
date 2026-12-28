# PowerShell 7. Run after the frontend build, Maven verify and browser checks.
param([Parameter(Mandatory)][string]$Destination)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$destinationPath = [IO.Path]::GetFullPath($Destination, (Get-Location).Path)
Push-Location $root
try {
    $dirty = git status --porcelain
    if ($LASTEXITCODE -or $dirty) { throw 'Package a committed, clean checkout.' }
    $version = ([xml](Get-Content -Raw pom.xml)).project.version
    $base = "KKShop-$version"
    $bundle = Join-Path $destinationPath $base
    $source = "$bundle-source.zip"
    $windows = "$bundle-Windows.zip"
    $checksums = "$bundle-SHA256SUMS.txt"
    foreach ($file in $bundle, $source, $windows, $checksums) {
        if (Test-Path -LiteralPath $file) { throw "Output exists: $file" }
    }
    $jar = [IO.Compression.ZipFile]::OpenRead((Resolve-Path 'target/kkshop.jar').Path)
    try {
        $reader = [IO.StreamReader]::new($jar.GetEntry('META-INF/MANIFEST.MF').Open())
        try {
            if ($reader.ReadToEnd() -notmatch "(?m)^Implementation-Version: $([regex]::Escape($version))\r?$") {
                throw 'Build version differs from pom.xml.'
            }
        } finally { $reader.Dispose() }
        if (!$jar.GetEntry('BOOT-INF/classes/static/index.html')) { throw 'Missing frontend.' }
    } finally { $jar.Dispose() }
    New-Item -ItemType Directory -Path $bundle | Out-Null
    git archive --format=zip --prefix=KKShop/ -o $source HEAD
    if ($LASTEXITCODE) { throw 'Source archive failed.' }
    Copy-Item -LiteralPath target/kkshop.jar -Destination (Join-Path $bundle 'KKShop.jar')
    Copy-Item -LiteralPath scripts/KKShop-start.cmd, LICENSE, THIRD_PARTY.md, SECURITY.md, CHANGELOG.md, scripts/START.txt -Destination $bundle
    Copy-Item -LiteralPath src/main/resources/static/THIRD-PARTY.md -Destination (Join-Path $bundle 'web-licenses.md')
    Compress-Archive -LiteralPath $bundle -DestinationPath $windows -CompressionLevel NoCompression
    $hashes = foreach ($file in $source, $windows, (Join-Path $bundle 'KKShop.jar')) {
        $sha = (Get-FileHash -Algorithm SHA256 -LiteralPath $file).Hash.ToLowerInvariant()
        $relative = [IO.Path]::GetRelativePath($destinationPath, $file).Replace('\', '/')
        "$sha  $relative"
    }
    Set-Content -LiteralPath $checksums -Value $hashes -Encoding ascii
    $hashes
} finally {
    Pop-Location
}
