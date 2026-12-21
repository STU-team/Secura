#!/usr/bin/env bash
# 下载语音唤醒依赖：sherpa-onnx 运行时、中文关键词模型与多方言离线识别模型
# 用法：bash scripts/download-models.sh
# 国内直连 GitHub 很慢时用镜像：PROXY=https://gh-proxy.com/ bash scripts/download-models.sh
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
CACHE="$ROOT/.cache/models"
PROXY="${PROXY:-}"
mkdir -p "$CACHE"

AAR_URL="https://github.com/k2-fsa/sherpa-onnx/releases/download/v1.12.18/sherpa-onnx-1.12.18.aar"
AAR_SHA="8f39642456f14ee471fed5e158d68e684dc68683da543e52e3a55c698b479a92"
KWS_URL="https://github.com/k2-fsa/sherpa-onnx/releases/download/kws-models/sherpa-onnx-kws-zipformer-zh-en-3M-2025-12-20.tar.bz2"
KWS_SHA="68447f4fbc67e70eee3a93961f36e81e98f47aef73ce7e7ca00885c6cd3616a6"
ASR_URL="https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17.tar.bz2"
ASR_SHA="7d1efa2138a65b0b488df37f8b89e3d91a60676e416f515b952358d83dfd347e"

fetch() {
  local name="$1" url="$2" sha="$3"
  local target="$CACHE/$name"
  if [ -f "$target" ] && [ "$(shasum -a 256 "$target" | cut -d' ' -f1)" = "$sha" ]; then
    echo "已存在且校验通过：$name"
    return
  fi
  echo "下载 ${PROXY}${url}"
  curl -L --retry 5 --retry-delay 3 -o "$target" "${PROXY}${url}"
  if [ "$(shasum -a 256 "$target" | cut -d' ' -f1)" != "$sha" ]; then
    echo "SHA256 不匹配：$name" >&2
    exit 1
  fi
}

fetch "sherpa-onnx.aar" "$AAR_URL" "$AAR_SHA"
fetch "kws-zh-en.tar.bz2" "$KWS_URL" "$KWS_SHA"
fetch "sensevoice-int8.tar.bz2" "$ASR_URL" "$ASR_SHA"

mkdir -p "$ROOT/app/libs"
cp "$CACHE/sherpa-onnx.aar" "$ROOT/app/libs/sherpa-onnx.aar"

rm -rf "$CACHE/kws" && mkdir -p "$CACHE/kws"
tar -xjf "$CACHE/kws-zh-en.tar.bz2" -C "$CACHE/kws"
MODEL="$CACHE/kws/sherpa-onnx-kws-zipformer-zh-en-3M-2025-12-20"
ASSETS="$ROOT/app/src/main/assets/kws"
mkdir -p "$ASSETS"
cp "$MODEL/encoder-epoch-13-avg-2-chunk-16-left-64.int8.onnx" "$ASSETS/encoder.int8.onnx"
cp "$MODEL/decoder-epoch-13-avg-2-chunk-16-left-64.onnx" "$ASSETS/decoder.onnx"
cp "$MODEL/joiner-epoch-13-avg-2-chunk-16-left-64.int8.onnx" "$ASSETS/joiner.int8.onnx"
cp "$MODEL/tokens.txt" "$ASSETS/tokens.txt"

rm -rf "$CACHE/asr" && mkdir -p "$CACHE/asr"
tar -xjf "$CACHE/sensevoice-int8.tar.bz2" -C "$CACHE/asr"
ASR_MODEL="$CACHE/asr/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17"
ASR_ASSETS="$ROOT/app/src/main/assets/asr"
mkdir -p "$ASR_ASSETS"
cp "$ASR_MODEL/model.int8.onnx" "$ASR_ASSETS/model.int8.onnx"
cp "$ASR_MODEL/tokens.txt" "$ASR_ASSETS/tokens.txt"
cp "$ASR_MODEL/LICENSE" "$ASR_ASSETS/LICENSE"

echo "完成：AAR 已放 app/libs，模型已放 app/src/main/assets/kws 与 app/src/main/assets/asr"
