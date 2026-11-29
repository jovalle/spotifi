#!/usr/bin/env python3
"""Build and apply the private SpotiFi Android Morphe bundle."""

import argparse
import hashlib
import os
import shutil
import subprocess
import tarfile
import tempfile
from pathlib import Path
from urllib.request import urlopen
from zipfile import ZipFile

SOURCE = Path(__file__).resolve().parent
OUTPUT = SOURCE.parent / "build" / "android"
UPSTREAM = "b2e5f01b62e9d061aa7a7a8e8be6750b4e43a67b"
STOCK_HASH = "997b1abe9c5f47df677d3d2d8ec05d5333e968fa89f51cc1cddfc03aad7ec82c"
GRADLE = "9.7.1"
MAVEN = "https://repo.maven.apache.org/maven2"
PATCH = "SpotiFi track controls"
ASSETS = {
    "source.tar.gz": (
        f"https://codeload.github.com/spicetify/morphe-patches/tar.gz/{UPSTREAM}",
        "cca37832f70f07b35d171b86bd99d9066feb96a8e6ac9978155a162e84f6d127",
    ),
    "upstream.jar": (
        "https://github.com/spicetify/morphe-patches/releases/download/v1.3.0/patches-1.3.0.mpp",
        "a896e22fade37e55d50d6dbde553d8b79b8facf476899521a95262f62ad840b1",
    ),
    "morphe.jar": (
        "https://github.com/MorpheApp/morphe-desktop/releases/download/v2.4.0/morphe-desktop-2.4.0-all.jar",
        "d5f75c05e6c84731dc18faa658810a3ed49ab32d60b756da8503432e78cf1477",
    ),
    "rxjava.jar": (
        f"{MAVEN}/io/reactivex/rxjava3/rxjava/3.1.10/rxjava-3.1.10.jar",
        "e9f256f9e805572dd5fd45b140db360d7dc444d0c383049b2d3d7ebf05d84aab",
    ),
    "reactive-streams.jar": (
        f"{MAVEN}/org/reactivestreams/reactive-streams/1.0.4/reactive-streams-1.0.4.jar",
        "f75ca597789b3dac58f61857b9ac2e1034a68fa672db35055a8fb4509e325f28",
    ),
    "gradle.zip": (
        f"https://services.gradle.org/distributions/gradle-{GRADLE}-bin.zip",
        "acd53f1edaf02f1a8ff99879f8a34b302661a057d9b063ae9e35b552f804d20a",
    ),
}


def digest(path):
    sha = hashlib.sha256()
    with path.open("rb") as source:
        for block in iter(lambda: source.read(1024 * 1024), b""):
            sha.update(block)
    return sha.hexdigest()


def asset(name):
    url, expected = ASSETS[name]
    cache = OUTPUT / "cache"
    cache.mkdir(exist_ok=True)
    target = cache / name
    if target.is_file() and digest(target) == expected:
        return target
    with tempfile.TemporaryDirectory(dir=cache) as directory:
        incoming = Path(directory) / name
        with urlopen(url, timeout=60) as response, incoming.open("wb") as dest:
            shutil.copyfileobj(response, dest)
        if digest(incoming) != expected:
            raise SystemExit(f"Checksum mismatch: {name}")
        incoming.replace(target)
    return target


def run(*command, **options):
    result = subprocess.run(command, **options)
    if result.returncode:
        raise SystemExit(f"{Path(command[0]).name} failed (exit {result.returncode}).")


def gradle_libraries(stage):
    gradle_home = Path(os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle"))
    installed = sorted(
        (gradle_home / "wrapper/dists").glob(f"gradle-{GRADLE}-bin/*/gradle-{GRADLE}/lib")
    )
    if installed:
        return installed[0]
    with ZipFile(asset("gradle.zip")) as archive:
        prefix = f"gradle-{GRADLE}/lib/"
        archive.extractall(
            stage,
            [
                name
                for name in archive.namelist()
                if name.startswith(prefix) and name.endswith(".jar")
            ],
        )
    return stage / prefix


def tooling():
    java_home = os.environ.get("JAVA_HOME")
    java = Path(java_home) / "bin/java" if java_home else shutil.which("java")
    javac = Path(java_home) / "bin/javac" if java_home else shutil.which("javac")
    if not java or not javac:
        raise SystemExit("Java 21 is required. Set JAVA_HOME.")
    return java, javac


def test(java, javac, stage):
    package = "app.spicetify.extension.spotify.extensions"
    run(
        javac,
        "--release",
        "11",
        "-d",
        stage,
        SOURCE / "java/Curation.java",
        SOURCE / "java/LyricsWindow.java",
        SOURCE / "java/PlaylistSearch.java",
        SOURCE / "java/SavedInSearch.java",
        SOURCE / "tests/CurationTest.java",
        SOURCE / "tests/LyricsWindowTest.java",
        SOURCE / "tests/PlaylistSearchTest.java",
        SOURCE / "tests/SavedInSearchTest.java",
    )
    run(java, "-cp", stage, f"{package}.CurationTest")
    run(java, "-cp", stage, f"{package}.LyricsWindowTest")
    run(java, "-cp", stage, f"{package}.PlaylistSearchTest")
    run(java, "-cp", stage, f"{package}.SavedInSearchTest")


def build(java, javac, stage):
    sdk = Path(
        os.environ.get("ANDROID_HOME")
        or os.environ.get("ANDROID_SDK_ROOT")
        or Path.home() / "Library/Android/sdk"
    )
    android = sdk / "platforms/android-36/android.jar"
    d8 = sdk / "build-tools/36.0.0/d8"
    if not android.is_file() or not d8.is_file():
        raise SystemExit(
            "Android platform 36 and build-tools 36.0.0 are required. Set ANDROID_HOME."
        )

    upstream = stage / f"morphe-patches-{UPSTREAM}"
    with tarfile.open(asset("source.tar.gz")) as archive:
        archive.extractall(stage, filter="data")
    run("git", "init", "--quiet", cwd=upstream)
    run("git", "apply", SOURCE / "integrate.patch", cwd=upstream)
    runtime = upstream / "extensions/extension/src/main/java"
    baseline = asset("upstream.jar")
    morphe = asset("morphe.jar")
    classes = stage / "classes"
    kotlin = stage / "kotlin"
    dex = stage / "dex"
    patch_dex = stage / "patch"
    menu_dex = stage / "menu"
    for directory in (classes, kotlin, dex, patch_dex, menu_dex):
        directory.mkdir()
    classpath = os.pathsep.join(
        map(str, (android, asset("rxjava.jar"), asset("reactive-streams.jar")))
    )
    run(
        javac,
        "--release",
        "11",
        "-cp",
        classpath,
        "-d",
        classes,
        *sorted(runtime.rglob("*.java")),
        *sorted((SOURCE / "java").glob("*.java")),
    )
    package = classes / "app/spicetify/extension/spotify"
    changed = [*sorted((SOURCE / "java").glob("*.java"))]
    names = [package / "extensions" / file.stem for file in changed]
    names += [
        package / "extensions/ExtensionMenus",
        package / "extensions/Esperanto",
        package / "settings/InstalledPatches",
        package / "settings/ArtworkLoader",
    ]
    changed_classes = [
        path
        for name in names
        for path in [name.with_suffix(".class"), *sorted(name.parent.glob(f"{name.name}$*.class"))]
    ]
    run(d8, "--min-api", "24", "--lib", android, "--output", dex, *changed_classes)

    compiler = gradle_libraries(stage)
    run(
        java,
        "-cp",
        f"{compiler}/*",
        "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
        "-no-stdlib",
        "-no-reflect",
        "-jvm-target",
        "11",
        "-Xmetadata-version=2.2.0",
        "-classpath",
        f"{morphe}{os.pathsep}{baseline}",
        f"-Xfriend-paths={baseline}",
        "-d",
        kotlin,
        *sorted((SOURCE / "kotlin").glob("*.kt")),
    )
    run(
        d8,
        "--min-api",
        "26",
        "--lib",
        android,
        "--classpath",
        morphe,
        "--classpath",
        baseline,
        "--output",
        patch_dex,
        *sorted(kotlin.rglob("*.class")),
    )

    run(
        java,
        "-cp",
        morphe,
        SOURCE / "DexOverlay.java",
        "assemble",
        upstream / "patches/src/main/smali/MenuBridge.smali",
        menu_dex / "classes.dex",
    )

    overlays = (
        ("classes.dex", patch_dex),
        ("extensions/spotify.mpe", dex),
        ("extensions/settings.dex", menu_dex),
    )
    replacements = {}
    with ZipFile(baseline) as archive:
        for entry, delta in overlays:
            original = Path(archive.extract(entry, stage))
            merged = stage / (original.name + ".merged")
            run(
                java,
                "-cp",
                morphe,
                SOURCE / "DexOverlay.java",
                original,
                delta / "classes.dex",
                merged,
            )
            replacements[entry] = merged.read_bytes()
        manifest = archive.read("META-INF/MANIFEST.MF").decode()
        lines = manifest.splitlines()
        lines[lines.index("Name: Spicetify Android patches")] = "Name: SpotiFi Android patches"
        replacements["META-INF/MANIFEST.MF"] = ("\r\n".join(lines) + "\r\n").encode()
        output = stage / "spotifi.mpp"
        with ZipFile(output, "w") as bundle:
            for item in archive.infolist():
                bundle.writestr(item, replacements.get(item.filename, archive.read(item)))
            for path in sorted(kotlin.rglob("*.class")):
                bundle.write(path, path.relative_to(kotlin).as_posix())
    target = OUTPUT / "spotifi.mpp"
    output.replace(target)
    print(target, flush=True)
    return target


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("build", help="Build a Morphe Manager and Desktop bundle")
    commands.add_parser("test", help="Run curation and playlist search tests")
    apply = commands.add_parser(
        "apply", help="Build and patch the verified stock Spotify APK locally"
    )
    apply.add_argument("apk", type=Path)
    args = parser.parse_args()
    java, javac = tooling()
    OUTPUT.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=OUTPUT) as directory:
        stage = Path(directory)
        test(java, javac, stage)
        if args.command == "test":
            return
        if args.command == "apply" and (not args.apk.is_file() or digest(args.apk) != STOCK_HASH):
            raise SystemExit(
                "Expected the verified universal Spotify 9.2.4.2644 APK. See android/README.md."
            )
        bundle = build(java, javac, stage)
        if args.command == "apply":
            os.umask(0o077)
            run(
                java,
                "-jar",
                asset("morphe.jar"),
                "patch",
                "--exclusive",
                "-p",
                bundle,
                "-e",
                PATCH,
                "-o",
                OUTPUT / "spotify.apk",
                "-r",
                OUTPUT / "result.json",
                args.apk.resolve(),
            )
            run(
                java,
                "-cp",
                asset("morphe.jar"),
                SOURCE / "tests/VerifyPatch.java",
                OUTPUT / "spotify.apk",
            )


if __name__ == "__main__":
    main()
