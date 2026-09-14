#!/bin/zsh

emulate -L zsh
set -euo pipefail

codex_dependencies="$HOME/.cache/codex-runtimes/codex-primary-runtime/dependencies"
if [[ -d "$codex_dependencies" ]]; then
  export PATH="$codex_dependencies/node/bin:$codex_dependencies/bin/fallback:/opt/homebrew/bin:/usr/local/bin:$PATH"
else
  export PATH="/opt/homebrew/bin:/usr/local/bin:$PATH"
fi

project_root="${0:A:h:h}"
input_dir="$project_root/input"
output_root="$project_root/output"
builder_js="$project_root/node_modules/electron-builder/out/cli/cli.js"
required_images=(
  Eye-o-Mouth-c.PNG
  Eye-o-Mouth-o.PNG
  Eye-c-Mouth-c.PNG
  Eye-c-Mouth-o.PNG
)

cd "$project_root"

for image_name in "${required_images[@]}"; do
  if [[ ! -f "$input_dir/$image_name" ]]; then
    print -u2 "缺少输入图片：input/$image_name"
    exit 1
  fi
done

node_bin="$(command -v node || true)"
if [[ -z "$node_bin" && -x "$HOME/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/bin/node" ]]; then
  node_bin="$HOME/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/bin/node"
fi
if [[ -z "$node_bin" ]]; then
  print -u2 "未找到 Node.js。请先安装 Node.js 20 或更高版本。"
  exit 1
fi

if [[ ! -f "$builder_js" ]]; then
  print "首次构建：正在安装项目依赖…"
  if command -v pnpm >/dev/null 2>&1; then
    pnpm install
  elif command -v corepack >/dev/null 2>&1; then
    corepack pnpm install
  else
    print -u2 "未找到 pnpm 或 corepack，无法安装构建依赖。"
    exit 1
  fi
fi

product_name="$("$node_bin" -p "require('./package.json').build.productName")"
version="$("$node_bin" -p "require('./package.json').version")"
timestamp="$(date '+%Y-%m-%d %H时%M分%S秒')"
staging_root="$(mktemp -d "${TMPDIR:-/tmp}/sva-build.XXXXXX")"
assembled_root="$staging_root/final"
final_root="$output_root/$timestamp"

cleanup() {
  rm -rf "$staging_root"
}
trap cleanup EXIT INT TERM

export CSC_IDENTITY_AUTO_DISCOVERY=false
export npm_config_user_agent="${npm_config_user_agent:-pnpm/11.19.0}"
export ELECTRON_MIRROR="${ELECTRON_MIRROR:-https://npmmirror.com/mirrors/electron/}"
export ELECTRON_BUILDER_BINARIES_MIRROR="${ELECTRON_BUILDER_BINARIES_MIRROR:-https://npmmirror.com/mirrors/electron-builder-binaries/}"

print "开始构建 macOS APP、DMG、Windows EXE、Windows Setup 和 Android APK…"
"$node_bin" "$builder_js" \
  --mac \
  --win \
  --publish never \
  --config.directories.output="$staging_root"

mac_apps=("$staging_root"/mac-*/*.app(N) "$staging_root"/mac/*.app(N))
dmgs=("$staging_root"/*.dmg(N))
portable_exe="$staging_root/$product_name $version.exe"
setup_exe="$staging_root/$product_name Setup $version.exe"

if (( ${#mac_apps} != 1 )); then
  print -u2 "未找到唯一的 macOS APP 构建结果。"
  exit 1
fi
if (( ${#dmgs} != 1 )); then
  print -u2 "未找到唯一的 DMG 构建结果。"
  exit 1
fi
if [[ ! -f "$portable_exe" || ! -f "$setup_exe" ]]; then
  print -u2 "Windows EXE 或 Windows Setup 构建结果缺失。"
  exit 1
fi

android_apk="$staging_root/$product_name-$version-Android.apk"
SVA_ANDROID_DESTINATION="$android_apk" \
SVA_ANDROID_NO_OPEN=1 \
  "$project_root/build-tools/android-build.sh"
if [[ ! -f "$android_apk" ]]; then
  print -u2 "Android APK 构建结果缺失。"
  exit 1
fi

mkdir -p "$assembled_root"
ditto "$mac_apps[1]" "$assembled_root/$product_name.app"
ditto "$dmgs[1]" "$assembled_root/$product_name-$version.dmg"
ditto "$portable_exe" "$assembled_root/$product_name-$version-Windows.exe"
ditto "$setup_exe" "$assembled_root/$product_name-$version-Windows-Setup.exe"
ditto "$android_apk" "$assembled_root/$product_name-$version-Android.apk"

mkdir -p "$output_root"
if [[ -e "$final_root" ]]; then
  print -u2 "输出目录已存在：$final_root"
  exit 1
fi
mv "$assembled_root" "$final_root"

print "构建完成：$final_root"
print "已生成 5 项结果。"
if [[ -z "${SVA_NO_OPEN:-}" ]]; then
  open "$final_root"
fi
