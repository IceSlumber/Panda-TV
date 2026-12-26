param([string]$Ndk="$PSScriptRoot/android-ndk-r27d",[string]$Include="$PSScriptRoot/src/main/cpp/include")
$ErrorActionPreference="Stop"
$bin="$Ndk/toolchains/llvm/prebuilt/windows-x86_64/bin"
foreach($abi in "arm64-v8a","armeabi-v7a"){
 $target=if($abi -eq "arm64-v8a"){"aarch64-linux-android23"}else{"armv7a-linux-androideabi23"}
 $dir="$PSScriptRoot/src/main/jniLibs/$abi"
 & "$bin/clang++.exe" "--target=$target" -std=c++17 -shared -fPIC -O2 -fno-exceptions -fno-rtti -nostdlib++ -fvisibility=hidden "-I$Include" "$PSScriptRoot/src/main/cpp/grid.cpp" "-L$dir" -lavformat -lavcodec -lavutil -lswscale -ljnigraphics "-Wl,-z,max-page-size=16384,-z,defs,-soname,libgrid.so" -s -o "$dir/libgrid.so"
 if($LASTEXITCODE){throw "compile $abi"}
}
