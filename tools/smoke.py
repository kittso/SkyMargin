#!/usr/bin/env python3
"""Launch a separate Minecraft demo UI with only Fabric API, SkyMargin and an isolated test mod."""
import json
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import zipfile
import build

def main():
    work = build.ROOT / ".local"
    work.mkdir(exist_ok=True)
    run = Path(tempfile.mkdtemp(prefix="smoke-", dir=work))
    print("Smoke directory:", run, flush=True)
    mods = run / "mods"
    mods.mkdir()
    cp = build.build()
    classes = run / "harness"
    build.compile_sources(build.ROOT / "src/test/java", classes, cp)
    build.compile_sources(build.ROOT / "src/smoke/java", classes, [classes, *cp])
    with zipfile.ZipFile(mods / "screen-smoke.jar", "w") as jar:
        jar.writestr("fabric.mod.json", json.dumps({
            "schemaVersion": 1, "id": "screensmoke", "version": "1.0.0",
            "environment": "client", "depends": {"skymargin": "*"},
            "entrypoints": {"client": ["hk.skymargin.ScreenSmoke"]},
        }))
        for path in classes.rglob("*.class"):
            if path.name in ["Fixtures.class", "ScreenSmoke.class"] or path.name.startswith("Fixtures$"):
                jar.write(path, path.relative_to(classes).as_posix())
    api = build.fabric_api()
    if "pack" in sys.argv:
        # Copy only the other JARs, never accounts, instance configuration, saves or logs.
        for dep in api.parent.glob("*.jar"):
            if not dep.name.startswith("skymargin-"):
                shutil.copyfile(dep, mods / dep.name)
    else:
        shutil.copyfile(api, mods / api.name)
    shutil.copyfile(build.JAR, mods / build.JAR.name)
    (run / "options.txt").write_text(
        "onboardAccessibility:false\nguiScale:2\nlang:en_us\nfullscreen:false\n"
        "pauseOnLostFocus:false\nsoundCategory_master:0.0\nmaxFps:60\n")
    meta, deps = build.libraries()
    jvm = ["-Xmx3072m", "-Xms256m", "-Djava.awt.headless=true", "--enable-native-access=ALL-UNNAMED",
           "--sun-misc-unsafe-memory-access=allow", "-Dlog4j2.formatMsgNoLookups=true",
           "-Dhttps.proxyHost=127.0.0.1", "-Dhttps.proxyPort=9",
           "-Dhttp.proxyHost=127.0.0.1", "-Dhttp.proxyPort=9",
           "-Duser.home=" + str(run), "-Djava.io.tmpdir=" + str(run)]
    if sys.platform == "darwin":
        jvm.append("-XstartOnFirstThread")
    if "snapshot" in sys.argv:
        jvm.append("-Dskymargin.data=" + str(build.ROOT / ".local/data"))
        cache = work / "research-cache"
        if cache.is_dir():
            shutil.copytree(cache, run / "config/skymargin-history")
    fullscan = "auctions" in sys.argv
    research = "research" in sys.argv
    calendar = "calendar" in sys.argv
    portfolio = "portfolio" in sys.argv
    world = "world" in sys.argv or fullscan or research or calendar or portfolio
    if portfolio:
        jvm.append("-Dskymargin.portfolio=true")
    if calendar:
        jvm.append("-Dskymargin.calendar=true")
    if fullscan:
        jvm.append("-Dskymargin.fullscan=true")
    if world:
        hosts = "localhost|127.*|api.hypixel.net"
        if research:
            jvm.append("-Dskymargin.research=true")
        if research or calendar or portfolio:
            hosts += "|api.skyah.net|skytrack.twango.dev"
        jvm.extend(["-Dskymargin.world=true", "-Dhttp.nonProxyHosts=" + hosts])
    jre = build.java("java")
    if "pack" in sys.argv and sys.platform == "darwin":
        runtimes = sorted((build.modrinth() / "meta/java_versions").glob("zulu25*/Contents/Home/bin/java"))
        if runtimes:
            jre = str(runtimes[-1])
    args = [jre, *jvm, "-cp", build.classpath(deps), meta["mainClass"],
            "--demo", "--version", build.MC, "--gameDir", str(run),
            "--assetsDir", str(build.modrinth() / "meta/assets"), "--assetIndex", meta["assetIndex"]["id"],
            "--username", "Demo", "--uuid", "00000000000000000000000000000001", "--accessToken", "0",
            "--width", "720", "--height", "404"]
    log = run / "smoke.log"
    with log.open("w") as output:
        result = subprocess.run(args, cwd=run, stdout=output, stderr=subprocess.STDOUT, timeout=530 if research or calendar or portfolio else 245 if fullscan else 150)
    if result.returncode or not (run / "passed.txt").exists():
        lines = log.read_text(errors="replace").splitlines()
        print("\n".join(s for s in lines if "ScreenSmoke" in s or "Error:" in s or "Caused by" in s)[-2400:])
        sys.exit("UI test failed")
    frames = list((run / "screenshots").glob("*.png"))
    if len(frames) != (11 if fullscan else 10 if world else 8) + (12 if research else 0) + (14 if calendar else 0) + (22 if portfolio else 0):
        sys.exit(f"Unexpected screenshot count, found {len(frames)}")
    print("\n".join(s for s in log.read_text(errors="replace").splitlines() if "ScreenSmoke" in s))
    print("Screenshots:", run / "screenshots")

if __name__ == "__main__":
    main()
