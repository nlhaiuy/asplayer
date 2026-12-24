#!/usr/bin/env bash
# 字幕包解压核心源码：版本钉死 + sha256 校验，解到 cpp/third_party（不进仓库）。
# build.yml 与 baseline-profile.yml 共用本脚本——此前两处各写一份，
# baseline 那份漏了拉取步骤，生成 workflow 自字幕包集成后一直跑不通。
# 升级时改版本号与哈希，跑一遍 CI 验证即可；不做自动维护（native 钉版手动升级）。
set -euxo pipefail
mkdir -p app/src/main/cpp/third_party .ci-cache/native-src
fetch() {
  url="$1"; sha="$2"; dir="$3"; file=".ci-cache/native-src/$dir.tar.gz"
  if [ -f "$file" ] && ! echo "$sha  $file" | sha256sum -c -; then
    echo "缓存的 $file 哈希不符，删掉重下"
    rm -f "$file"
  fi
  if [ ! -f "$file" ]; then
    curl -fsSL --retry 3 -o "$file" "$url"
  fi
  # 缓存命中也必须校验，缓存不能掩盖哈希校验（审计 60）
  echo "$sha  $file" | sha256sum -c -
  mkdir -p "app/src/main/cpp/third_party/$dir"
  tar xzf "$file" -C "app/src/main/cpp/third_party/$dir" --strip-components=1
}
fetch https://www.libarchive.org/downloads/libarchive-3.8.11.tar.gz \
  900fe9fc7237c2b04f090f3c3648de8fe597525771f5035016537ce2d667d12b libarchive
fetch https://github.com/tukaani-project/xz/releases/download/v5.8.5/xz-5.8.5.tar.gz \
  7393bd41ebac79c9817547f27b599a55db5574978f5902453f5a9e6665fec789 xz
fetch https://sourceware.org/pub/bzip2/bzip2-1.0.8.tar.gz \
  ab5a03176ee106d3f0fa90e381da478ddae405918153cca248e682cd0c4a2269 bzip2
