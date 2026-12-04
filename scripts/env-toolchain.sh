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
