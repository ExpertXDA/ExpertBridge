"""Package actual dev14 build outputs; runtime evidence remains separately pinned by its harness."""
from pathlib import Path
import hashlib
import json
import os
import re
import shutil
import struct
import zipfile
import xml.etree.ElementTree as ET
from datetime import datetime, timezone

ROOT = Path(__file__).resolve().parents[1]
VERSION = re.search(r"version\s*=\s*'([^']+)'", (ROOT / 'build.gradle').read_text(encoding='utf-8'))[1]
OUT = ROOT / 'dist' / f'ExpertBridge-{VERSION}'
OUT.mkdir(parents=True, exist_ok=True)
MODULES = ('api', 'core', 'paper', 'velocity', 'fabric', 'forge', 'neoforge')


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest().upper()


artifacts = []
for module in MODULES:
    if module in ('fabric', 'forge', 'neoforge'):
        binary = f'expertbridge-{VERSION}-{module}.jar'
        sources = f'expertbridge-{VERSION}-sources.jar'
        target_sources = f'expertbridge-{module}-{VERSION}-sources.jar'
    else:
        binary = f'expertbridge-{module}-{VERSION}.jar'
        sources = target_sources = f'expertbridge-{module}-{VERSION}-sources.jar'
    for filename, target_name, source_kind in ((binary, binary, 'binary'), (sources, target_sources, 'sources')):
        source = ROOT / module / 'build/libs' / filename
        with zipfile.ZipFile(source) as archive:
            assert archive.testzip() is None, source
            names = archive.namelist()
            assert len(names) == len(set(names)), source
            assert not any('/lab/' in name.lower() or '/animationlab/' in name.lower() or '/probes/' in name.lower() for name in names), source
            classes = [name for name in names if name.endswith('.class') and not name.startswith('META-INF/versions/')]
            assert all(struct.unpack('>H', archive.read(name)[6:8])[0] <= 65 for name in classes), source
            if module == 'api' and source_kind == 'binary':
                assert all(name.startswith('dev/expertbridge/api/') for name in classes)
                assert not any(b'org/bukkit' in archive.read(name) or b'net/minecraft' in archive.read(name) for name in classes)
            if module in ('fabric', 'forge', 'neoforge') and source_kind == 'binary':
                assert 'dev/expertbridge/client/ClientWorldVisuals.class' in names
                assert 'dev/expertbridge/client/NativeWorldPackets.class' in names
                ru = json.loads(archive.read('assets/expertbridge/lang/ru_ru.json'))
                en = json.loads(archive.read('assets/expertbridge/lang/en_us.json'))
                assert set(ru) == set(en)
        target = OUT / target_name
        shutil.copy2(source, target)
        artifacts.append({'module': module, 'kind': source_kind, 'file': target.name,
                          'bytes': target.stat().st_size, 'sha256': digest(target)})

for name in ('WORLD_VISUALS_API.md', 'CAST_VISUALS_API.md', 'MESH_MATERIALS_API.md'):
    shutil.copy2(ROOT / 'docs' / name, OUT / name)

excluded = {'build', '.gradle', '.git', 'run', 'dist', 'evidence', '__pycache__', 'node_modules', '.idea'}
source_files = {}
for directory in (*MODULES, 'minecraft-common', 'examples', 'labs', 'lab-forge', 'gradle', 'docs'):
    for path in (ROOT / directory).rglob('*'):
        if not path.is_file() or set(path.relative_to(ROOT).parts) & excluded:
            continue
        if path.suffix in ('.log', '.jfr', '.hprof', '.zip') or path.suffix == '.jar' and path.name != 'gradle-wrapper.jar':
            continue
        source_files[path.relative_to(ROOT).as_posix()] = path
for name in ('build.gradle', 'settings.gradle', 'gradle.properties', 'gradlew', 'gradlew.bat', 'README.md',
             'tools/build.ps1', 'tools/package-world-release.py'):
    source_files[name] = ROOT / name
for path in (ROOT / 'tools/lib').glob('*.jar'):
    source_files[path.relative_to(ROOT).as_posix()] = path
source_zip = OUT / f'ExpertBridge-{VERSION}-source.zip'
with zipfile.ZipFile(source_zip, 'w', zipfile.ZIP_DEFLATED, compresslevel=9) as archive:
    for name, path in sorted(source_files.items()):
        info = zipfile.ZipInfo(name, (2026, 1, 1, 0, 0, 0))
        info.compress_type = zipfile.ZIP_DEFLATED
        info.external_attr = (0o755 if name == 'gradlew' else 0o644) << 16
        archive.writestr(info, path.read_bytes())
with zipfile.ZipFile(source_zip) as archive:
    assert archive.testzip() is None

tests = []
build_stage = Path(os.environ.get('EXPERTBRIDGE_BUILD_STAGE', 'C:/codex-work/expertbridge-build'))
for module in ('core', 'fabric', 'velocity'):
    report_dir = build_stage / module / 'build/test-results/test'
    if not report_dir.is_dir():
        raise RuntimeError(f'Missing current test report directory: {report_dir}')
    for path in sorted(report_dir.glob('TEST-*.xml')):
        suite = ET.parse(path).getroot()
        assert int(suite.get('failures', 0)) == 0 and int(suite.get('errors', 0)) == 0, path
        tests.append({'module': module, 'suite': suite.get('name'), 'tests': int(suite.get('tests', 0))})
assert tests and sum(suite['tests'] for suite in tests) > 0, 'No current tests found'
metadata = {
    'version': VERSION, 'minecraft': '1.21.11', 'java': 21,
    'created_utc': datetime.now(timezone.utc).isoformat(),
    'status': 'BUILD_PASS_RUNTIME_EVIDENCE_SEPARATE', 'production_deployed': False,
    'visuals_version': 9, 'world_visuals_version': 1,
    'checks': ['ZIP CRC', 'unique entries', 'Java <=21', 'API platform independence', 'RU/EN key parity', 'native world renderer present'],
    'tests': sum(suite['tests'] for suite in tests), 'test_suites': tests,
    'artifacts': artifacts,
    'source': {'file': source_zip.name, 'files': len(source_files), 'sha256': digest(source_zip)},
    'runtime_note': 'Unit/build results do not establish GPU parity or a performance gain. Use separately pinned Magic/native/transport evidence.',
}
(OUT / 'BUILD.json').write_text(json.dumps(metadata, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
(OUT / 'SHA256SUMS.txt').write_text(''.join(f'{digest(path)}  {path.name}\n' for path in sorted(OUT.iterdir())
                                         if path.is_file() and path.name != 'SHA256SUMS.txt'), encoding='utf-8')
print(json.dumps({'output': str(OUT), 'jars': len(artifacts), 'tests': metadata['tests'],
                  'source_sha256': digest(source_zip)}, ensure_ascii=False))
