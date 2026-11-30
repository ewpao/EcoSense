$ErrorActionPreference = 'Stop'
$project = Split-Path -Parent $PSScriptRoot
$destination = Join-Path $project '.local/offline-ai'
New-Item -ItemType Directory -Force -Path $destination | Out-Null

function Get-VerifiedAsset([string]$Name, [string]$Url, [string]$Sha256 = '') {
    $file = Join-Path $destination $Name
    if ((Test-Path -LiteralPath $file) -and
        (!$Sha256 -or (Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash -ieq $Sha256)) {
        return $file
    }
    $partial = "$file.partial"
    & curl.exe --fail --location --retry 2 --max-time 900 --silent --show-error --output $partial $Url
    if ($LASTEXITCODE -ne 0) { throw "Download failed for $Name" }
    if ($Sha256 -and (Get-FileHash -LiteralPath $partial -Algorithm SHA256).Hash -ine $Sha256) {
        throw "Checksum mismatch for $Name"
    }
    Move-Item -LiteralPath $partial -Destination $file -Force
    return $file
}

$modelRepo = 'https://huggingface.co/taobao-mnn/MNN-Pocket-0.3B-GGUF/resolve/791b7e92fa790a5ca5bbd7604feb1ce1d2429d14'
$modelName = 'MNN-Pocket-0.3B-Instruct-Q4_1.gguf'
$null = Get-VerifiedAsset $modelName "$modelRepo/$modelName" 'a281c127e388b16537fd3f5d31ab32d3f87739e6dc514ac1093c80d9eac8d097'
$null = Get-VerifiedAsset 'mnn-pocket-LICENSE.txt' "$modelRepo/LICENSE.txt"
$source = Get-VerifiedAsset 'llama.cpp-b12800.tar.gz' 'https://codeload.github.com/ggml-org/llama.cpp/tar.gz/refs/tags/b12800' '8fcf468223fd7137886cdc2775ec3187e2c85f5279c9dedc14fc41f8a0acbfe3'

if (!(Test-Path -LiteralPath (Join-Path $destination 'llama.cpp-b12800/include/llama.h'))) {
    & tar.exe -xzf $source -C $destination
    if ($LASTEXITCODE -ne 0) { throw 'Could not unpack the llama.cpp source' }
}
Write-Output 'EcoSense offline AI inputs are ready.'
