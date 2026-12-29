#!/usr/bin/env bash
# Builds the SIP engine (libre + baresip + OpenSSL + Opus + libg722) from pinned sources.
#
#   engine/build.sh host          build for this machine and run the smoke test
#   engine/build.sh xcframework   macOS only: iPhone + simulator XCFramework
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
# shellcheck source=versions.lock
source "$here/versions.lock"

WORK=${MEOWER_ENGINE_WORK:-$here/build}
IOS_MIN=26.0
JOBS=$( (command -v nproc >/dev/null && nproc) || sysctl -n hw.ncpu )

# audiounit is Apple's audio driver, so it is only added for iOS.
# "libg722" is used on purpose: the "g722" module would pull in spandsp (LGPL).
MODULES="g711 libg722 opus auconv auresamp srtp dtls_srtp ice stun turn mwi netroam"

fetch() {
  local name=$1 repo=$2 commit=$3 dir="$WORK/src/$1"
  if [ ! -d "$dir/.git" ]; then
    git init -q "$dir"
    git -C "$dir" remote add origin "$repo"
  fi
  git -C "$dir" fetch -q --depth 1 origin "$commit"
  git -C "$dir" checkout -q --detach "$commit"
  [ "$(git -C "$dir" rev-parse HEAD)" = "$commit" ] || { echo "$name: wrong commit" >&2; exit 1; }
}

fetch_all() {
  mkdir -p "$WORK/src"
  fetch re "$RE_REPO" "$RE_COMMIT"
  fetch baresip "$BARESIP_REPO" "$BARESIP_COMMIT"
  fetch openssl "$OPENSSL_REPO" "$OPENSSL_COMMIT"
  fetch opus "$OPUS_REPO" "$OPUS_COMMIT"
  fetch libg722 "$LIBG722_REPO" "$LIBG722_COMMIT"
}

# configure <log file> <cmake arguments...>: quiet when it works, shows everything when it fails.
configure() {
  local log=$1
  shift
  cmake "$@" >"$log" 2>&1 || { cat "$log" >&2; echo "configure failed: $log" >&2; exit 1; }
}

# build_target <host|iphoneos|iphonesimulator>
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
    host) ;;
    iphoneos | iphonesimulator)
      modules="audiounit $modules"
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
}

smoke_test() {
  local prefix="$WORK/host/prefix"
  echo "== smoke test"
  cc -std=c11 -Wall -Wextra -Werror -D_GNU_SOURCE "$here/smoke/smoke.c" -o "$WORK/host/smoke" \
    -I"$prefix/include" -I"$prefix/include/re" \
    "$prefix/lib/libbaresip.a" "$prefix/lib/libre.a" "$prefix/lib/libssl.a" \
    "$prefix/lib/libcrypto.a" "$prefix/lib/libopus.a" "$prefix/lib/libg722.a" \
    -lz -lpthread -ldl -lm -lresolv
  (cd "$WORK/host" && ./smoke)
}

xcframework() {
  local out="$WORK/MeowerSIPEngine.xcframework" args=()
  for target in iphoneos iphonesimulator; do
    build_target "$target"
    local prefix="$WORK/$target/prefix" pack="$WORK/$target/pack"
    rm -rf "$pack"
    mkdir -p "$pack/Headers/CBaresip"
    cp -R "$prefix/include/re" "$pack/Headers/CBaresip/re"
    cp "$prefix/include/baresip.h" "$pack/Headers/CBaresip/"
    cp "$here/include/meower_engine.h" "$here/include/module.modulemap" "$pack/Headers/CBaresip/"
    libtool -static -o "$pack/libmeowersip.a" \
      "$prefix/lib/libbaresip.a" "$prefix/lib/libre.a" "$prefix/lib/libssl.a" \
      "$prefix/lib/libcrypto.a" "$prefix/lib/libopus.a" "$prefix/lib/libg722.a"
    args+=(-library "$pack/libmeowersip.a" -headers "$pack/Headers")
  done
  rm -rf "$out"
  xcodebuild -create-xcframework "${args[@]}" -output "$out"
  echo "built $out"
}

case ${1:-} in
  host) fetch_all; build_target host; smoke_test ;;
  xcframework) fetch_all; xcframework ;;
  *) echo "usage: $0 host|xcframework" >&2; exit 2 ;;
esac
