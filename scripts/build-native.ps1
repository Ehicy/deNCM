# deNCM native build script (ASCII-only, do NOT add non-ASCII comments here)
# Why not CMake/Ninja: the sandbox blocks child-process output pipes, which makes
# cmake/ninja hang when they spawn clang. This script calls NDK clang directly.
# Output goes to app/src/main/jniLibs/<abi>/ and AGP packages it as-is
# (no externalNativeBuild needed; Android Studio side needs no CMake either).
param(
    [ValidateSet('arm64-v8a', 'x86_64')]
    [string[]]$Abis = @('arm64-v8a', 'x86_64'),
    [switch]$Clean
)

$ErrorActionPreference = 'Stop'
# native tools print benign warnings to stderr; do not treat stderr as a terminating error
$PSNativeCommandUseErrorActionPreference = $false
$root = Split-Path -Parent $PSScriptRoot                 # project root
$ndk = 'C:\Users\tingx\AppData\Local\Android\Sdk\ndk\28.2.13676358'
$llvmBin = "$ndk\toolchains\llvm\prebuilt\windows-x86_64\bin"
$sysroot = "$ndk\toolchains\llvm\prebuilt\windows-x86_64\sysroot"
$vendor = "$root\vendor\ncmdump\src"
$cc = "$llvmBin\clang.exe"
$cxx = "$llvmBin\clang++.exe"
$objDir = "$root\app\.native-obj"
$outRoot = "$root\app\src\main\jniLibs"
$apiLevel = 35   # NDK 28.2 max supported API; minSdk 36 falls back to 35 for compile (runs fine)

$targetMap = @{ 'arm64-v8a' = 'aarch64-linux-android'; 'x86_64' = 'x86_64-linux-android' }

# ---- sources ----
# ncmdump core (MIT, patched: TagLib stripped + accessors + missing includes)
$coreSrc = @(
    "$vendor\ncmcrypt.cpp",
    "$vendor\utils\aes.cpp",
    "$vendor\utils\cJSON.cpp",
    "$vendor\lib\libncmdump.cpp"
)
# app pipeline (transcode + tag writers), all pure C++17
$appSrc = @(
    "$root\app\src\main\cpp\id3_tag.cpp",
    "$root\app\src\main\cpp\flac_tag.cpp",
    "$root\app\src\main\cpp\wav_write.cpp",
    "$root\app\src\main\cpp\lame_encode.cpp",
    "$root\app\src\main\cpp\transcode.cpp"
)
$bridgeSrc = @("$root\app\src\main\cpp\native-lib.cpp")

# LAME 3.100 (LGPL) - separate shared lib for dynamic linking
$lameRoot = "$root\vendor\lame-3.100"
$lameNames = @('VbrTag.c','bitstream.c','encoder.c','fft.c','gain_analysis.c','id3tag.c',
               'lame.c','newmdct.c','presets.c','psymodel.c','quantize.c','quantize_pvt.c',
               'reservoir.c','set_get.c','tables.c','takehiro.c','util.c','vbrquantize.c',
               'version.c','mpglib_interface.c')
$lameSrc = $lameNames | ForEach-Object { "$lameRoot\libmp3lame\$_" }

# libFLAC 1.5.0 (BSD) - static into libdencm for universal software FLAC decode
$flacRoot = "$root\vendor\flac-1.5.0"
$flacSrc = Get-ChildItem "$flacRoot\src\libFLAC" -Filter '*.c' |
    Where-Object { $_.Name -notlike 'ogg_*' } | ForEach-Object { $_.FullName }

if ($Clean) { Remove-Item -Recurse -Force $objDir -ErrorAction SilentlyContinue }

$coreFlags = @(
    "--sysroot=$sysroot",
    '-std=c++17',
    '-fPIC',
    '-O2',
    '-g',
    '-DNCMDMP_NO_TAGLIB',
    "-I$vendor\include",
    "-I$vendor\lib"
)

$lameCFlags = @(
    "--sysroot=$sysroot",
    '-fPIC',
    '-O2',
    '-DNDEBUG',
    '-w',   # upstream lame emits benign warnings; keep stderr empty (harness fails on any stderr)
    "-include$PSScriptRoot\lame-android-config.h",
    "-I$lameRoot\include"
)

$appFlags = @(
    "--sysroot=$sysroot",
    '-std=c++17',
    '-fPIC',
    '-O2',
    '-g',
    "-I$vendor\include",
    "-I$vendor\lib",
    "-I$lameRoot\include",
    "-I$flacRoot\include",
    "-I$flacRoot\src\libFLAC\include"
)

$flacCFlags = @(
    "--sysroot=$sysroot",
    '-fPIC',
    '-O2',
    '-w',
    "-include$PSScriptRoot\flac-config.h",
    "-I$flacRoot\include",
    "-I$flacRoot\src\libFLAC\include"
)

foreach ($abi in $Abis) {
    $triple = $targetMap[$abi]
    $outDir = "$outRoot\$abi"
    New-Item -ItemType Directory -Force -Path $outDir | Out-Null

    # ---- LAME ----
    $errFile = "$objDir\stderr.log"
    $lameObjs = @()
    foreach ($src in $lameSrc) {
        $o = Join-Path $objDir ($abi + '_lame_' + [IO.Path]::GetFileNameWithoutExtension($src) + '.o')
        New-Item -ItemType Directory -Force -Path (Split-Path $o) | Out-Null
        & $cc "--target=$triple$apiLevel" @lameCFlags -c $src -o $o 2> $errFile
        if ($LASTEXITCODE -ne 0) { Get-Content $errFile | ForEach-Object { Write-Host $_ }; throw "lame compile failed: $src ($abi)" }
        $lameObjs += $o
    }
    & $cc "--target=$triple$apiLevel" "--sysroot=$sysroot" -shared -fPIC `
        "-Wl,-soname,libmp3lame.so" -o "$outDir\libmp3lame.so" $lameObjs -lm 2> $errFile
    if ($LASTEXITCODE -ne 0) { Get-Content $errFile | ForEach-Object { Write-Host $_ }; throw "lame link failed: $abi" }
    Write-Host "OK: $outDir\libmp3lame.so"

    # ---- libFLAC (static, 直接并入 dencm) ----
    $flacObjs = @()
    foreach ($src in $flacSrc) {
        $o = Join-Path $objDir ($abi + '_flac_' + [IO.Path]::GetFileNameWithoutExtension($src) + '.o')
        New-Item -ItemType Directory -Force -Path (Split-Path $o) | Out-Null
        & $cc "--target=$triple$apiLevel" @flacCFlags -c $src -o $o 2> $errFile
        if ($LASTEXITCODE -ne 0) { Get-Content $errFile | ForEach-Object { Write-Host $_ }; throw "flac compile failed: $src ($abi)" }
        $flacObjs += $o
    }
    Write-Host "OK: flac objs $($flacObjs.Count)"

    # ---- dencm ----
    $objs = @()
    foreach ($src in ($coreSrc + $appSrc + $bridgeSrc)) {
        $o = Join-Path $objDir ($abi + '_' + [IO.Path]::GetFileNameWithoutExtension($src) + '.o')
        New-Item -ItemType Directory -Force -Path (Split-Path $o) | Out-Null
        $flags = $coreFlags
        if ($appSrc -contains $src) { $flags = $appFlags }
        & $cxx "--target=$triple$apiLevel" @flags -c $src -o $o 2> $errFile
        if ($LASTEXITCODE -ne 0) { Get-Content $errFile | ForEach-Object { Write-Host $_ }; throw "compile failed: $src ($abi)" }
        $objs += $o
    }
    # -nostdlib++ prevents auto-linking libc++_shared; link static libc++ instead.
    # libmp3lame.so is a runtime dependency (LGPL dynamic link).
    # -lmediandk: NDK media API (AMediaCodec/AMediaExtractor/AMEDIAFORMAT_KEY_*) lives in
    # libmediandk.so and MUST be linked explicitly - some ROMs (e.g. Honor) remove it
    # from the default namespace, causing dlopen failure + app crash at first native call.
    & $cxx "--target=$triple$apiLevel" "--sysroot=$sysroot" -shared -fPIC `
        "-Wl,-soname,libdencm.so" "-L$outDir" -o "$outDir\libdencm.so" ($objs + $flacObjs) `
        -nostdlib++ -lc++_static -lc++abi -llog -lmediandk -lmp3lame -lm 2> $errFile
    if ($LASTEXITCODE -ne 0) { Get-Content $errFile | ForEach-Object { Write-Host $_ }; throw "link failed: $abi" }
    Write-Host "OK: $outDir\libdencm.so"
}
Write-Host 'native build done.'
