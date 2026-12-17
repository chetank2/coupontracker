"""Verify native coverage and Android page layout on the final universal APK."""
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import zipfile

ABIS = {"armeabi-v7a": 40, "arm64-v8a": 183, "x86_64": 62}
COMMON = {"libtess.so", "liblept.so", "libjpgt.so", "libpngt.so",
          "libbarhopper_v3.so", "libmlkit_google_ocr_pipeline.so",
          "libimage_processing_util_jni.so", "libllm_inference_engine_jni.so",
          "libtensorflowlite_jni.so", "libsurface_util_jni.so", "libmlc_llm_android.so"}
SYSTEM = set("libc.so libdl.so libm.so liblog.so libandroid.so libjnigraphics.so libz.so "
             "libEGL.so libGLESv2.so libGLESv3.so libmediandk.so libvulkan.so libOpenSLES.so".split())


def layout_errors(report, page):
    loads, relro = [], []
    for line in report.splitlines():
        fields = line.split()
        if fields and fields[0] in ("LOAD", "GNU_RELRO"):
            offset, start, size, align = (int(fields[i], 16) for i in (1, 2, 5, -1))
            if fields[0] == "LOAD":
                if align < page or (offset - start) % page:
                    yield "invalid PT_LOAD alignment or congruence"
                loads.append((start, start + size, "W" in line))
            else:
                relro.append((start, start + size))
    if not loads or len(relro) != 1:
        yield "missing load or GNU_RELRO"
    for start, end in relro:
        for lo, hi, writable in loads:
            if end % page and writable and lo < (end + page - 1) // page * page and hi > end:
                yield "RELRO shares a page with writable data"


def check(apk, sdk):
    ndk = sdk / "ndk/27.0.12077973/toolchains/llvm/prebuilt"
    reader = next(ndk.glob("*/bin/llvm-readelf*"))
    align = next((sdk / "build-tools").glob("3[5-9].*/zipalign"))
    subprocess.run([align, "-c", "-P", "16", "4", apk], check=True)
    with tempfile.TemporaryDirectory() as tmp, zipfile.ZipFile(apk) as z:
        libs = [n for n in z.namelist() if n.startswith("lib/") and n.endswith(".so")]
        if {n.split("/")[1] for n in libs} != set(ABIS):
            yield "incorrect ABI set"
        for abi, machine in ABIS.items():
            members = [n for n in libs if n.startswith(f"lib/{abi}/")]
            names = {Path(n).name for n in members}
            page = 4096 if abi == "armeabi-v7a" else 16384
            required = COMMON if page == 4096 else COMMON | {"liblitertlm_jni.so"}
            if required - names:
                yield f"{abi}: missing {sorted(required - names)}"
            for name in members:
                if z.getinfo(name).compress_type != zipfile.ZIP_STORED:
                    yield f"{name}: compressed"
                data = z.read(name)
                if int.from_bytes(data[18:20], "little") != machine:
                    yield f"{name}: wrong ELF architecture"
                path = Path(tmp) / "check.so"
                path.write_bytes(data)
                report = subprocess.check_output([reader, "-lW", "-d", path], text=True)
                for error in set(layout_errors(report, page)):
                    yield f"{name}: {error}"
                missing = set(re.findall(r"Shared library: \[([^\]]+)\]", report)) - SYSTEM - names
                if missing:
                    yield f"{name}: missing {sorted(missing)}"
            print(f"{abi}: {len(names)} libraries, {page} byte pages")


if __name__ == "__main__":
    errors = list(check(sys.argv[1], Path(os.environ["ANDROID_HOME"])))
    if errors:
        sys.exit("\n".join(errors))
