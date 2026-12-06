param(
    [Parameter(Mandatory = $true)][string]$GoExecutable,
    [Parameter(Mandatory = $true)][string]$SourceArchive,
    [Parameter(Mandatory = $true)][string]$OutputDirectory,
    [Parameter(Mandatory = $true)][string]$CertificateBundle
)
$ErrorActionPreference = 'Stop'
$GoExecutable = (Resolve-Path -LiteralPath $GoExecutable).Path
$SourceArchive = (Resolve-Path -LiteralPath $SourceArchive).Path
$CertificateBundle = (Resolve-Path -LiteralPath $CertificateBundle).Path
$release = 'RELEASE.2025-10-15T17-29-55Z'
$commit = '9e49d5e7a648f00e26f2246f4dc28e6b07f8c84a'
$expectedHash = 'BE6D0BD3696C3A13A35F02D3A0280B64319C67918B4501C5C3D87F96D000085C'
if ((Get-FileHash -LiteralPath $SourceArchive -Algorithm SHA256).Hash -ne $expectedHash) {
    throw 'Source archive checksum mismatch. Use the codeload archive for the pinned release.'
}
$goVersion = & $GoExecutable version
if ($LASTEXITCODE -ne 0 -or $goVersion -notmatch 'go1\.24\.8 ') {
    throw 'Use the Go 1.24.8 toolchain required by the pinned source.'
}
New-Item -ItemType Directory -Path $OutputDirectory -Force | Out-Null
$output = (Resolve-Path -LiteralPath $OutputDirectory).Path
& tar -xzf $SourceArchive -C $output
if ($LASTEXITCODE -ne 0) { throw 'Cannot extract source archive.' }
$names = 'CGO_ENABLED', 'GOOS', 'GOARCH', 'GOTOOLCHAIN', 'GOMAXPROCS'
$previous = @{}
foreach ($name in $names) { $previous[$name] = [Environment]::GetEnvironmentVariable($name, 'Process') }
Push-Location (Join-Path $output "minio-$release")
try {
    $env:CGO_ENABLED = '0'
    $env:GOOS = 'linux'
    $env:GOARCH = 'amd64'
    $env:GOTOOLCHAIN = 'local'
    $env:GOMAXPROCS = '4'
    $flags = "-s -w -X github.com/minio/minio/cmd.Version=2025-10-15T17:29:55Z -X github.com/minio/minio/cmd.ReleaseTag=$release -X github.com/minio/minio/cmd.CommitID=$commit -X github.com/minio/minio/cmd.ShortCommitID=$($commit.Substring(0, 12)) -X github.com/minio/minio/cmd.CopyrightYear=2025"
    & $GoExecutable build -tags kqueue -trimpath -ldflags $flags -o (Join-Path $output 'minio') .
    if ($LASTEXITCODE -ne 0) { throw 'MinIO source build failed.' }
    Copy-Item -LiteralPath 'LICENSE' -Destination (Join-Path $output 'LICENSE')
    Copy-Item -LiteralPath $CertificateBundle -Destination (Join-Path $output 'ca-certificates.crt')
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'Dockerfile.runtime') -Destination (Join-Path $output 'Dockerfile')
    Get-FileHash -LiteralPath (Join-Path $output 'minio') -Algorithm SHA256
}
finally {
    Pop-Location
    foreach ($name in $names) { [Environment]::SetEnvironmentVariable($name, $previous[$name], 'Process') }
}
