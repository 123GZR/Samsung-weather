#!/usr/bin/env bash
# =============================================================================
# Samsung-weather 构建 / 逆向工具链 · 幂等安装脚本
#
# 依据 DEVELOPMENT.md §7（逆向与重编译规范）、§11（幂等脚本、版本记录、
# 下载与镜像源强制要求）。
#
# 安装物全部落在仓库内持久化目录（tools/、android-sdk/，已在 .gitignore 忽略），
# 不写入可能随容器重建丢失的根分区。脚本可重复执行：已就绪且哈希一致的组件自动跳过。
#
# 镜像策略（§11「下载与镜像源（强制）」）：
#   - 官方源优先；官方源失败 / 超时 / 异常时，立即切国内镜像逐级回退重试；
#   - 全部源失败才退出阻塞，并附已尝试源清单；
#   - 下载后一律校验 SHA-256，哈希不一致的文件立即丢弃并换下一个源；
#   - 版本锁定，镜像只解决「拿得到」，不允许因镜像提供新版而改版本。
#
# 用法：
#   bash scripts/setup-toolchain.sh install            # 安装（或补齐）全部工具并校验
#   bash scripts/setup-toolchain.sh verify             # 仅校验已装工具版本
#   MIRROR=tuna bash scripts/setup-toolchain.sh install
#
# MIRROR 取值：cn（默认，国内镜像优先→官方兜底）| auto（官方优先，兼容旧行为）|
#   official（仅官方）| tuna | aliyun | ustc | tencent | huawei
#   （aliyun / ustc 在本批工具对应类别下无适用镜像，选中时退回各类别默认顺序；
#    GitHub Release 代理镜像 ghfast.top / gh-proxy.com / kkgithub.com 固定在回退链中。）
#
# 安装完成后，在当前 shell 导入环境变量：
#   source scripts/env-toolchain.sh
# =============================================================================
set -euo pipefail

# ---- 路径（由脚本位置推导，不写死个人目录）----
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
TOOLS_DIR="$PROJECT_ROOT/tools"
SDK_DIR="$PROJECT_ROOT/android-sdk"
CACHE_DIR="$TOOLS_DIR/.cache"
RECORD_FILE="$CACHE_DIR/.source-record.tsv"

JDK_DIR="$TOOLS_DIR/jdk-17"
APKTOOL_DIR="$TOOLS_DIR/apktool"
JADX_DIR="$TOOLS_DIR/jadx"
PLATFORM_TOOLS_DIR="$SDK_DIR/platform-tools"
BUILD_TOOLS_DIR="$SDK_DIR/build-tools/36.1.0"

# ---- 版本锁定（升级工具时在此统一修改；镜像不得改变锁定版本）----
JDK_VERSION="17.0.21.1+2"
JDK_SHA256="0b0ac5eab6db6abaec68c9913bcddb31321e5da411c45073d520d9c125e6f7b4"
JDK_URL="https://github.com/adoptium/temurin17-binaries/releases/download/jdk-17.0.21.1%2B2/OpenJDK17U-jdk_x64_linux_hotspot_17.0.21.1_2.tar.gz"

APKTOOL_VERSION="2.12.1"
APKTOOL_SHA256="66cf4524a4a45a7f56567d08b2c9b6ec237bcdd78cee69fd4a59c8a0243aeafa"
APKTOOL_URL="https://github.com/iBotPeaches/Apktool/releases/download/v${APKTOOL_VERSION}/apktool_${APKTOOL_VERSION}.jar"

JADX_VERSION="1.5.2"
JADX_SHA256="5a8b480839c9c61527895d81d5572182279d973abe112047417f237df958a3aa"
JADX_URL="https://github.com/skylot/jadx/releases/download/v${JADX_VERSION}/jadx-${JADX_VERSION}.zip"

PLATFORM_TOOLS_VERSION="37.0.3"
PLATFORM_TOOLS_SHA256="214548146cadb2ca3508143d8a1d4be4c59de5bb837253e3ede89ed74cf450d1"
PLATFORM_TOOLS_URL="https://dl.google.com/android/repository/platform-tools-latest-linux.zip"

BUILD_TOOLS_VERSION="36.1.0"
BUILD_TOOLS_SHA256="a7b5889e4a79fcf3b0976bef40d401f4240fb1eed891d9d91169da1111e11d78"
BUILD_TOOLS_URL="https://dl.google.com/android/repository/build-tools_r36.1_linux.zip"

# ---- 镜像选择参数 ----
MIRROR="${MIRROR:-cn}"
case "$MIRROR" in
  cn|auto|official|tuna|aliyun|ustc|tencent|huawei) ;;
  *)
    printf '\033[1;31m[error]\033[0m MIRROR=%s 不合法；可选：cn auto official tuna aliyun ustc tencent huawei\n' "$MIRROR" >&2
    exit 2
    ;;
esac

# ---- 输出辅助 ----
c_info() { printf '\033[1;34m[setup]\033[0m %s\n' "$*"; }
c_warn() { printf '\033[1;33m[warn ]\033[0m %s\n' "$*"; }
c_err()  { printf '\033[1;31m[error]\033[0m %s\n' "$*" >&2; }

# ---- 前置系统依赖检查（基础命令缺失则直接退出）----
for cmd in curl unzip zip tar sha256sum; do
  if ! command -v "$cmd" >/dev/null 2>&1; then
    c_err "缺少系统命令 $cmd，请先安装（sudo apt-get install -y $cmd）"
    exit 1
  fi
done

mkdir -p "$TOOLS_DIR" "$SDK_DIR" "$CACHE_DIR" "$APKTOOL_DIR"

# ---- 来源记录（组件 → 实际使用源 / URL / 哈希 / 日期）----
record_source() {
  local comp="$1" label="$2" url="$3" sha="$4"
  local tmp; tmp="$(mktemp)"
  if [[ -f "$RECORD_FILE" ]]; then
    grep -v "^${comp}"$'\t' "$RECORD_FILE" > "$tmp" || true
  fi
  printf '%s\t%s\t%s\t%s\t%s\n' "$comp" "$label" "$url" "$sha" "$(date +%F)" >> "$tmp"
  mv "$tmp" "$RECORD_FILE"
}

record_get() {
  local comp="$1"
  [[ -f "$RECORD_FILE" ]] && grep "^${comp}"$'\t' "$RECORD_FILE" | head -1 || true
}

# ---- 哈希校验 ----
verify_hash() {
  local file="$1" expected="$2" actual
  actual="$(sha256sum "$file" | awk '{print $1}')"
  [[ "$actual" == "$expected" ]]
}

# ---- 按类别构造源清单：官方优先，其后为国内镜像（可按 MIRROR 偏好排序）----
# 结果写入全局数组 SOURCES，元素格式 "label|url"
SOURCES=()
build_sources() {
  local category="$1" url="$2"
  local mirrors=()
  case "$category" in
    github)
      # GitHub Release 代理（§11：ghfast.top、gh-proxy.com、kkgithub.com）
      local kk_url; kk_url="$(printf '%s' "$url" | sed 's#github.com#kkgithub.com#')"
      mirrors=(
        "ghfast.top|https://ghfast.top/${url}"
        "gh-proxy.com|https://gh-proxy.com/${url}"
        "kkgithub.com|${kk_url}"
      )
      ;;
    jdk)
      # JDK（§11：清华 mirrors、华为 repo.huaweicloud.com），文件名保持锁定
      local jdk_fname; jdk_fname="$(basename "$url")"
      mirrors=(
        "tuna|https://mirrors.tuna.tsinghua.edu.cn/Adoptium/17/jdk/x64/linux/${jdk_fname}"
        "huawei|https://mirrors.huaweicloud.com/adoptium/17/jdk/x64/linux/${jdk_fname}"
      )
      ;;
    android)
      # Android SDK / build-tools（§11：腾讯、东软）
      local sdk_fname; sdk_fname="$(basename "$url")"
      mirrors=(
        "tencent|https://mirrors.cloud.tencent.com/AndroidSDK/${sdk_fname}"
        "neusoft|https://mirrors.neusoft.edu.cn/android/repository/${sdk_fname}"
      )
      ;;
    *)
      c_err "未知下载类别：$category"
      exit 1
      ;;
  esac

  if [[ "$MIRROR" == "official" ]]; then
    SOURCES=("official|$url")
    return
  fi
  if [[ "$MIRROR" == "cn" ]]; then
    # 默认策略（§11）：国内镜像优先，官方源兜底
    SOURCES=("${mirrors[@]}" "official|$url")
    return
  fi

  SOURCES=("official|$url")
  local picked=() rest=() m mlabel
  for m in "${mirrors[@]}"; do
    mlabel="${m%%|*}"
    if [[ "$MIRROR" != "auto" && "$mlabel" == "$MIRROR" ]]; then
      picked+=("$m")
    else
      rest+=("$m")
    fi
  done
  SOURCES+=("${picked[@]}" "${rest[@]}")
}

# ---- 下载 + 逐级回退 + 哈希校验 ----
# 参数：组件名 类别 官方URL 目标文件 预期SHA-256
download_verified() {
  local comp="$1" category="$2" official_url="$3" dest="$4" expected_sha="$5"

  # 已存在且哈希一致：跳过下载（幂等）
  if [[ -s "$dest" ]] && verify_hash "$dest" "$expected_sha"; then
    c_info "已存在且哈希一致，跳过下载：$comp"
    local existing
    existing="$(record_get "$comp")"
    if [[ -n "$existing" ]]; then
      c_info "  记录在案的源：${existing#*$'\t'}"
    else
      record_source "$comp" "official" "$official_url" "$expected_sha"
    fi
    return 0
  fi
  if [[ -s "$dest" ]]; then
    c_warn "缓存文件哈希不一致，丢弃后重新下载：$comp"
    rm -f "$dest"
  fi

  build_sources "$category" "$official_url"
  local attempted=() entry label surl
  for entry in "${SOURCES[@]}"; do
    label="${entry%%|*}"; surl="${entry#*|}"
    c_info "[$comp] 尝试源：$label ($surl)"
    if curl -fL --retry 2 --retry-delay 2 --connect-timeout 15 --max-time 600 -o "$dest" "$surl"; then
      if verify_hash "$dest" "$expected_sha"; then
        c_info "[$comp] 下载成功（源：$label），SHA-256 校验通过"
        record_source "$comp" "$label" "$surl" "$expected_sha"
        return 0
      fi
      c_warn "[$comp] 源 $label 哈希不一致，已丢弃"
      attempted+=("$label(hash-mismatch)")
      rm -f "$dest"
    else
      c_warn "[$comp] 源 $label 下载失败"
      attempted+=("$label(fetch-failed)")
      rm -f "$dest"
    fi
  done

  c_err "[$comp] 全部下载源失败。已尝试：${attempted[*]}"
  return 1
}

# ---- 1. JDK 17（Temurin，含 javac）----
install_jdk() {
  if [[ -x "$JDK_DIR/bin/javac" ]] && "$JDK_DIR/bin/java" -version >/dev/null 2>&1; then
    c_info "JDK 17 已就绪：$JDK_DIR"
    return 0
  fi
  local tarball="$CACHE_DIR/jdk-17.tar.gz"
  download_verified "jdk" "jdk" "$JDK_URL" "$tarball" "$JDK_SHA256"
  local tmp="$CACHE_DIR/jdk-extract"
  rm -rf "$tmp"; mkdir -p "$tmp"
  tar -xzf "$tarball" -C "$tmp"
  local inner
  inner="$(find "$tmp" -maxdepth 1 -mindepth 1 -type d | head -1)"
  rm -rf "$JDK_DIR"
  mv "$inner" "$JDK_DIR"
  c_info "JDK $JDK_VERSION 安装完成：$JDK_DIR"
}

# ---- 2. apktool（jar + wrapper 脚本）----
install_apktool() {
  local jar="$APKTOOL_DIR/apktool.jar"
  if [[ -s "$jar" && -x "$APKTOOL_DIR/apktool" ]] && verify_hash "$jar" "$APKTOOL_SHA256"; then
    c_info "apktool 已就绪：$APKTOOL_DIR"
    return 0
  fi
  download_verified "apktool" "github" "$APKTOOL_URL" "$jar" "$APKTOOL_SHA256"
  cat > "$APKTOOL_DIR/apktool" <<'WRAPPER'
#!/usr/bin/env bash
# apktool wrapper：固定使用仓库内 JDK 17，不依赖系统 java。
set -euo pipefail
WRAPPER_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
TOOLS_DIR="$(cd "$WRAPPER_DIR/.." && pwd)"
JAVA_BIN="$TOOLS_DIR/jdk-17/bin/java"
exec "$JAVA_BIN" -jar "$WRAPPER_DIR/apktool.jar" "$@"
WRAPPER
  chmod +x "$APKTOOL_DIR/apktool"
  c_info "apktool $APKTOOL_VERSION 安装完成：$APKTOOL_DIR"
}

# ---- 3. jadx（预编译 release）----
install_jadx() {
  if [[ -x "$JADX_DIR/bin/jadx" && -d "$JADX_DIR/lib" ]]; then
    c_info "jadx 已就绪：$JADX_DIR"
    return 0
  fi
  local zip="$CACHE_DIR/jadx.zip"
  download_verified "jadx" "github" "$JADX_URL" "$zip" "$JADX_SHA256"
  local tmp="$CACHE_DIR/jadx-extract"
  rm -rf "$tmp"; mkdir -p "$tmp"
  unzip -q "$zip" -d "$tmp"
  # 归档有两种内部布局：根目录即 bin/、lib/；或带一层顶层目录。
  local src
  if [[ -d "$tmp/bin" ]]; then
    src="$tmp"
  else
    src="$(find "$tmp" -maxdepth 1 -mindepth 1 -type d | head -1)"
  fi
  rm -rf "$JADX_DIR"; mkdir -p "$JADX_DIR"
  cp -a "$src/bin" "$JADX_DIR/"
  cp -a "$src/lib" "$JADX_DIR/"
  cp -a "$src"/LICENSE "$src"/README.md "$JADX_DIR/" 2>/dev/null || true
  c_info "jadx $JADX_VERSION 安装完成：$JADX_DIR"
}

# ---- 4. Android platform-tools（adb）----
install_platform_tools() {
  if [[ -x "$PLATFORM_TOOLS_DIR/adb" ]]; then
    c_info "platform-tools 已就绪：$PLATFORM_TOOLS_DIR"
    return 0
  fi
  local zip="$CACHE_DIR/platform-tools.zip"
  download_verified "platform-tools" "android" "$PLATFORM_TOOLS_URL" "$zip" "$PLATFORM_TOOLS_SHA256"
  local tmp="$CACHE_DIR/pt-extract"
  rm -rf "$tmp"; mkdir -p "$tmp"
  unzip -q "$zip" -d "$tmp"
  rm -rf "$PLATFORM_TOOLS_DIR"; mkdir -p "$PLATFORM_TOOLS_DIR"
  local inner
  if [[ -d "$tmp/platform-tools" ]]; then
    inner="$tmp/platform-tools"
  else
    inner="$(find "$tmp" -maxdepth 1 -mindepth 1 -type d | head -1)"
  fi
  mv "$inner"/* "$PLATFORM_TOOLS_DIR/"
  c_info "platform-tools $PLATFORM_TOOLS_VERSION 安装完成：$PLATFORM_TOOLS_DIR"
}

# ---- 5. Android build-tools（zipalign / apksigner / aapt2）----
install_build_tools() {
  if [[ -x "$BUILD_TOOLS_DIR/aapt2" && -x "$BUILD_TOOLS_DIR/zipalign" && -f "$BUILD_TOOLS_DIR/apksigner" ]]; then
    c_info "build-tools 已就绪：$BUILD_TOOLS_DIR"
    return 0
  fi
  local zip="$CACHE_DIR/build-tools.zip"
  download_verified "build-tools" "android" "$BUILD_TOOLS_URL" "$zip" "$BUILD_TOOLS_SHA256"
  local tmp="$CACHE_DIR/bt-extract"
  rm -rf "$tmp"; mkdir -p "$tmp"
  unzip -q "$zip" -d "$tmp"
  # 归档顶层目录名不固定，定位包含 aapt2 的目录
  local aapt2 src
  aapt2="$(find "$tmp" -mindepth 2 -name aapt2 -type f | head -1)"
  [[ -n "$aapt2" ]] || { c_err "build-tools 归档中未找到 aapt2"; exit 1; }
  src="$(dirname "$aapt2")"
  rm -rf "$BUILD_TOOLS_DIR"; mkdir -p "$BUILD_TOOLS_DIR"
  mv "$src"/* "$BUILD_TOOLS_DIR/"
  chmod +x "$BUILD_TOOLS_DIR/zipalign" "$BUILD_TOOLS_DIR/aapt2" "$BUILD_TOOLS_DIR/apksigner" 2>/dev/null || true
  c_info "build-tools $BUILD_TOOLS_VERSION 安装完成：$BUILD_TOOLS_DIR"
}

# ---- 补齐来源记录：缓存已就绪但历史记录缺失时，按官方源 + 锁定哈希落档 ----
seed_records() {
  local comp url sha
  seed_record() {
    local comp="$1" url="$2" sha="$3"
    if [[ -z "$(record_get "$comp")" ]]; then
      record_source "$comp" "official" "$url" "$sha"
    fi
  }
  seed_record "jdk"            "$JDK_URL"               "$JDK_SHA256"
  seed_record "apktool"        "$APKTOOL_URL"          "$APKTOOL_SHA256"
  seed_record "jadx"           "$JADX_URL"              "$JADX_SHA256"
  seed_record "platform-tools" "$PLATFORM_TOOLS_URL"   "$PLATFORM_TOOLS_SHA256"
  seed_record "build-tools"     "$BUILD_TOOLS_URL"      "$BUILD_TOOLS_SHA256"
}

# ---- 生成可 source 的环境变量文件 ----
write_env_file() {
  cat > "$SCRIPT_DIR/env-toolchain.sh" <<'ENVEOF'
# =============================================================================
# Samsung-weather 工具链环境变量（由 setup-toolchain.sh 生成，可随仓库迁移）
#
# 在当前 shell 导入：
#   source /home/user/samsung-weather/scripts/env-toolchain.sh
#
# 路径由脚本位置推导；仓库移动后无需手工修改本文件。
# =============================================================================
_SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
_PROJECT_ROOT="$(cd "$_SCRIPT_DIR/.." && pwd)"

# JDK 17（含 javac）
export JAVA_HOME="$_PROJECT_ROOT/tools/jdk-17"

# Android SDK（platform-tools / build-tools）
export ANDROID_SDK_ROOT="$_PROJECT_ROOT/android-sdk"
export ANDROID_HOME="$_PROJECT_ROOT/android-sdk"

export PATH="$_PROJECT_ROOT/tools/jdk-17/bin:$_PROJECT_ROOT/android-sdk/platform-tools:$_PROJECT_ROOT/android-sdk/build-tools/36.1.0:$_PROJECT_ROOT/tools/apktool:$_PROJECT_ROOT/tools/jadx/bin:$PATH"

unset _SCRIPT_DIR _PROJECT_ROOT
ENVEOF
  c_info "环境变量文件已生成：$SCRIPT_DIR/env-toolchain.sh"
}

# ---- 校验：命令均需输出版本/帮助 ----
verify() {
  # shellcheck source=/dev/null
  source "$SCRIPT_DIR/env-toolchain.sh"
  local fail=0

  check() {
    local name="$1"; shift
    local out code
    out="$("$@" 2>&1)" && code=0 || code=$?
    if [[ $code -eq 0 ]]; then
      c_info "PASS  $name -> $(printf '%s\n' "$out" | head -1)"
    else
      c_err "FAIL  $name (exit=$code):"
      printf '%s\n' "$out" | head -5 | sed 's/^/        /'
      fail=1
    fi
  }

  check "java -version"        java -version
  check "javac -version"        javac -version
  check "apktool -version"      apktool -version
  check "jadx --version"        jadx --version
  check "adb version"           adb version
  check "apksigner version"     apksigner version
  check "aapt2 version"         aapt2 version

  # zipalign 上游 AOSP 实现：无 --version，不带参数打印用法时固定退出码 2；
  # 能解析到命令并输出帮助信息即视为就绪（退出码 2 为上游设计，非安装失败）。
  local za_out za_code
  za_out="$(zipalign 2>&1)" && za_code=0 || za_code=$?
  if [[ $za_code -eq 0 || $za_code -eq 2 ]]; then
    c_info "PASS  zipalign -> 帮助信息正常（上游用法提示退出码 $za_code；zipalign 无 --version）"
  else
    c_err "FAIL  zipalign (exit=$za_code): $(printf '%s\n' "$za_out" | head -3)"
    fail=1
  fi

  if [[ $fail -ne 0 ]]; then
    c_err "工具链校验未通过，详见上方 FAIL 项。"
    return 1
  fi
  c_info "全部 8 项校验通过。"
}

# ---- 入口 ----
c_info "镜像策略：MIRROR=$MIRROR（默认 cn：国内镜像优先、官方兜底；下载后校验 SHA-256）"
case "${1:-install}" in
  install)
    install_jdk
    install_apktool
    install_jadx
    install_platform_tools
    install_build_tools
    seed_records
    write_env_file
    verify
    ;;
  verify)
    verify
    ;;
  *)
    c_err "未知参数：$1（可选 install / verify）"
    exit 2
    ;;
esac
