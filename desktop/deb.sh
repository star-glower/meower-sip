#!/usr/bin/env bash
# Repacks the .deb so that it installs on more than the system it was built on: jpackage asks for
# every library under the name it has there, and gives up where there is no desktop menu.
#   desktop/deb.sh <from.deb> <to.deb>
set -euo pipefail

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
dpkg-deb -R "$1" "$work/p"

# Everything the programs load that is not in the package, and who has it on Debian and Ubuntu.
declare -A packages=(
  [ld-linux-x86-64.so.2]="libc6 (>= 2.35)" [libc.so.6]="libc6 (>= 2.35)" [libm.so.6]="libc6 (>= 2.35)"
  [libdl.so.2]="libc6 (>= 2.35)" [libpthread.so.0]="libc6 (>= 2.35)" [librt.so.1]="libc6 (>= 2.35)"
  [libgcc_s.so.1]="libgcc-s1" [libstdc++.so.6]="libstdc++6" [libz.so.1]="zlib1g"
  [libGL.so.1]="libgl1" [libX11.so.6]="libx11-6" [libXext.so.6]="libxext6" [libXi.so.6]="libxi6"
  [libXrender.so.1]="libxrender1" [libXtst.so.6]="libxtst6"
  [libfontconfig.so.1]="libfontconfig1" [libfreetype.so.6]="libfreetype6"
  [libasound.so.2]="libasound2t64 | libasound2" [libpulse.so.0]="libpulse0"
)
{ find "$work/p/opt" -type f \( -name '*.so*' -o -perm -u+x \) -exec objdump -p {} + 2>/dev/null || true; } |
  awk '$1 == "NEEDED" { print $2 }' | sort -u >"$work/needed"
[ -s "$work/needed" ]
# Fonts are looked for while running; the menu entry is made by xdg-utils.
{
  echo "xdg-utils"
  echo "libfontconfig1"
  while read -r library; do
    [ -z "$(find "$work/p/opt" -name "$library" -print -quit)" ] || continue
    [ -n "${packages[$library]:-}" ] || { echo "error: which package has $library?" >&2; exit 1; }
    echo "${packages[$library]}"
  done <"$work/needed"
} | sort -u | paste -sd, | sed 's/,/, /g' >"$work/depends"

sed -i "s/^Depends:.*/Depends: $(cat "$work/depends")/; s/^Section:.*/Section: comm/" "$work/p/DEBIAN/control"
sed -i 's/^\(xdg-desktop-menu .*\)$/\1 || true/' "$work/p/DEBIAN/postinst" "$work/p/DEBIAN/prerm"
grep -q '|| true' "$work/p/DEBIAN/postinst"
dpkg-deb --root-owner-group -b "$work/p" "$2"
dpkg-deb -f "$2" Package Version Depends
