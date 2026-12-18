#!/usr/bin/env python3
"""Run the offline checks and build local distribution files. No network or installation."""
import hashlib
import json
from pathlib import Path
import re
import shutil
import subprocess
import sys
import zipfile

import build


def contents(root):
    """Select project sources explicitly, even when the workspace contains other projects."""
    docs = ["README.md", "README.zh-HK.md", "CONTRIBUTING.md", "THIRD_PARTY.md",
            "docs/INSTALL.txt", ".gitignore"]
    return [
        *(root / name for name in docs),
        *sorted((root / "src").rglob("*.java")),
        *sorted(p for p in build.RESOURCES.rglob("*") if p.suffix in {".json", ".txt", ".png"}),
        *sorted((root / "tools").glob("*.py")),
        *sorted((root / "docs").glob("*.png")),
        build.ZSTD,
    ]


def write_zip(dest, entries):
    with zipfile.ZipFile(dest, "w") as z:
        for name, data in entries:
            entry = zipfile.ZipInfo(name, (2026, 1, 1, 0, 0, 0))
            entry.external_attr = 0o100644 << 16
            z.writestr(entry, data, compress_type=zipfile.ZIP_DEFLATED)
    with zipfile.ZipFile(dest) as z:
        assert z.testzip() is None and len(z.namelist()) == len(set(z.namelist()))


def check_jar(root):
    with zipfile.ZipFile(build.JAR) as jar:
        build.check_client(jar)
        assert jar.testzip() is None
        meta = json.loads(jar.read("fabric.mod.json"))
        assert meta["id"] == "skymargin" and meta == build.MOD
        assert jar.read(meta["icon"]).startswith(b"\x89PNG\r\n\x1a\n")
        for required in ("hk/skymargin/SkyMargin.class", "hk/skymargin/Performance.class",
                         "skymargin/guide.json", "META-INF/licenses/neu-repo.txt",
                         "META-INF/licenses/zstd-jni.txt", "META-INF/licenses/zstd.txt"):
            assert required in jar.namelist(), required
        assert len(jar.namelist()) == len(set(jar.namelist()))
        for name in jar.namelist():
            if name.startswith("hk/skymargin/"):
                owner = Path(name).stem.split("$")[0]
                assert name.endswith(".class") and (root / "src/main/java" / Path(name).parent / (owner + ".java")).is_file()
            elif name == "META-INF/jars/" + build.ZSTD.name:
                assert jar.read(name) == build.bundled_zstd()
            else:
                assert (build.RESOURCES / name).is_file()


def check_docs(root, paths):
    for path in paths:
        assert path.is_file() and not path.is_symlink() and root in path.resolve().parents, path
        if path.suffix != ".md":
            continue
        text = path.read_text(encoding="utf-8")
        if path.name.startswith("README"):
            assert f"/releases/download/v{build.MOD['version']}/{build.JAR.name}" in text
        for dest in re.findall(r'(?:\]\(|(?:src|href)=")([^)"\s]+)', text):
            if not dest.startswith(("https://", "#")):
                assert root / dest.split("#")[0] in paths, (path, dest)
    assert build.JAR.name in (root / "docs/INSTALL.txt").read_text(encoding="utf-8")


def main():
    if not __debug__:
        sys.exit("Re-run without -O to enable package checks.")
    root = build.ROOT
    subprocess.run([sys.executable, str(root / "tools/build.py"), "test"], cwd=root, check=True)
    check_jar(root)
    files = contents(root)
    check_docs(root, files)
    release = root / "release"
    release.mkdir(exist_ok=True)
    binary = release / build.JAR.name
    shutil.copyfile(build.JAR, binary)
    sources = release / (binary.stem + "-source.zip")
    write_zip(sources, (("SkyMargin/" + p.relative_to(root).as_posix(), p.read_bytes()) for p in files))
    share = release / f"SkyMargin-{build.MOD['version']}-MC{build.MC}-Fabric.zip"
    guide = (root / "docs/INSTALL.txt").read_text(encoding="utf-8")
    write_zip(share, [("START-HERE.txt", guide.replace("\n", "\r\n").encode("utf-8-sig")),
                      (binary.name, binary.read_bytes())])
    with zipfile.ZipFile(share) as z:
        assert z.namelist() == ["START-HERE.txt", binary.name]
        assert z.read(binary.name) == binary.read_bytes()
    checks = [f"{hashlib.sha256(p.read_bytes()).hexdigest()}  {p.name}" for p in (binary, share, sources)]
    (release / "SHA256SUMS.txt").write_text("\n".join(checks) + "\n", encoding="utf-8")
    print("\n".join(checks))


if __name__ == "__main__":
    main()
