#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")"

SANDBOX_ROOT=".intellijPlatform/sandbox"
PLUGIN_SANDBOX="${SANDBOX_ROOT}/ide"
MODE="ide"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --clean)
      echo "清理所有沙箱目录: $SANDBOX_ROOT"
      rm -rf "$SANDBOX_ROOT"
      shift
      ;;
    --watch)
      MODE="watch"
      shift
      ;;
    -h|--help)
      echo "用法: ./run-sandbox.sh [--clean] [--watch] [gradle 参数...]"
      echo ""
      echo "  --clean   启动前删除所有沙箱目录（重置 IDE 配置和插件状态）"
      echo "  --watch   仅持续构建插件，配合另一个终端已启动的沙箱 IDE 自动重载"
      echo "  默认       仅启动沙箱 IDE"
      echo "  其他参数  原样传给 ./gradlew :ide:runIde，例如 --info"
      exit 0
      ;;
    *)
      break
      ;;
  esac
done

if [[ "$MODE" == "watch" ]]; then
  echo "持续构建插件：保存源码后自动重建，切回沙箱 IDE 即会重载（无需重启）..."
  echo ""
  exec ./gradlew :ide:buildPlugin --continuous --no-daemon "$@"
fi

echo "启动沙箱 IDE..."
echo "沙箱目录: $PLUGIN_SANDBOX"
echo "配置目录: $PLUGIN_SANDBOX/IC-2025.2/config_runIde"
echo "日志目录: $PLUGIN_SANDBOX/IC-2025.2/log_runIde"
echo ""

exec ./gradlew :ide:runIde --no-daemon "$@"
