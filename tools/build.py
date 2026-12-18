#!/usr/bin/env python3
"""Offline Java 25 build. Uses the unobfuscated 26.2 client and dependencies already in Modrinth."""
import argparse
import hashlib
import io
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import zipfile

ROOT = Path(__file__).resolve().parents[1]
BUILD = ROOT / "build"
MC = "26.2"
VERSION = "26.2-0.19.5"
RESOURCES = ROOT / "src/main/resources"
MOD = json.loads((RESOURCES / "fabric.mod.json").read_text())
JAR = BUILD / "libs" / f"skymargin-{MOD['version']}-mc{MC}.jar"
ZSTD = ROOT / "vendor/zstd-jni-1.6.0-2.jar"
ZSTD_DIGEST = "871954b8a6e9382a7163f2c54ea1d05996942440b3899a3cbb6c972506d7c570"


def bundled_zstd():
    """Like Loom's include, add Fabric metadata so the loader can discover a plain library JAR."""
    data = ZSTD.read_bytes()
    if hashlib.sha256(data).hexdigest() != ZSTD_DIGEST:
        sys.exit("Unexpected zstd-jni checksum")
    lib = io.BytesIO(data)
    with zipfile.ZipFile(lib, "a") as archive:
        meta = {"schemaVersion": 1, "id": "com_github_luben_zstd-jni", "version": "1.6.0-2",
                "name": "zstd-jni", "license": "BSD-2-Clause", "custom": {"fabric-loom:generated": True}}
        archive.writestr(zipfile.ZipInfo("fabric.mod.json"), json.dumps(meta))
    return lib.getvalue()


def modrinth():
    if sys.platform == "darwin":
        base = Path.home() / "Library/Application Support"
    elif sys.platform == "win32":
        base = Path(os.environ["APPDATA"])
    else:
        base = Path(os.getenv("XDG_CONFIG_HOME", Path.home() / ".config"))
    return Path(os.getenv("MODRINTH_HOME", base / "ModrinthApp"))


def java(tool):
    home = Path(os.getenv("JAVA_HOME", ROOT / ".local/jdk/Contents/Home"))
    binary = home / "bin" / (tool + (".exe" if os.name == "nt" else ""))
    if binary.is_file():
        return str(binary)
    found = shutil.which(tool)
    if not found:
        sys.exit("Set JAVA_HOME to a JDK 25 installation.")
    return found


def classpath(paths):
    return os.pathsep.join(map(str, paths))


def libraries():
    meta = modrinth() / "meta"
    folder = meta / "versions" / VERSION
    definition = folder / f"{VERSION}.json"
    client = folder / f"{VERSION}.jar"
    if not (definition.is_file() and client.is_file()):
        sys.exit(f"Install and launch Minecraft {MC} + Fabric 0.19.5 in Modrinth, or set MODRINTH_HOME.")
    version = json.loads(definition.read_text())
    deps = [client]
    for lib in version["libraries"]:
        group, name, ver, *classifier = lib["name"].split(":")
        stem = "-".join([name, ver, *classifier]) + ".jar"
        artifact = Path(group.replace(".", "/")) / name / ver / stem
        location = meta / "libraries" / lib.get("downloads", {}).get("artifact", {}).get("path", artifact)
        if location.is_file():
            deps.append(location)
    return version, deps


def fabric_api():
    if "FABRIC_API_JAR" in os.environ:
        return Path(os.environ["FABRIC_API_JAR"])
    jars = sorted((modrinth() / "profiles").glob(f"*/mods/fabric-api-0.161.0+{MC}.jar"))
    if not jars:
        sys.exit(f"Set FABRIC_API_JAR to the path to Fabric API 0.161.0+{MC}.")
    return jars[0]


def compile_sources(sources, target, cp):
    target.mkdir(exist_ok=True, parents=True)
    subprocess.run([java("javac"), "-encoding", "UTF-8", "--release", "25", "-proc:none",
                    "-Xlint:all,-processing,-classfile", "-d", str(target), "-classpath", classpath(cp),
                    *map(str, sorted(sources.rglob("*.java")))], check=True, cwd=ROOT)


def check_client(archive):
    """Reject game controls in the built market client, including stale compiled classes."""
    meta = json.loads(archive.read("fabric.mod.json"))
    if meta.get("environment") != "client" or meta.get("mixins"):
        raise ValueError("Expected a client-only mod with no mixins")
    forbidden = (
        b"sendCommand", b"sendUnsignedCommand", b"sendChat", b"sendPacket",
        b"Serverbound", b"handleInventoryMouseClick", b"handleContainerInput",
        b"MultiPlayerGameMode", b"net/minecraft/client/gui/screens/inventory/",
        b"org/spongepowered/asm/mixin",
        b"net/minecraft/client/multiplayer/ClientPacketListener", b"java/awt/Robot",
    )
    for name in archive.namelist():
        if name.endswith(".mixins.json"):
            raise ValueError(f"Unexpected mixin config {name}")
        if name.startswith("hk/skymargin/") and name.endswith(".class"):
            data = archive.read(name)
            for marker in forbidden:
                if marker in data:
                    raise ValueError(f"Unexpected game control reference {marker!r} in {name}")


def package(classes):
    JAR.parent.mkdir(exist_ok=True, parents=True)
    with zipfile.ZipFile(JAR, "w") as jar:
        jar.writestr(zipfile.ZipInfo("META-INF/jars/" + ZSTD.name), bundled_zstd())
        for base in (RESOURCES, classes):
            for f in sorted(base.rglob("*")):
                if f.is_file() and f.suffix in {".class", ".json", ".txt", ".png"}:
                    item = zipfile.ZipInfo(f.relative_to(base).as_posix(), (2026, 1, 1, 0, 0, 0))
                    item.external_attr = 0o644 << 16
                    jar.writestr(item, f.read_bytes(), compress_type=zipfile.ZIP_DEFLATED)
    with zipfile.ZipFile(JAR) as archive:
        check_client(archive)
    digest = hashlib.sha256(JAR.read_bytes()).hexdigest()
    Path(str(JAR) + ".sha256").write_text(f"{digest}  {JAR.name}\n")
    print(JAR.relative_to(ROOT), digest, flush=True)


def build():
    _, cp = libraries()
    cp.append(ZSTD)
    api = BUILD / "api"
    api.mkdir(exist_ok=True, parents=True)
    with zipfile.ZipFile(fabric_api()) as archive:
        for name in archive.namelist():
            if name.startswith("META-INF/jars/") and name.endswith(".jar"):
                path = api / Path(name).name
                path.write_bytes(archive.read(name))
                cp.append(path)
    classes = BUILD / "classes"
    if classes.exists():
        shutil.rmtree(classes)
    compile_sources(ROOT / "src/main/java", classes, cp)
    package(classes)
    return [JAR, *cp]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=("build", "test", "preview", "live"), nargs="?", default="test")
    parser.add_argument("args", nargs="*")
    options = parser.parse_args()
    cp = build()
    if options.action == "build":
        return
    tests = BUILD / "test-classes"
    if tests.exists():
        shutil.rmtree(tests)
    compile_sources(ROOT / "src/test/java", tests, cp)
    subprocess.run([java("java"), "-ea", "--enable-native-access=ALL-UNNAMED", "-cp", classpath([tests, *cp]), "hk.skymargin.Tests",
                    options.action, *options.args], check=True, cwd=ROOT)


if __name__ == "__main__":
    try:
        main()
    except subprocess.CalledProcessError as failure:
        sys.exit(failure.returncode)
