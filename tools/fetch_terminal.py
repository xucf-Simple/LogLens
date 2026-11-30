"""Resolve pinned terminal dependencies for desktop builds."""
from pathlib import Path
from concurrent.futures import ThreadPoolExecutor
from urllib.request import urlopen
import hashlib
import os
import tempfile

ARTIFACTS = [
    ('jediterm-core-3.76.jar', 'https://packages.jetbrains.team/maven/p/ij/intellij-dependencies/org/jetbrains/jediterm/jediterm-core/3.76/jediterm-core-3.76.jar', '3808fff4fcaf53cb57c411726f52605ef8e3fcf26b40b2902752a722ee178a0b'),
    ('jediterm-ui-3.76.jar', 'https://packages.jetbrains.team/maven/p/ij/intellij-dependencies/org/jetbrains/jediterm/jediterm-ui/3.76/jediterm-ui-3.76.jar', 'c0ff581b985a431f0f66bbaa34cbeee89084b5533e4fdd3d3615a3b390b3c52f'),
    ('pty4j-0.14.0.jar', 'https://repo.maven.apache.org/maven2/org/jetbrains/pty4j/pty4j/0.14.0/pty4j-0.14.0.jar', '4190d2a6afbfaf80b538fb5dff3978b541c344c07398ed317bb7c87e6d8a6745'),
    ('kotlin-stdlib-2.4.20.jar', 'https://repo.maven.apache.org/maven2/org/jetbrains/kotlin/kotlin-stdlib/2.4.20/kotlin-stdlib-2.4.20.jar', '2226de463d309d4a5500a481320b3dea515a6981dcae1def531fbc158884e25f'),
    ('annotations-26.1.0.jar', 'https://repo.maven.apache.org/maven2/org/jetbrains/annotations/26.1.0/annotations-26.1.0.jar', 'ebc7aec252ed0c7d2d04c039d7f00e69f7b86b1f493c741d67b3ef31b986b054'),
    ('slf4j-api-2.0.19.jar', 'https://repo.maven.apache.org/maven2/org/slf4j/slf4j-api/2.0.19/slf4j-api-2.0.19.jar', 'e91ff6d720609e7a194ffe758c3ed5c84e798617ae07b0a0f6a4fe229741b4bb'),
    ('jna-5.19.1.jar', 'https://repo.maven.apache.org/maven2/net/java/dev/jna/jna/5.19.1/jna-5.19.1.jar', '4fb141dd8ef6b0585ffceea4bc49602fbc6312fa977e2c488794ea3e6aafecae'),
    ('jna-platform-5.19.1.jar', 'https://repo.maven.apache.org/maven2/net/java/dev/jna/jna-platform/5.19.1/jna-platform-5.19.1.jar', '3b3864f5b449e9c3c24b16861524b622b086563f44e0cd8384c8efc5a6052f82'),
]

NOTICES = [
    ('JediTerm-APACHE-2.0.txt', 'https://raw.githubusercontent.com/JetBrains/jediterm/master/LICENSE-APACHE-2.0.txt', '2245a990b635558be210fb3eb4f8a6f7a49aebc0fefbf5859146a65ddc7ddcf3'),
    ('JediTerm-LGPLv3.txt', 'https://raw.githubusercontent.com/JetBrains/jediterm/master/LICENSE-LGPLv3.txt', 'da7eabb7bafdf7d3ae5e9f223aa5bdc1eece45ac569dc21b3b037520b4464768'),
    ('GPLv3.txt', 'https://raw.githubusercontent.com/spdx/license-list-data/v3.26.0/text/GPL-3.0-only.txt', 'fb981668c18a279e285fc4d83fba1e836cc84dd4daa73c9697d3cfd2d8aca6e0'),
    ('Pty4J-EPL.txt', 'https://raw.githubusercontent.com/JetBrains/pty4j/master/LICENSE', '3a4a6fe55f67f02b92be0ec9907e347de8ab5c8edf9214c5c8019e5820517884'),
    ('Kotlin-APACHE-2.0.txt', 'https://raw.githubusercontent.com/JetBrains/kotlin/master/license/LICENSE.txt', 'cfc7749b96f63bd31c3c42b5c471bf756814053e847c10f3eb003417bc523d30'),
    ('Annotations-APACHE-2.0.txt', 'https://raw.githubusercontent.com/JetBrains/java-annotations/master/LICENSE.txt', '8c1e966c7855fb54027bcaf6ebe7a43abe4785791e8cf9148c363761d493d097'),
    ('jediterm-core-3.76-sources.jar', 'https://packages.jetbrains.team/maven/p/ij/intellij-dependencies/org/jetbrains/jediterm/jediterm-core/3.76/jediterm-core-3.76-sources.jar', '0cf28ca4d630a6ce36247d73dc1c331675072826c96e47bfe2c41fb28bf1c5ff'),
    ('jediterm-ui-3.76-sources.jar', 'https://packages.jetbrains.team/maven/p/ij/intellij-dependencies/org/jetbrains/jediterm/jediterm-ui/3.76/jediterm-ui-3.76-sources.jar', '7fa6de165f3e42ed26fa52c45deff6df1e772efa929eaccbb17a5356910eeed1'),
    ('pty4j-0.14.0-sources.jar', 'https://repo.maven.apache.org/maven2/org/jetbrains/pty4j/pty4j/0.14.0/pty4j-0.14.0-sources.jar', 'd34cb1a360d4882c60f827822ee6b60b8717956e4f09fd9be2c5326c4729e9c0'),
]

def resolve(destination, entries):
    destination.mkdir(parents=True, exist_ok=True)

    def fetch(item):
        name, url, expected = item
        target = destination / name
        if target.is_file() and hashlib.sha256(target.read_bytes()).hexdigest() == expected:
            return target
        with urlopen(url, timeout=35) as response:
            data = response.read(64 * 1024 * 1024 + 1)
        if len(data) > 64 * 1024 * 1024 or hashlib.sha256(data).hexdigest() != expected:
            raise ValueError("Terminal dependency checksum mismatch: " + name)
        with tempfile.NamedTemporaryFile(dir=destination, delete=False) as stream:
            stage = Path(stream.name)
            stream.write(data)
        try:
            os.replace(stage, target)
        finally:
            stage.unlink(missing_ok=True)
        return target

    with ThreadPoolExecutor(max_workers=4) as workers:
        return list(workers.map(fetch, entries))

def terminal_dependencies(build):
    return resolve(Path(build) / "terminal", ARTIFACTS)

def terminal_notices(build):
    return resolve(Path(build) / "terminal" / "licenses", NOTICES)

if __name__ == "__main__":
    build = Path(__file__).resolve().parent.parent / "build"
    for path in terminal_dependencies(build) + terminal_notices(build):
        print(path)
