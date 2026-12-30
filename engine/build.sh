#!/usr/bin/env bash
# Builds the SIP engine (libre + baresip + OpenSSL + Opus + libg722) from pinned sources.
#
#   engine/build.sh host          build for this machine and run the smoke test
#                                 (then engine/test/run.sh makes real test calls)
#   engine/build.sh xcframework   macOS only: iPhone + simulator XCFramework
#                                 (MEOWER_ENGINE_SDKS=iphoneos builds for real iPhones only)
#   engine/build.sh android       needs the Android NDK in ANDROID_NDK_HOME
#                                 (MEOWER_ENGINE_ABIS="arm64-v8a" builds for real devices only)
#   engine/build.sh desktop       the library for the desktop app on this machine; needs a JDK in JAVA_HOME
#                                 and on Linux libpulse-dev
#   engine/build.sh windows       the same for Windows, built on Linux with mingw-w64
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
# shellcheck source=versions.lock
source "$here/versions.lock"

WORK=${MEOWER_ENGINE_WORK:-$here/build}
IOS_MIN=26.0
ANDROID_API=34
MACOS_MIN=12.0
MINGW=x86_64-w64-mingw32
JOBS=$( (command -v nproc >/dev/null && nproc) || sysctl -n hw.ncpu )

# audiounit is Apple's audio driver, so it is only added for iOS.
# "libg722" is used on purpose: the "g722" module would pull in spandsp (LGPL).
# "aaudio" is Android's. There, the app is told about network changes, so "netroam" is left out.
MODULES="g711 libg722 opus auconv auresamp srtp dtls_srtp ice stun turn mwi"

fetch() {
  local name=$1 repo=$2 commit=$3 dir="$WORK/src/$1"
  if [ ! -d "$dir/.git" ]; then
    git init -q "$dir"
    git -C "$dir" remote add origin "$repo"
  fi
  git -C "$dir" fetch -q --depth 1 origin "$commit"
  git -C "$dir" checkout -qf --detach "$commit"
  [ "$(git -C "$dir" rev-parse HEAD)" = "$commit" ] || { echo "$name: wrong commit" >&2; exit 1; }
}

fetch_all() {
  mkdir -p "$WORK/src"
  fetch re "$RE_REPO" "$RE_COMMIT"
  fetch baresip "$BARESIP_REPO" "$BARESIP_COMMIT"
  fetch openssl "$OPENSSL_REPO" "$OPENSSL_COMMIT"
  fetch opus "$OPUS_REPO" "$OPUS_COMMIT"
  fetch libg722 "$LIBG722_REPO" "$LIBG722_COMMIT"
  patch_sources
}

# Fixes to the pinned sources. Each one fails the build if its line has moved.
patch_sources() {
  # baresip 4.14.0, mwi module: a 1 ms timer subscribes again for every entry in a list,
  # including the entries it has just added. When signing in beats that timer, it never
  # ends: the app freezes and floods the server with subscriptions. It is not needed.
  local mwi="$WORK/src/baresip/modules/mwi/mwi.c"
  sed -i.orig 's/tmr_start(&tmr, 1, tmr_handler, 0);/(void)tmr_handler;/' "$mwi"
  grep -q '(void)tmr_handler;' "$mwi" || { echo "mwi patch did not apply" >&2; exit 1; }

  # libre 4.14.0: its clock stops while an Android device sleeps, so the renewal of the
  # registration would come too late. This clock also counts the time asleep.
  local tmr="$WORK/src/re/src/tmr/tmr.c"
  sed -i.orig 's/^#ifdef CLOCK_MONOTONIC_RAW$/#if defined(__ANDROID__)\
	clock_id = CLOCK_BOOTTIME;\
#elif defined(CLOCK_MONOTONIC_RAW)/' "$tmr"
  grep -q 'CLOCK_BOOTTIME' "$tmr" || { echo "clock patch did not apply" >&2; exit 1; }

  # libre 4.14.0 asks for a lock that is only "recursive". Android insists on "plain" as well
  # and refuses otherwise, so that nothing starts. Elsewhere "plain" is zero.
  local main="$WORK/src/re/src/main/main.c"
  sed -i.orig 's/mutex_alloc_tp(&re->mutex, mtx_recursive)/mutex_alloc_tp(\&re->mutex, mtx_plain | mtx_recursive)/' "$main"
  grep -q 'mtx_plain | mtx_recursive' "$main" || { echo "lock patch did not apply" >&2; exit 1; }

  # baresip 4.14.0, wasapi module: tells Windows that this is a phone call. That is what
  # makes it take the echo of the speakers out of the microphone, where it can.
  local file call='IAudioClient2 *c2; AudioClientProperties p = {0}; p.cbSize = sizeof(p); p.eCategory = AudioCategory_Communications;'
  for file in src play; do
    file="$WORK/src/baresip/modules/wasapi/$file.c"
    sed -i.orig "s/^\thr = IAudioClient_GetMixFormat(client, &format);/\t{ $call if (SUCCEEDED(IAudioClient_QueryInterface(client, \&IID_IAudioClient2, (void **)\&c2))) { IAudioClient2_SetClientProperties(c2, \&p); IAudioClient2_Release(c2); } }\\
&/" "$file"
    grep -q AudioCategory_Communications "$file" || { echo "wasapi patch did not apply" >&2; exit 1; }
  done
}

# configure <log file> <cmake arguments...>: quiet when it works, shows everything when it fails.
configure() {
  local log=$1
  shift
  cmake "$@" >"$log" 2>&1 || { cat "$log" >&2; echo "configure failed: $log" >&2; exit 1; }
}

# The NDK's compiler for "android-<abi>".
android_clang() {
  local triple=x86_64
  [ "$1" = android-arm64-v8a ] && triple=aarch64
  echo "$NDK_BIN/$triple-linux-android$ANDROID_API-clang"
}

# build_target <host|iphoneos|iphonesimulator|android-arm64-v8a|android-x86_64>
build_target() {
  local target=$1
  local build="$WORK/$target/build" prefix="$WORK/$target/prefix"
  local modules=$MODULES
  local cmake_args=(
    -DCMAKE_BUILD_TYPE=Release
    -DCMAKE_INSTALL_PREFIX="$prefix"
    -DCMAKE_INSTALL_LIBDIR=lib
    -DCMAKE_PREFIX_PATH="$prefix"
    -DCMAKE_POLICY_VERSION_MINIMUM=3.5
  )
  local openssl_args=(no-shared no-tests no-apps no-docs "--prefix=$prefix" --libdir=lib)

  case $target in
    host) modules="$modules netroam ausine aufile" ;; # test tone in, WAV file out
    linux) modules="pulse $modules netroam"; cmake_args+=(-DCMAKE_POSITION_INDEPENDENT_CODE=ON) ;;
    macos)
      modules="coreaudio $modules netroam"
      cmake_args+=(-DCMAKE_OSX_ARCHITECTURES=arm64 -DCMAKE_OSX_DEPLOYMENT_TARGET="$MACOS_MIN")
      openssl_args=(darwin64-arm64-cc "-mmacosx-version-min=$MACOS_MIN" "${openssl_args[@]}")
      ;;
    windows)
      modules="wasapi $modules netroam"
      cmake_args+=(
        -DCMAKE_SYSTEM_NAME=Windows
        -DCMAKE_SYSTEM_PROCESSOR=x86_64
        -DCMAKE_C_COMPILER="$MINGW-gcc"
        -DCMAKE_CXX_COMPILER="$MINGW-g++"
        -DCMAKE_RC_COMPILER="$MINGW-windres"
        -DCMAKE_FIND_ROOT_PATH="$prefix;/usr/x86_64-w64-mingw32"
        -DCMAKE_FIND_ROOT_PATH_MODE_PROGRAM=NEVER
        -DCMAKE_FIND_ROOT_PATH_MODE_LIBRARY=ONLY
        -DCMAKE_FIND_ROOT_PATH_MODE_INCLUDE=ONLY
        -DCMAKE_FIND_ROOT_PATH_MODE_PACKAGE=ONLY
      )
      openssl_args=(mingw64 --cross-compile-prefix=x86_64-w64-mingw32- "${openssl_args[@]}")
      ;;
    android-*)
      modules="aaudio $modules"
      cmake_args+=(
        -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake"
        -DANDROID_ABI="${target#android-}"
        -DANDROID_PLATFORM="android-$ANDROID_API"
        -DCMAKE_FIND_ROOT_PATH="$prefix"
        -DCMAKE_FIND_ROOT_PATH_MODE_LIBRARY=BOTH
        -DCMAKE_FIND_ROOT_PATH_MODE_INCLUDE=BOTH
        -DCMAKE_FIND_ROOT_PATH_MODE_PACKAGE=BOTH
        -DCMAKE_POSITION_INDEPENDENT_CODE=ON
        -DAAUDIO_INCLUDE_DIR="$NDK_BIN/../sysroot/usr/include"
        -DAAUDIO_LIBRARY=-laaudio
      )
      local openssl_target=android-x86_64
      [ "$target" = android-arm64-v8a ] && openssl_target=android-arm64
      openssl_args=("$openssl_target" "-D__ANDROID_API__=$ANDROID_API" "${openssl_args[@]}")
      ;;
    iphoneos | iphonesimulator)
      modules="audiounit $modules netroam"
      cmake_args+=(
        -DCMAKE_SYSTEM_NAME=iOS
        -DCMAKE_MACOSX_BUNDLE=OFF
        -DCMAKE_OSX_SYSROOT="$target"
        -DCMAKE_OSX_ARCHITECTURES=arm64
        -DCMAKE_OSX_DEPLOYMENT_TARGET="$IOS_MIN"
        -DCMAKE_FIND_ROOT_PATH="$prefix"
        -DCMAKE_FIND_ROOT_PATH_MODE_LIBRARY=BOTH
        -DCMAKE_FIND_ROOT_PATH_MODE_INCLUDE=BOTH
        -DCMAKE_FIND_ROOT_PATH_MODE_PACKAGE=BOTH
      )
      if [ "$target" = iphoneos ]; then
        openssl_args=(ios64-xcrun "-mios-version-min=$IOS_MIN" "${openssl_args[@]}")
      else
        openssl_args=(iossimulator-arm64-xcrun "-mios-simulator-version-min=$IOS_MIN" "${openssl_args[@]}")
      fi
      ;;
    *) echo "unknown target: $target" >&2; exit 2 ;;
  esac

  local stamp
  stamp=$(cat "$here/build.sh" "$here/versions.lock" | cksum)
  if [ "$(cat "$prefix/.stamp" 2>/dev/null)" = "$stamp" ]; then
    echo "== libraries for $target are up to date"
    build_bridge "$target"
    return
  fi

  rm -rf "$build" "$prefix"
  mkdir -p "$build/openssl" "$prefix"

  echo "== OpenSSL ($target)"
  (
    cd "$build/openssl"
    "$WORK/src/openssl/Configure" "${openssl_args[@]}" >configure.log
    make -j"$JOBS" >make.log
    make install_sw >install.log
  )

  echo "== Opus ($target)"
  configure "$build/opus-configure.log" -S "$WORK/src/opus" -B "$build/opus" "${cmake_args[@]}" \
    -DOPUS_BUILD_SHARED_LIBRARY=OFF -DOPUS_BUILD_TESTING=OFF -DOPUS_BUILD_PROGRAMS=OFF
  cmake --build "$build/opus" -j"$JOBS" >/dev/null
  cmake --install "$build/opus" >/dev/null

  echo "== libg722 ($target)"
  configure "$build/libg722-configure.log" -S "$WORK/src/libg722" -B "$build/libg722" "${cmake_args[@]}" \
    -DENABLE_SHARED_LIB=OFF -DG722_BUILD_TEST_PROGRAMS=OFF
  cmake --build "$build/libg722" -j"$JOBS" >/dev/null
  cmake --install "$build/libg722" >/dev/null
  local g722_lib
  g722_lib=$(find "$prefix/lib" -maxdepth 1 -name 'libg722*.a' | head -n 1)

  local ssl_args=(
    -DOPENSSL_ROOT_DIR="$prefix"
    -DOPENSSL_INCLUDE_DIR="$prefix/include"
    -DOPENSSL_SSL_LIBRARY="$prefix/lib/libssl.a"
    -DOPENSSL_CRYPTO_LIBRARY="$prefix/lib/libcrypto.a"
  )

  echo "== libre ($target)"
  configure "$build/re-configure.log" -S "$WORK/src/re" -B "$build/re" "${cmake_args[@]}" "${ssl_args[@]}" \
    -DLIBRE_BUILD_SHARED=OFF -DLIBRE_BUILD_STATIC=ON
  cmake --build "$build/re" -j"$JOBS" --target re >/dev/null
  cmake --install "$build/re" >/dev/null

  echo "== baresip ($target)"
  configure "$build/baresip-configure.log" -S "$WORK/src/baresip" -B "$build/baresip" "${cmake_args[@]}" "${ssl_args[@]}" \
    -DSTATIC=ON -DMODULES="${modules// /;}" \
    -DRE_INCLUDE_DIR="$prefix/include/re" -DRE_LIBRARY="$prefix/lib/libre.a" \
    -DOPUS_INCLUDE_DIR="$prefix/include" -DOPUS_LIBRARY="$prefix/lib/libopus.a" \
    -DLIBG722_INCLUDE_DIR="$prefix/include" -DLIBG722_LIBRARY="$g722_lib"
  grep MODULES_DETECTED "$build/baresip-configure.log"

  # baresip silently skips a module whose dependency is missing, so check each one.
  local detected
  detected=";$(sed -n 's/^MODULES_DETECTED=//p' "$build/baresip-configure.log" | tail -n 1);"
  for module in $modules; do
    case $detected in
      *";$module;"*) ;;
      *) echo "module '$module' was not built" >&2; exit 1 ;;
    esac
  done

  cmake --build "$build/baresip" -j"$JOBS" --target baresip >/dev/null
  cp "$build/baresip/libbaresip.a" "$prefix/lib/"
  cp "$WORK/src/baresip/include/baresip.h" "$prefix/include/"
  [ "$g722_lib" = "$prefix/lib/libg722.a" ] || cp "$g722_lib" "$prefix/lib/libg722.a"
  echo "$stamp" >"$prefix/.stamp"
  build_bridge "$target"
}

# build_bridge <target>: the app-facing C API in engine/bridge.
build_bridge() {
  local target=$1 prefix="$WORK/$1/prefix" compiler=(cc -D_GNU_SOURCE)
  case $target in
    iphoneos) compiler=(xcrun -sdk iphoneos clang -arch arm64 "-miphoneos-version-min=$IOS_MIN") ;;
    iphonesimulator) compiler=(xcrun -sdk iphonesimulator clang -arch arm64 "-mios-simulator-version-min=$IOS_MIN") ;;
    android-*) compiler=("$(android_clang "$target")" -fPIC) ;;
    linux) compiler+=(-fPIC) ;;
    macos) compiler=(clang -arch arm64 "-mmacosx-version-min=$MACOS_MIN") ;;
    windows) compiler=("$MINGW-gcc" -DWIN32 -D_WIN32_WINNT=0x0A00) ;;
  esac
  echo "== bridge ($target)"
  "${compiler[@]}" -std=c11 -O2 -Wall -Wextra -Werror -DHAVE_INET6 \
    -I"$prefix/include" -I"$prefix/include/re" -I"$here/include" \
    -c "$here/bridge/meower_engine.c" -o "$WORK/$target/meower_engine.o"
  rm -f "$prefix/lib/libmeowerbridge.a"
  ar -rcs "$prefix/lib/libmeowerbridge.a" "$WORK/$target/meower_engine.o"
}

# link_host <output> <source>
link_host() {
  local prefix="$WORK/host/prefix"
  cc -std=c11 -Wall -Wextra -Werror -D_GNU_SOURCE "$2" -o "$1" \
    -I"$prefix/include" -I"$prefix/include/re" -I"$here/include" \
    "$prefix/lib/libmeowerbridge.a" "$prefix/lib/libbaresip.a" "$prefix/lib/libre.a" \
    "$prefix/lib/libssl.a" "$prefix/lib/libcrypto.a" "$prefix/lib/libopus.a" \
    "$prefix/lib/libg722.a" -lz -lpthread -ldl -lm -lresolv
}

smoke_test() {
  echo "== smoke test"
  link_host "$WORK/host/smoke" "$here/smoke/smoke.c"
  link_host "$WORK/host/calltest" "$here/test/calltest.c"
  link_host "$WORK/host/calltest-badcert" "$here/test/badcert.c"
  link_host "$WORK/host/features" "$here/test/features.c"
  link_host "$WORK/host/watch" "$here/test/watch.c"
  link_host "$WORK/host/transfer" "$here/test/transfer.c"
  (cd "$WORK/host" && ./smoke)
}

xcframework() {
  local out="$WORK/MeowerSIPEngine.xcframework" args=()
  for target in ${MEOWER_ENGINE_SDKS:-iphoneos iphonesimulator}; do
    build_target "$target"
    local prefix="$WORK/$target/prefix" pack="$WORK/$target/pack"
    rm -rf "$pack"
    mkdir -p "$pack/Headers/CBaresip"
    cp "$here/include/meower_engine.h" "$here/include/module.modulemap" "$pack/Headers/CBaresip/"
    libtool -static -o "$pack/libmeowersip.a" \
      "$prefix/lib/libmeowerbridge.a" "$prefix/lib/libbaresip.a" "$prefix/lib/libre.a" "$prefix/lib/libssl.a" \
      "$prefix/lib/libcrypto.a" "$prefix/lib/libopus.a" "$prefix/lib/libg722.a"
    args+=(-library "$pack/libmeowersip.a" -headers "$pack/Headers")
  done
  rm -rf "$out"
  xcodebuild -create-xcframework "${args[@]}" -output "$out"
  echo "built $out"
}

# The app loads one library per processor type, with everything inside and only JNI visible.
android() {
  : "${ANDROID_NDK_HOME:?needs the Android NDK}"
  export ANDROID_NDK_ROOT=$ANDROID_NDK_HOME
  NDK_BIN=$(echo "$ANDROID_NDK_HOME"/toolchains/llvm/prebuilt/*/bin)
  export PATH="$NDK_BIN:$PATH"
  local out="$WORK/jniLibs"
  rm -rf "$out"
  for abi in ${MEOWER_ENGINE_ABIS:-arm64-v8a x86_64}; do
    build_target "android-$abi"
    local prefix="$WORK/android-$abi/prefix"
    mkdir -p "$out/$abi"
    # 16 KB pages: newer devices refuse anything smaller.
    "$(android_clang "android-$abi")" -shared -s -std=c11 -O2 -Wall -Wextra -Werror -fPIC -fvisibility=hidden \
      -I"$here/include" "$here/jni/jni.c" -o "$out/$abi/libmeowersip.so" \
      -Wl,--no-undefined -Wl,--exclude-libs,ALL -Wl,-z,max-page-size=16384 \
      "$prefix/lib/libmeowerbridge.a" "$prefix/lib/libbaresip.a" "$prefix/lib/libre.a" \
      "$prefix/lib/libssl.a" "$prefix/lib/libcrypto.a" "$prefix/lib/libopus.a" \
      "$prefix/lib/libg722.a" -laaudio -llog -lz -ldl -lm
    echo "built $out/$abi/libmeowersip.so"
  done
}

# desktop <linux|macos|windows>: one library with everything inside and only JNI visible.
desktop() {
  local system=$1 prefix="$WORK/$1/prefix" out="$WORK/desktop/$1"
  : "${JAVA_HOME:=$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")}"
  build_target "$system"
  mkdir -p "$out"
  local sources=("$here/jni/jni.c" "$here/jni/desktop.c")
  local libraries=(
    "$prefix/lib/libmeowerbridge.a" "$prefix/lib/libbaresip.a" "$prefix/lib/libre.a"
    "$prefix/lib/libssl.a" "$prefix/lib/libcrypto.a" "$prefix/lib/libopus.a" "$prefix/lib/libg722.a"
  )
  local flags=(-shared -std=c11 -O2 -Wall -Wextra -Werror -I"$here/include" -I"$JAVA_HOME/include")
  case $system in
    linux)
      cc "${flags[@]}" -D_GNU_SOURCE -s -fPIC -fvisibility=hidden -I"$JAVA_HOME/include/linux" \
        "${sources[@]}" "$here/jni/devices_linux.c" -o "$out/libmeowersip.so" \
        -Wl,--no-undefined -Wl,--exclude-libs,ALL "${libraries[@]}" -lpulse -lz -lpthread -ldl -lm -lresolv
      ;;
    macos)
      clang "${flags[@]}" -arch arm64 "-mmacosx-version-min=$MACOS_MIN" -I"$JAVA_HOME/include/darwin" \
        "${sources[@]}" "$here/jni/devices_macos.c" -o "$out/libmeowersip.dylib" \
        -Wl,-exported_symbol,_JNI_OnLoad -Wl,-exported_symbol,'_Java_*' "${libraries[@]}" -lz -lresolv \
        -framework CoreFoundation -framework CoreAudio -framework AudioToolbox -framework SystemConfiguration
      ;;
    windows)
      # Java's own header for Windows only differs in how a function is made visible.
      "$MINGW-gcc" "${flags[@]}" -s '-DJNIEXPORT=__declspec(dllexport)' -I"$JAVA_HOME/include/linux" \
        "${sources[@]}" "$here/jni/devices_windows.c" -o "$out/meowersip.dll" \
        -static "${libraries[@]}" -lole32 -lwinmm -lws2_32 -liphlpapi -lcrypt32 -ldbghelp -lqwave -ldwmapi -lpthread
      ;;
  esac
  ls -l "$out"
}

case ${1:-} in
  host) fetch_all; build_target host; smoke_test ;;
  xcframework) fetch_all; xcframework ;;
  android) fetch_all; android ;;
  desktop)
    fetch_all
    if [ "$(uname)" = Darwin ]; then desktop macos; else desktop linux; fi
    ;;
  windows) fetch_all; desktop windows ;;
  *) echo "usage: $0 host|xcframework|android|desktop|windows" >&2; exit 2 ;;
esac
