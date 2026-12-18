param(
    [string]$NdkDir = "D:\Android\Sdk\ndk\27.2.12479018",
    [string]$PackageName = "com.glwarp.app"
)

$ErrorActionPreference = "Stop"

$repoRoot = Split-Path -Parent $PSScriptRoot
$goSrcDir = Join-Path $repoRoot "tunnel\tools\libwg-go"
$jniLibsDir = Join-Path $repoRoot "tunnel\src\main\jniLibs"
$llvmBin = Join-Path $NdkDir "toolchains\llvm\prebuilt\windows-x86_64\bin"

if (-not (Test-Path $llvmBin)) {
    throw "NDK LLVM bin directory not found: $llvmBin"
}

$targets = @(
    @{ Abi = "arm64-v8a";   GoArch = "arm64"; GoArm = "";  Cc = "aarch64-linux-android26-clang.cmd" },
    @{ Abi = "armeabi-v7a"; GoArch = "arm";   GoArm = "7"; Cc = "armv7a-linux-androideabi26-clang.cmd" },
    @{ Abi = "x86_64";      GoArch = "amd64"; GoArm = "";  Cc = "x86_64-linux-android26-clang.cmd" },
    @{ Abi = "x86";         GoArch = "386";   GoArm = "";  Cc = "i686-linux-android26-clang.cmd" }
)

$origPath = $env:PATH
$env:PATH = "$llvmBin;$origPath"
$env:GOOS = "android"
$env:CGO_ENABLED = "1"
$env:CGO_CFLAGS = "-O2 -Wall -Werror -Wno-unused-function -Wno-deprecated-declarations"
$env:CGO_LDFLAGS = "-Wl,--build-id=none -Wl,-z,max-page-size=16384 -Wl,-soname=libwg-go.so"

$ldflags = "-X github.com/amnezia-vpn/amneziawg-go/v3/ipc.socketDirectory=/data/data/$PackageName/cache/amneziawg -buildid="

Push-Location $goSrcDir
try {
    foreach ($t in $targets) {
        $outDir = Join-Path $jniLibsDir $t.Abi
        if (-not (Test-Path $outDir)) {
            New-Item -ItemType Directory -Path $outDir -Force | Out-Null
        }
        $outFile = Join-Path $outDir "libwg-go.so"
        $headerFile = Join-Path $outDir "libwg-go.h"

        $env:GOARCH = $t.GoArch
        if ($t.GoArm) {
            $env:GOARM = $t.GoArm
        } else {
            Remove-Item Env:GOARM -ErrorAction SilentlyContinue
        }
        $env:CC = Join-Path $llvmBin $t.Cc

        Write-Output "Building $($t.Abi) ($($t.GoArch))..."
        go build -tags linux -ldflags="$ldflags" -trimpath -buildvcs=false -buildmode=c-shared -o $outFile .
        if ($LASTEXITCODE -ne 0) {
            throw "go build failed for $($t.Abi)"
        }
        if (Test-Path $headerFile) {
            Remove-Item $headerFile -Force
        }
        $sizeMb = [Math]::Round((Get-Item $outFile).Length / 1MB, 2)
        Write-Output "Built $($t.Abi): $outFile ($sizeMb MB)"
    }
} finally {
    Pop-Location
    $env:PATH = $origPath
    Remove-Item Env:GOOS -ErrorAction SilentlyContinue
    Remove-Item Env:GOARCH -ErrorAction SilentlyContinue
    Remove-Item Env:GOARM -ErrorAction SilentlyContinue
    Remove-Item Env:CGO_ENABLED -ErrorAction SilentlyContinue
    Remove-Item Env:CGO_CFLAGS -ErrorAction SilentlyContinue
    Remove-Item Env:CGO_LDFLAGS -ErrorAction SilentlyContinue
    Remove-Item Env:CC -ErrorAction SilentlyContinue
}
