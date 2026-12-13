set -eu
bin="${ANDROID_NDK_HOME:?}/toolchains/llvm/prebuilt/${NDK_HOST:-darwin-x86_64}/bin"
for spec in arm64-v8a:aarch64-linux-android armeabi-v7a:armv7a-linux-androideabi x86:i686-linux-android x86_64:x86_64-linux-android; do
 "$bin/${spec#*:}26-clang" -std=c11 -O2 -Wall -Werror -fPIC -shared -Wl,-z,max-page-size=16384,-s,-soname,libtraceprobe.so app/src/main/cpp/traceprobe.c -o "app/src/main/jniLibs/${spec%:*}/libtraceprobe.so"
done
