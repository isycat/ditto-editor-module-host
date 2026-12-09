#!/usr/bin/env bash
# Builds skiko's native bridges and Skia into one DLL for Windows x64, with MSVC's ABI (Skia's prebuilt libraries
# are MSVC's): Kotlin/Native's mingwX64 programs call its C functions, which every Windows compiler calls alike.
# Run on Windows in a shell that has MSVC's environment (vcvars64), with LLVM's clang-cl, lld-link and llvm-nm.
# Arguments: skiko's source root (its `skiko` directory), Skia's unpacked prebuilt directory, the output directory.
set -euo pipefail
# Git Bash leaves arguments as they are: flags that begin with / are not paths.
export MSYS_NO_PATHCONV=1 MSYS2_ARG_CONV_EXCL="*"
skiko=$1
skia=$2
out=$3
mkdir -p "$out/obj"

defines=(
    -DSK_ALLOW_STATIC_GLOBAL_INITIALIZERS=1 -DSK_FORCE_DISTANCE_FIELD_TEXT=0 -DSK_GAMMA_APPLY_TO_A8 -DSK_GAMMA_SRGB
    -DSK_SCALAR_TO_FLOAT_EXCLUDED -DSK_SUPPORT_GPU=1 -DSK_GANESH -DSK_GL -DSK_SHAPER_HARFBUZZ_AVAILABLE
    -DSK_UNICODE_AVAILABLE -DSK_SHAPER_UNICODE_AVAILABLE -DSK_SUPPORT_OPENCL=0 -DSK_USING_THIRD_PARTY_ICU
    -DU_DISABLE_RENAMING=0 -DU_DISABLE_VERSION_SUFFIX=1 -DU_HAVE_LIB_SUFFIX=1 -DU_LIB_SUFFIX_C_NAME=_skiko -DNDEBUG
    -DSK_BUILD_FOR_WIN -D_CRT_SECURE_NO_WARNINGS -D_HAS_EXCEPTIONS=0 -DWIN32_LEAN_AND_MEAN -DNOMINMAX
)
includes=()
for dir in "" include include/core include/gpu include/effects include/pathops include/utils include/codec include/svg \
    modules/jsonreader modules/skottie/include modules/skparagraph/include modules/skshaper/include \
    modules/skunicode/include modules/sksg/include modules/svg/include third_party/externals/harfbuzz/src \
    third_party/icu third_party/externals/icu/source/common src/gpu; do
    includes+=("-I$skia/$dir")
done
includes+=("-I$skiko/src/nativeJsMain/cpp" "-I$skiko/src/commonMain/cpp/common/include")

sources=$(find "$skiko/src/commonMain/cpp/common" "$skiko/src/nativeJsMain/cpp" -name '*.cc' -o -name '*.cpp' | sort)
echo "$(echo "$sources" | wc -l) sources"
export CL_ARGS="/nologo /c /O2 /std:c++20 /utf-8 /GR- /MT /EHs-c- ${defines[*]} ${includes[*]}"
echo "$sources" | xargs -P "$(nproc)" -I{} bash -c 'src="{}"; obj="'"$out"'/obj/$(echo "$src" | md5sum | cut -c1-12)-$(basename "${src%.*}").obj"; clang-cl.exe $CL_ARGS "/Fo$obj" "$src" || { echo "FAILED $src"; exit 255; }'

# The DLL exports what skiko's Kotlin binds by name (@ExternalSymbolName, @SymbolName) and the bridges define.
grep -rhoE '@(ExternalSymbolName|SymbolName)\("[^"]+"\)' "$skiko/src/commonMain/kotlin" "$skiko/src/nativeJsMain/kotlin" \
    "$skiko/src/nativeMain/kotlin" | sed -E 's/.*\("([^"]+)"\)/\1/' | sort -u > "$out/wanted.txt"
libdir=$(ls -d "$skia"/out/Release-windows-x64)
# ICU's functions skiko calls by name (uloc_*_skiko) are Skia's ICU library's.
llvm-nm.exe --defined-only --extern-only --format=just-symbols "$out"/obj/*.obj "$libdir/icu.lib" 2>/dev/null | sort -u > "$out/defined.txt"
comm -12 "$out/wanted.txt" "$out/defined.txt" > "$out/exported.txt"
echo "$(wc -l < "$out/wanted.txt") names bound, $(wc -l < "$out/exported.txt") defined by the bridges; bound but not defined:"
comm -23 "$out/wanted.txt" "$out/defined.txt" | head -50
{ echo "LIBRARY skiko-windows-x64"; echo "EXPORTS"; sed 's/^/    /' "$out/exported.txt"; } > "$out/skiko-windows-x64.def"

skialibs=$(ls "$libdir"/*.lib | grep -v -E 'dawn|graphite|d3d12allocator|spirv_cross')
lld-link.exe /nologo /DLL /OUT:"$out/skiko-windows-x64.dll" /IMPLIB:"$out/skiko-windows-x64.lib" /DEF:"$out/skiko-windows-x64.def" \
    "$out"/obj/*.obj $skialibs opengl32.lib user32.lib gdi32.lib advapi32.lib ole32.lib shell32.lib shlwapi.lib dwmapi.lib \
    propsys.lib shcore.lib usp10.lib d3d12.lib dxgi.lib d3dcompiler.lib dwrite.lib fontsub.lib
cp "$libdir/icudtl.dat" "$out/"
ls -la "$out"/*.dll "$out"/*.lib "$out"/*.dat
