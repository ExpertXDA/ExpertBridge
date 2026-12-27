"""Package the selected production Bridge JARs and the exact committed source tree."""

import argparse
import hashlib
import json
from pathlib import Path
import re
import struct
import subprocess
import tempfile
import zipfile

from release_sources import write_tracked_source_zip


ROOT = Path(__file__).resolve().parents[1]
ZIP_TIME = (2026, 12, 2, 0, 0, 0)
REQUIRED_ROLES = ('api', 'appearance-api', 'paper', 'velocity', 'fabric', 'visual-examples', 'ui-example')
OPTIONAL_ROLES = ('neoforge', 'forge')
CHICORY_LICENSE = 'docs/licenses/Chicory-LICENSE.txt'
IMAGE_CODEC_LICENSE = 'docs/licenses/TwelveMonkeys-LICENSE.txt'
BRIDGE_LICENSES = {'META-INF/LICENSE.md': 'LICENSE.md', 'META-INF/LICENSE.ru.md': 'docs/ru/LICENSE.md'}
REQUIRED_DISTRIBUTION_DOCS = (
    'README.md', 'README.ru.md', 'CHANGELOG.md', 'SECURITY.md', 'docs/README.md',
    'examples/visual-examples/src/main/java/dev/expertbridge/examples/SpringExample.java',
    'examples/visual-examples/src/main/resources/physics/spring-chain.wat',
    'examples/ui-example/src/main/java/dev/expertbridge/uiexample/ChatUiExample.java',
    'examples/content-demo/README.md',
    *BRIDGE_LICENSES.values(), 'docs/en/NOTICES.md', 'docs/ru/NOTICES.md', CHICORY_LICENSE, IMAGE_CODEC_LICENSE,
    'docs/en/INSTALL.md', 'docs/ru/INSTALL.md', 'docs/JEI-CATALOG.md', 'docs/SERVER-EXTENSIONS.md',
    'docs/en/MULTIMEDIA_API.md', 'docs/ru/MULTIMEDIA_API.md',
    'docs/en/MULTIMEDIA_ARCHITECTURE.md', 'docs/ru/MULTIMEDIA_ARCHITECTURE.md',
    'docs/en/VOICE_COMPATIBILITY.md', 'docs/ru/VOICE_COMPATIBILITY.md',
    'docs/en/API_MIGRATION_3_TO_4.md', 'docs/ru/API_MIGRATION_3_TO_4.md',
    'docs/en/reference/COMMUNICATION_UI.md', 'docs/ru/reference/COMMUNICATION_UI.md',
    'docs/en/reference/FOUNDATION_CONTENT_API.md', 'docs/ru/reference/FOUNDATION_CONTENT_API.md',
    'docs/en/reference/CUSTOM_ITEMS.md', 'docs/ru/reference/CUSTOM_ITEMS.md',
)
IGNORED = {'build', 'run', 'dist', 'evidence', 'node_modules', '__pycache__', '.gradle', '.idea'}


def digest(content):
    return hashlib.sha256(content).hexdigest()


def source_member(path):
    return (path.parts[0] not in {'labs', 'lab-forge', 'camera-probe', 'verification'}
            and not IGNORED.intersection(path.parts)
            and path.parts[:2] != ('tools', 'lib'))


def distribution_doc(name):
    return name in REQUIRED_DISTRIBUTION_DOCS or name.startswith(('docs/en/', 'docs/ru/', 'docs/licenses/'))


def write_member(archive, name, data):
    member = zipfile.ZipInfo(name, date_time=ZIP_TIME)
    member.compress_type = zipfile.ZIP_DEFLATED
    member.external_attr = 0o100644 << 16
    archive.writestr(member, data)


def inspect_jar(file, role):
    with zipfile.ZipFile(file) as jar:
        names = jar.namelist()
        if jar.testzip() is not None or len(names) != len(set(names)):
            raise ValueError(f'Corrupt or ambiguous archive: {file.name}')
        classes = [name for name in names if name.endswith('.class') and not name.startswith('META-INF/versions/')]
        if not classes or any('/lab/' in name.lower() or '/probes/' in name.lower() for name in names):
            raise ValueError(f'Unexpected package contents: {file.name}')
        for name in classes:
            content = jar.read(name)
            if content[:4] != b'\xca\xfe\xba\xbe' or struct.unpack_from('>H', content, 6)[0] > 65:
                raise ValueError(f'Unexpected Java class version in {file.name}: {name}')
            if role == 'api' and not name.startswith('dev/expertbridge/api/'):
                raise ValueError(f'Platform dependency in SDK: {name}')
        for entry, source in BRIDGE_LICENSES.items():
            if jar.read(entry) != (ROOT / source).read_bytes():
                raise ValueError(f'Unexpected ExpertBridge license in {file.name}')
        if role in ('fabric', 'paper'):
            if jar.read('META-INF/licenses/Chicory-LICENSE.txt') != (ROOT / CHICORY_LICENSE).read_bytes():
                raise ValueError(f'Unexpected Chicory license in {file.name}')
        if role in ('fabric', 'neoforge', 'forge'):
            languages = [json.loads(jar.read(f'assets/expertbridge/lang/{locale}.json')) for locale in ('ru_ru', 'en_us')]
            if languages[0].keys() != languages[1].keys():
                raise ValueError(f'Incomplete translations in {file.name}')
            if jar.read('META-INF/licenses/TwelveMonkeys-LICENSE.txt') != (ROOT / IMAGE_CODEC_LICENSE).read_bytes():
                raise ValueError(f'Unexpected image codec license in {file.name}')
            for entry in ('dev/expertbridge/internal/imagecodec/imageio/plugins/webp/WebPImageReaderSpi.class',
                          'assets/expertbridge/shaders/core/ui_glass.fsh'):
                if entry not in names:
                    raise ValueError(f'Missing client resource in {file.name}: {entry}')
        return {'file': file.name, 'sha256': digest(file.read_bytes()), 'classes': len(classes)}


def embedded_erp(file, standalone):
    with zipfile.ZipFile(file) as jar:
        metadata = json.loads(jar.read('fabric.mod.json'))
        nested, = [entry['file'] for entry in metadata['jars'] if 'expertresourcepacks-' in entry['file']]
        data = jar.read(nested)
    if standalone is not None and standalone.read_bytes() != data:
        raise ValueError('Embedded ERP differs from the standalone artifact')
    return {'path': nested, 'sha256': digest(data), 'standaloneVerified': standalone is not None}


def build_artifact(role, version):
    name = f'expertbridge-{version}-{role}.jar' if role in ('fabric', *OPTIONAL_ROLES) else f'expertbridge-{role}-{version}.jar'
    result = ROOT / ('fabric' if role == 'appearance-api' else role) / 'build' / 'libs' / name
    if not result.is_file() or result.is_symlink():
        raise ValueError(f'Missing exact production artifact: {result}')
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--out', type=Path, default=ROOT / 'dist')
    parser.add_argument('--loader', choices=OPTIONAL_ROLES, action='append', default=[])
    parser.add_argument('--erp-standalone', type=Path, help='Verify the nested Fabric ERP against this independently built JAR')
    args = parser.parse_args()
    if subprocess.check_output(['git', 'status', '--porcelain', '--untracked-files=no'], cwd=ROOT, text=True):
        parser.error('commit production source changes before building a release archive')
    revision = subprocess.check_output(['git', 'rev-parse', 'HEAD'], cwd=ROOT, text=True).strip()
    version = (ROOT / 'gradle/bridge-version.txt').read_text(encoding='utf-8').strip()
    stable = re.fullmatch(r'(?:0|[1-9]\d*)\.(?:0|[1-9]\d*)\.(?:0|[1-9]\d*)', version)
    loaders = OPTIONAL_ROLES if stable else args.loader
    roles = tuple(dict.fromkeys((*REQUIRED_ROLES, *loaders)))
    inputs = {role: build_artifact(role, version) for role in roles}
    inventory = {role: inspect_jar(path, role) for role, path in inputs.items()}
    with zipfile.ZipFile(inputs['fabric']) as fabric:
        minecraft = json.loads(fabric.read('fabric.mod.json'))['depends']['minecraft']
    audit = {'version': version, 'minecraft': minecraft, 'revision': revision, 'jars': inventory,
             'embeddedErp': embedded_erp(inputs['fabric'], args.erp_standalone)}
    out = args.out.resolve()
    out.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix='.bridge-package-', dir=out) as scratch:
        directory = Path(scratch)
        stem = f'ExpertBridge-{version}'
        source_zip = directory / (stem + '-sources.zip')
        write_tracked_source_zip(source_zip, ROOT, source_member, date_time=ZIP_TIME,
                                 executable_names=('gradlew', 'forge/gradlew'),
                                 required_names=('README.md', 'build.gradle', 'settings.gradle', 'gradlew',
                                                 'gradle/bridge-version.txt', *REQUIRED_DISTRIBUTION_DOCS))
        inventory_path = directory / 'INVENTORY.json'
        inventory_path.write_text(json.dumps(audit, indent=2) + '\n', encoding='utf-8')
        binary = directory / (stem + '-binary.zip')
        with zipfile.ZipFile(source_zip) as sources, zipfile.ZipFile(binary, 'w') as archive:
            if args.erp_standalone is not None:
                standalone_data = args.erp_standalone.read_bytes()
                if digest(standalone_data) != audit['embeddedErp']['sha256']:
                    raise ValueError('Standalone ERP changed while packaging')
                write_member(archive, f'jars/erp/{args.erp_standalone.name}', standalone_data)
            for role, path in inputs.items():
                write_member(archive, f'jars/{role}/{path.name}', path.read_bytes())
            for name in sources.namelist():
                if distribution_doc(name):
                    write_member(archive, name, sources.read(name))
            write_member(archive, 'INVENTORY.json', inventory_path.read_bytes())
        with zipfile.ZipFile(binary) as archive:
            if archive.testzip() is not None:
                raise ValueError('Invalid binary package')
            for role, path in inputs.items():
                if digest(archive.read(f'jars/{role}/{path.name}')) != inventory[role]['sha256']:
                    raise ValueError(f'Artifact changed while packaging: {path.name}')
        manifest = directory / 'SHA256SUMS'
        standalone_jars = []
        for role in ('api', 'appearance-api', 'paper', 'velocity', 'fabric', *OPTIONAL_ROLES):
            if role not in inputs:
                continue
            data = inputs[role].read_bytes()
            if digest(data) != inventory[role]['sha256']:
                raise ValueError(f'{role} JAR changed while packaging')
            standalone = directory / inputs[role].name
            standalone.write_bytes(data)
            standalone_jars.append(standalone)
        if args.erp_standalone is not None:
            standalone = directory / args.erp_standalone.name
            standalone.write_bytes(standalone_data)
            standalone_jars.append(standalone)
        artifacts = (source_zip, binary, inventory_path, *standalone_jars)
        manifest.write_text(''.join(f'{digest(path.read_bytes())}  {path.name}\n' for path in artifacts), encoding='utf-8')
        for path in (*artifacts, manifest):
            path.replace(out / path.name)
    print(f'{version} {revision} {len(inputs)} verified JARs in {out}')
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
