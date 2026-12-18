"""Rebuild tess-two 9.1.0 JNI for flexible pages without changing its Java API."""
import hashlib
import os
from pathlib import Path
import subprocess
import sys
import tarfile
import tempfile
import zipfile

COMMIT = "02a95faf971e663a42f4419f3092eb9faeb33376"
DIGEST = "8ba0dd15396e7c9827084376aeae81617cb0a998a7b25bc657007009af712005"
ABIS = ("arm64-v8a", "x86_64", "armeabi-v7a")


def build(ndk, original, output):
    output.parent.mkdir(parents=True, exist_ok=True)
    cache = Path(os.getenv("GRADLE_USER_HOME", Path.home() / ".gradle")) / "caches/coupontracker"
    cache.mkdir(parents=True, exist_ok=True)
    archive = cache / f"{COMMIT}.tar.gz"
    with tempfile.TemporaryDirectory(dir=cache) as tmp:
        if not archive.exists():
            download = Path(tmp) / "source.tar.gz"
            subprocess.run(["curl", "-fsSL", "--retry", "2", "-o", download,
                            f"https://codeload.github.com/rmtheis/tess-two/tar.gz/{COMMIT}"], check=True)
            if hashlib.sha256(download.read_bytes()).hexdigest() != DIGEST:
                raise ValueError("Unexpected tess-two source archive")
            download.replace(archive)
        if hashlib.sha256(archive.read_bytes()).hexdigest() != DIGEST:
            raise ValueError(f"Corrupt tess-two archive: {archive}")
        with tarfile.open(archive) as source:
            source.extractall(tmp)  # exact hash-pinned upstream tree only
        root = Path(tmp) / f"tess-two-{COMMIT}/tess-two"
        subprocess.run([ndk / "ndk-build", "-j6", "APP_PLATFORM=android-24",
                        "APP_ABI=" + " ".join(ABIS), "APP_SUPPORT_FLEXIBLE_PAGE_SIZES=true"],
                       cwd=root, check=True, stdout=subprocess.DEVNULL)
        with zipfile.ZipFile(original) as src, zipfile.ZipFile(output, "w") as dst:
            for name in src.namelist():
                if name.startswith("jni/"):
                    if name.endswith(".so") and name.split("/")[1] in ABIS:
                        dst.writestr(src.getinfo(name), (root / "libs" / name[4:]).read_bytes())
                else:
                    dst.writestr(src.getinfo(name), src.read(name))


if __name__ == "__main__":
    build(*map(Path, sys.argv[1:]))
