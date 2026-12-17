# 下载语音唤醒依赖：sherpa-onnx 运行时（AAR）与中文关键词模型
# 用法：powershell -ExecutionPolicy Bypass -File scripts\download-models.ps1
# 国内直连 GitHub 很慢时用镜像：-Proxy https://gh-proxy.com/

param(
    [string]$Proxy = ""
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$cache = Join-Path $root ".cache\models"
New-Item -ItemType Directory -Force -Path $cache | Out-Null

$aar = @{
    Name   = "sherpa-onnx.aar"
    Url    = "https://github.com/k2-fsa/sherpa-onnx/releases/download/v1.12.18/sherpa-onnx-1.12.18.aar"
    Sha256 = "8F39642456F14EE471FED5E158D68E684DC68683DA543E52E3A55C698B479A92"
}

$kws = @{
    Name   = "kws-zh-en.tar.bz2"
    Url    = "https://github.com/k2-fsa/sherpa-onnx/releases/download/kws-models/sherpa-onnx-kws-zipformer-zh-en-3M-2025-12-20.tar.bz2"
    Sha256 = "68447F4FBC67E70EEE3A93961F36E81E98F47AEF73CE7E7CA00885C6CD3616A6"
}

function Get-File($item) {
    $target = Join-Path $cache $item.Name
    if (Test-Path $target) {
        $hash = (Get-FileHash $target -Algorithm SHA256).Hash
        if ($hash -eq $item.Sha256) { Write-Host "已存在且校验通过：$($item.Name)"; return $target }
        Write-Host "校验不通过，重新下载：$($item.Name)"
        Remove-Item $target -Force
    }
    $url = if ($Proxy) { "$Proxy$($item.Url)" } else { $item.Url }
    Write-Host "下载 $url"
    curl.exe -L --retry 5 --retry-delay 3 -o $target $url
    $hash = (Get-FileHash $target -Algorithm SHA256).Hash
    if ($hash -ne $item.Sha256) { throw "SHA256 不匹配：$($item.Name) 实际 $hash" }
    return $target
}

$aarPath = Get-File $aar
$kwsPath = Get-File $kws

$libs = Join-Path $root "app\libs"
New-Item -ItemType Directory -Force -Path $libs | Out-Null
Copy-Item $aarPath (Join-Path $libs "sherpa-onnx.aar") -Force

$extract = Join-Path $cache "kws"
if (Test-Path $extract) { Remove-Item $extract -Recurse -Force }
New-Item -ItemType Directory -Force -Path $extract | Out-Null
tar -xjf $kwsPath -C $extract

$modelDir = Join-Path $extract "sherpa-onnx-kws-zipformer-zh-en-3M-2025-12-20"
$assets = Join-Path $root "app\src\main\assets\kws"
New-Item -ItemType Directory -Force -Path $assets | Out-Null
Copy-Item (Join-Path $modelDir "encoder-epoch-13-avg-2-chunk-16-left-64.int8.onnx") (Join-Path $assets "encoder.int8.onnx") -Force
Copy-Item (Join-Path $modelDir "decoder-epoch-13-avg-2-chunk-16-left-64.onnx") (Join-Path $assets "decoder.onnx") -Force
Copy-Item (Join-Path $modelDir "joiner-epoch-13-avg-2-chunk-16-left-64.int8.onnx") (Join-Path $assets "joiner.int8.onnx") -Force
Copy-Item (Join-Path $modelDir "tokens.txt") (Join-Path $assets "tokens.txt") -Force

Write-Host "完成：AAR 已放 app\libs，模型已放 app\src\main\assets\kws"
