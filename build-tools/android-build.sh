#!/bin/zsh

emulate -L zsh
set -euo pipefail

project_root="${0:A:h:h}"
android_root="$project_root/android"
input_dir="$project_root/input"
cache_root="${SVA_ANDROID_CACHE:-$HOME/Library/Caches/StreamerVoiceAnimatorAndroid}"
gradle_version="8.9"
required_images=(
  Eye-o-Mouth-c.PNG
  Eye-o-Mouth-o.PNG
  Eye-c-Mouth-c.PNG
  Eye-c-Mouth-o.PNG
)

for image_name in "${required_images[@]}"; do
  if [[ ! -f "$input_dir/$image_name" ]]; then
    print -u2 "缺少输入图片：input/$image_name"
    exit 1
  fi
done

if [[ ! -f "$android_root/keystore.properties" ]]; then
  print -u2 "缺少本机 Android 签名配置：请复制 android/keystore.properties.example 为 android/keystore.properties，并填写你自己的密钥信息。"
  exit 1
fi

mkdir -p "$cache_root"

download_exact() {
  local destination="$1"
  local expected_size="$2"
  shift 2
  if [[ -f "$destination" && "$(stat -f%z "$destination")" -eq "$expected_size" ]]; then
    return
  fi
  local partial="$destination.download"
  mkdir -p "${destination:h}"
  local pass=0
  while (( pass < 20 )); do
    for source_url in "$@"; do
      local current_size=0
      [[ -f "$partial" ]] && current_size="$(stat -f%z "$partial")"
      if (( current_size > expected_size )); then
        mv "$partial" "$partial.invalid-$(date '+%Y%m%d%H%M%S')"
        current_size=0
      fi
      if (( current_size == expected_size )); then
        mv "$partial" "$destination"
        return
      fi
      curl --fail --location --connect-timeout 20 --max-time 900 \
        --continue-at - "$source_url" --output "$partial" || true
      current_size=0
      [[ -f "$partial" ]] && current_size="$(stat -f%z "$partial")"
      if (( current_size == expected_size )); then
        mv "$partial" "$destination"
        return
      fi
    done
    pass=$(( pass + 1 ))
  done
  print -u2 "依赖下载未完成：$destination"
  exit 1
}

sherpa_version="1.13.7"
sherpa_aar_dir="$cache_root/sherpa-onnx-$sherpa_version"
sherpa_aar="$sherpa_aar_dir/sherpa-onnx-$sherpa_version.aar"
print "正在准备 Android 应用内离线识别核心…"
download_exact "$sherpa_aar" 49113869 \
  "https://ghfast.top/https://github.com/k2-fsa/sherpa-onnx/releases/download/v$sherpa_version/sherpa-onnx-$sherpa_version.aar" \
  "https://gh-proxy.com/https://github.com/k2-fsa/sherpa-onnx/releases/download/v$sherpa_version/sherpa-onnx-$sherpa_version.aar" \
  "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$sherpa_version/sherpa-onnx-$sherpa_version.aar"

model_cache="$cache_root/sherpa-model"
model_archive="$model_cache/sherpa-model.tar.bz2"
offline_assets_root="$model_cache/assets"
offline_model_dir="$offline_assets_root/offline-speech"
model_files=(
  encoder-epoch-99-avg-1.int8.onnx
  decoder-epoch-99-avg-1.int8.onnx
  joiner-epoch-99-avg-1.int8.onnx
  tokens.txt
)
model_ready=true
for model_file in "${model_files[@]}"; do
  if [[ ! -s "$offline_model_dir/$model_file" ]]; then
    model_ready=false
  fi
done
if [[ "$model_ready" != true ]]; then
  print "首次构建：正在下载普通话优先的中英双语离线模型（约 437 MB，后续复用缓存）…"
  model_url='https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-streaming-zipformer-small-bilingual-zh-en-2023-02-16.tar.bz2'
  download_exact "$model_archive" 458187351 \
    "https://ghfast.top/$model_url" \
    "https://gh-proxy.com/$model_url" \
    "$model_url"
  model_md5="$(md5 -q "$model_archive")"
  if [[ "$model_md5" != "5ab35aee5f885f6f80ce3a39fd2a7b3e" ]]; then
    print -u2 "离线识别模型校验失败，缓存文件未被用于打包。"
    exit 1
  fi
  mkdir -p "$offline_model_dir"
  model_base='sherpa-onnx-streaming-zipformer-small-bilingual-zh-en-2023-02-16'
  tar -xjf "$model_archive" -C "$offline_model_dir" --strip-components 1 \
    "$model_base/encoder-epoch-99-avg-1.int8.onnx" \
    "$model_base/decoder-epoch-99-avg-1.int8.onnx" \
    "$model_base/joiner-epoch-99-avg-1.int8.onnx" \
    "$model_base/tokens.txt"
fi
export SVA_SHERPA_AAR="$sherpa_aar"
export SVA_ANDROID_OFFLINE_ASSETS="$offline_assets_root"

kotlin_stdlib="$cache_root/kotlin/kotlin-stdlib-1.9.20.jar"
download_exact "$kotlin_stdlib" 1718949 \
  "https://maven.aliyun.com/repository/central/org/jetbrains/kotlin/kotlin-stdlib/1.9.20/kotlin-stdlib-1.9.20.jar" \
  "https://repo.huaweicloud.com/repository/maven/org/jetbrains/kotlin/kotlin-stdlib/1.9.20/kotlin-stdlib-1.9.20.jar" \
  "https://repo.maven.apache.org/maven2/org/jetbrains/kotlin/kotlin-stdlib/1.9.20/kotlin-stdlib-1.9.20.jar"
export SVA_KOTLIN_STDLIB="$kotlin_stdlib"

cached_java_home="$cache_root/jdk-17-home"
java_home="${JAVA_HOME:-}"
if [[ -z "$java_home" ]]; then
  java_home="$(/usr/libexec/java_home -v 17 2>/dev/null || true)"
fi
java_candidates=(
  "/Applications/Android Studio.app/Contents/jbr/Contents/Home"
  "/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home"
  "/usr/local/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home"
  "/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home"
  "$cached_java_home"
)
if [[ -z "$java_home" || ! -x "$java_home/bin/java" ]]; then
  for candidate in "${java_candidates[@]}"; do
    if [[ -x "$candidate/bin/java" ]]; then
      java_home="$candidate"
      break
    fi
  done
fi
if [[ -z "$java_home" || ! -x "$java_home/bin/java" ]]; then
  machine_arch="$(uname -m)"
  if [[ "$machine_arch" == "arm64" ]]; then
    jdk_arch="aarch64"
  else
    jdk_arch="x64"
  fi
  jdk_archive="$cache_root/corretto-jdk-17-$jdk_arch.tar.gz"
  jdk_download="$jdk_archive.download"
  jdk_unpack="$(mktemp -d "$cache_root/jdk-unpack.XXXXXX")"
  print "首次 Android 构建：正在下载 JDK 17…"
  curl --fail --location --retry 3 --retry-all-errors \
    "https://corretto.aws/downloads/latest/amazon-corretto-17-$jdk_arch-macos-jdk.tar.gz" \
    --output "$jdk_download"
  mv "$jdk_download" "$jdk_archive"
  tar -xzf "$jdk_archive" -C "$jdk_unpack"
  downloaded_java="$(find "$jdk_unpack" -type f -path '*/Contents/Home/bin/java' -print -quit)"
  if [[ -z "$downloaded_java" ]]; then
    print -u2 "JDK 17 压缩包内容异常。"
    exit 1
  fi
  downloaded_java_home="${downloaded_java:h:h}"
  if [[ -e "$cached_java_home" ]]; then
    mv "$cached_java_home" "$cache_root/jdk-17-home.incomplete-$(date '+%Y%m%d%H%M%S')"
  fi
  mv "$downloaded_java_home" "$cached_java_home"
  java_home="$cached_java_home"
fi
export JAVA_HOME="$java_home"
export PATH="$JAVA_HOME/bin:/opt/homebrew/bin:/usr/local/bin:$PATH"

android_sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Library/Android/sdk}}"
mkdir -p "$android_sdk"

sdkmanager_bin="$(command -v sdkmanager || true)"
if [[ -z "$sdkmanager_bin" ]]; then
  sdkmanager_candidates=(
    "$android_sdk/cmdline-tools/latest/bin/sdkmanager"
    "$android_sdk/cmdline-tools/bin/sdkmanager"
    "/opt/homebrew/share/android-commandlinetools/cmdline-tools/latest/bin/sdkmanager"
    "/usr/local/share/android-commandlinetools/cmdline-tools/latest/bin/sdkmanager"
  )
  for candidate in "${sdkmanager_candidates[@]}"; do
    if [[ -x "$candidate" ]]; then
      sdkmanager_bin="$candidate"
      break
    fi
  done
fi

if [[ -z "$sdkmanager_bin" ]]; then
  machine_arch="$(uname -m)"
  tools_revision="15859902"
  if [[ "$machine_arch" == "arm64" ]]; then
    tools_platform="mac_arm64"
    tools_sha256="835b62a26162b229b441d1f6d4680383815a270809eb33522c0d480fa5002c4e"
  else
    tools_platform="mac_x86_64"
    tools_sha256="c5a6378ab5cf7e0d5701921405115befff13e9ff7417fb588389338f8bd050f3"
  fi
  tools_archive="$cache_root/commandlinetools-$tools_platform-$tools_revision.zip"
  tools_download="$tools_archive.download"
  tools_unpack="$(mktemp -d "$cache_root/android-tools-unpack.XXXXXX")"
  print "首次 Android 构建：正在下载 Android 命令行工具…"
  curl --fail --location --retry 3 --retry-all-errors \
    "https://dl.google.com/android/repository/commandlinetools-$tools_platform-${tools_revision}_latest.zip" \
    --output "$tools_download"
  actual_sha256="$(shasum -a 256 "$tools_download" | awk '{print $1}')"
  if [[ "$actual_sha256" != "$tools_sha256" ]]; then
    print -u2 "Android 命令行工具校验失败，下载文件未被使用。"
    exit 1
  fi
  mv "$tools_download" "$tools_archive"
  ditto -x -k "$tools_archive" "$tools_unpack"
  if [[ ! -x "$tools_unpack/cmdline-tools/bin/sdkmanager" ]]; then
    print -u2 "Android 命令行工具压缩包内容异常。"
    exit 1
  fi
  mkdir -p "$android_sdk/cmdline-tools"
  if [[ -e "$android_sdk/cmdline-tools/latest" ]]; then
    mv "$android_sdk/cmdline-tools/latest" \
      "$android_sdk/cmdline-tools/latest.incomplete-$(date '+%Y%m%d%H%M%S')"
  fi
  mv "$tools_unpack/cmdline-tools" "$android_sdk/cmdline-tools/latest"
  sdkmanager_bin="$android_sdk/cmdline-tools/latest/bin/sdkmanager"
fi
export ANDROID_HOME="$android_sdk"
export ANDROID_SDK_ROOT="$android_sdk"

if [[ ! -d "$android_sdk/platforms/android-35" || ! -d "$android_sdk/build-tools/35.0.0" ]]; then
  print "正在准备 Android SDK 35…"
  set +o pipefail
  yes | "$sdkmanager_bin" --sdk_root="$android_sdk" --licenses >/dev/null 2>&1 || true
  set -o pipefail
  "$sdkmanager_bin" --sdk_root="$android_sdk" \
    "platform-tools" \
    "platforms;android-35" \
    "build-tools;35.0.0"
fi

escaped_sdk="${android_sdk//\\/\\\\}"
escaped_sdk="${escaped_sdk// /\\ }"
print -r -- "sdk.dir=$escaped_sdk" > "$android_root/local.properties"

gradle_root="$cache_root/gradle-$gradle_version"
gradle_bin="$gradle_root/bin/gradle"
if [[ ! -x "$gradle_bin" ]]; then
  archive="$cache_root/gradle-$gradle_version-bin.zip"
  archive_download="$archive.download"
  unpack_root="$(mktemp -d "$cache_root/gradle-unpack.XXXXXX")"
  print "首次 Android 构建：正在下载 Gradle $gradle_version…"
  if ! curl --fail --location --retry 2 --retry-all-errors \
    "https://mirrors.cloud.tencent.com/gradle/gradle-$gradle_version-bin.zip" \
    --output "$archive_download"; then
    curl --fail --location --retry 3 --retry-all-errors \
      "https://services.gradle.org/distributions/gradle-$gradle_version-bin.zip" \
      --output "$archive_download"
  fi
  mv "$archive_download" "$archive"
  ditto -x -k "$archive" "$unpack_root"
  if [[ ! -d "$unpack_root/gradle-$gradle_version" ]]; then
    print -u2 "Gradle 压缩包内容异常。"
    exit 1
  fi
  if [[ -e "$gradle_root" ]]; then
    mv "$gradle_root" "$cache_root/gradle-$gradle_version.incomplete-$(date '+%Y%m%d%H%M%S')"
  fi
  mv "$unpack_root/gradle-$gradle_version" "$gradle_root"
fi

print "开始构建已签名 Android APK…"
(
  cd "$android_root"
  "$gradle_bin" --no-daemon --console=plain :app:clean :app:assembleRelease
)

apk_source="$android_root/app/build/outputs/apk/release/app-release.apk"
if [[ ! -f "$apk_source" ]]; then
  print -u2 "Android APK 构建结果缺失。"
  exit 1
fi

if [[ -n "${SVA_ANDROID_DESTINATION:-}" ]]; then
  apk_destination="$SVA_ANDROID_DESTINATION"
else
  product_name="Streamer Voice Animator"
  version="$(sed -nE 's/.*"version"[[:space:]]*:[[:space:]]*"([^"]+)".*/\1/p' "$project_root/package.json" | head -1)"
  if [[ -z "$version" ]]; then
    print -u2 "无法从 package.json 读取版本号。"
    exit 1
  fi
  timestamp="$(date '+%Y-%m-%d %H时%M分%S秒')"
  apk_destination="$project_root/output/$timestamp/$product_name-$version-Android.apk"
fi
mkdir -p "${apk_destination:h}"
ditto "$apk_source" "$apk_destination"
print "Android APK 构建完成：$apk_destination"

if [[ -z "${SVA_ANDROID_NO_OPEN:-}" && -z "${SVA_ANDROID_DESTINATION:-}" ]]; then
  open -R "$apk_destination"
fi
