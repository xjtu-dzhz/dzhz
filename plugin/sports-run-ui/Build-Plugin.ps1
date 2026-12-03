param(
    [string]$KeyFile = (Join-Path $PSScriptRoot 'signing/private-key.pk8'),
    [string]$OutputZip = (Join-Path $PSScriptRoot 'build/sports-run-ui.zip'),
    [switch]$GenerateKey
)
$ErrorActionPreference = 'Stop'
$KeyFile = [System.IO.Path]::GetFullPath($KeyFile, (Get-Location).Path)
$OutputZip = [System.IO.Path]::GetFullPath($OutputZip, (Get-Location).Path)
$key = [System.Security.Cryptography.ECDsa]::Create([System.Security.Cryptography.ECCurve+NamedCurves]::nistP256)
try {
    if ($GenerateKey) {
        if (Test-Path -LiteralPath $KeyFile) { throw 'Key already exists; reuse it for updates.' }
        $null = New-Item -ItemType Directory -Force -Path (Split-Path -Parent $KeyFile)
        [System.IO.File]::WriteAllBytes($KeyFile, $key.ExportPkcs8PrivateKey())
    } else {
        if (!(Test-Path -LiteralPath $KeyFile)) { throw 'Key missing. Use -GenerateKey for the first build only.' }
        $consumed = 0
        $key.ImportPkcs8PrivateKey([System.IO.File]::ReadAllBytes($KeyFile), [ref]$consumed)
    }
    $scriptPath = Join-Path $PSScriptRoot 'sports-run-ui.js'
    $scriptBytes = [System.IO.File]::ReadAllBytes($scriptPath)
    $licensePath = Join-Path $PSScriptRoot 'LICENSE'
    if (!(Test-Path -LiteralPath $licensePath)) {
        $licensePath = Join-Path $PSScriptRoot '../../LICENSE'
    }
    $payloads = [ordered]@{
        'sports-run-ui.js' = $scriptBytes
        'NOTICE.md' = [System.IO.File]::ReadAllBytes((Join-Path $PSScriptRoot 'NOTICE.md'))
        'LICENSE' = [System.IO.File]::ReadAllBytes($licensePath)
    }
    $manifest = [ordered]@{
        manifestVersion = 1
        id = 'top.dzhz.plugin.sports_run_ui'
        name = '乐跑界面优化'
        summary = '可选的学校实时乐跑快速进入、界面、提示和地图交互优化'
        version = '1.1.3'
        versionCode = 5
        minAppVersionCode = 103
        author = @{ name = '校园体育贡献者' }
        type = 'web-ui'
        webUi = @{ target = 'sports-run'; script = 'sports-run-ui.js' }
        files = @(foreach ($path in $payloads.Keys) {
            @{
                path = $path
                sha256 = [Convert]::ToHexString([System.Security.Cryptography.SHA256]::HashData($payloads[$path])).ToLowerInvariant()
                size = $payloads[$path].Length
            }
        })
        pubkey = [Convert]::ToBase64String($key.ExportSubjectPublicKeyInfo())
    }
    $manifestBytes = [Text.Encoding]::UTF8.GetBytes(($manifest | ConvertTo-Json -Depth 8))
    $signature = $key.SignData(
        $manifestBytes,
        [System.Security.Cryptography.HashAlgorithmName]::SHA256,
        [System.Security.Cryptography.DSASignatureFormat]::Rfc3279DerSequence
    )
    $null = New-Item -ItemType Directory -Force -Path (Split-Path -Parent $OutputZip)
    $zip = [System.IO.Compression.ZipArchive]::new(
        [System.IO.File]::Open($OutputZip, [System.IO.FileMode]::Create),
        [System.IO.Compression.ZipArchiveMode]::Create
    )
    try {
        $entries = [ordered]@{
            'dzhz.plugin.json' = $manifestBytes
            'dzhz.plugin.sig' = [Text.Encoding]::UTF8.GetBytes([Convert]::ToBase64String($signature))
        }
        foreach ($path in $payloads.Keys) { $entries[$path] = $payloads[$path] }
        foreach ($name in $entries.Keys) {
            $stream = $zip.CreateEntry($name).Open()
            try { $stream.Write($entries[$name], 0, $entries[$name].Length) }
            finally { $stream.Dispose() }
        }
    } finally { $zip.Dispose() }
    Write-Output "Built: $OutputZip"
    Write-Output "SHA256: $((Get-FileHash -LiteralPath $OutputZip -Algorithm SHA256).Hash.ToLowerInvariant())"
} finally { $key.Dispose() }
