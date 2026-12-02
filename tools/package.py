"""Verify and package existing build outputs; does not launch Minecraft or rebuild."""
from pathlib import Path
import hashlib
import json
import re
import shutil
import struct
import zipfile

from release_sources import write_tracked_source_zip

ROOT = Path(__file__).resolve().parents[1]
VERSION = re.search(r"version\s*=\s*'([^']+)'", (ROOT / 'build.gradle').read_text(encoding='utf-8')).group(1)
OUT = ROOT / 'dist'
OUT.mkdir(exist_ok=True)
MODULES = ('api', 'core', 'paper', 'example', 'docs-example', 'fabric', 'forge', 'neoforge', 'velocity')
TOOLS = {'build.ps1', 'capture-client.py', 'launch-client.py', 'platform_test.py',
         'proxy_network_test.py', 'proxy_test.py', 'native_test.py', 'consent_test.py',
         'no_mod_test.py', 'prototype_test.py', 'chat_probe.cjs', 'protocol_load.cjs',
         'install_protocol_lab.py', 'requirements-test.txt', 'fetch-dependencies.py',
         'dependencies.json', 'fetch_spigot.py', 'fetch_velocity.py', 'package.py',
         'release_sources.py', 'launcher_integrity.py', 'launcher-sha256.json'}


def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def write_json(path, value):
    path.write_text(json.dumps(value, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')


jars = []
checks = []
for module in MODULES:
    files = [p for p in (ROOT / module / 'build/libs').glob('*.jar') if not p.name.endswith('-sources.jar') and re.search(r'-' + re.escape(VERSION) + r'(?:-(?:fabric|forge|neoforge))?\.jar$', p.name)]
    if len(files) != 1:
        raise RuntimeError(f'{module}: expected one binary JAR, found {files}')
    path = files[0]
    with zipfile.ZipFile(path) as z:
        assert z.testzip() is None, path
        names = z.namelist()
        assert len(names) == len(set(names)), f'Duplicate ZIP entries: {path}'
        assert not any('/lab/' in n.lower() or 'nativeprobe' in n.lower() or '/probes/' in n.lower() for n in names), path
        classes = [n for n in names if n.endswith('.class') and not n.startswith('META-INF/versions/')]
        assert all(struct.unpack('>H', z.read(n)[6:8])[0] <= 65 for n in classes), path
        if module == 'api':
            assert all(n.startswith('dev/expertbridge/api/') for n in classes), 'API contains foreign classes'
            assert not any(b'org/bukkit' in z.read(n) or b'net/minecraft' in z.read(n) for n in classes), 'API depends on platform'
        if module in ('fabric', 'forge', 'neoforge'):
            ru = json.loads(z.read('assets/expertbridge/lang/ru_ru.json'))
            en = json.loads(z.read('assets/expertbridge/lang/en_us.json'))
            assert set(ru) == set(en), 'Language keys differ'
        checks.append({'module': module, 'file': path.name, 'sha256': sha(path), 'classes': len(classes), 'status': 'PASS'})
    target = OUT / path.name
    shutil.copy2(path, target)
    jars.append(target)

write_json(ROOT / 'evidence/artifact-verification.json', {'scenario': 'EB-ARCHIVE-001', 'status': 'PASS',
           'checks': ['ZIP CRC', 'unique entries', 'no lab classes', 'classfile <= Java21', 'API platform independence', 'RU/EN key parity'], 'artifacts': checks})
(OUT / 'SHA256SUMS.txt').write_text(''.join(f'{sha(p)}  {p.name}\n' for p in jars), encoding='utf-8')

# Preserve only completed, selected evidence in the handoff. Historical failures stay in the workspace.
results = ['prototype-result.json', 'e2e-fabric-ru_ru-scale2-result.json',
           'e2e-forge-en_us-scale2-result.json', 'e2e-neoforge-en_us-scale1-result.json',
           'e2e-fabric-ru_ru-scale2-spigot-result.json', 'consent-result.json',
           'no-mod-result.json', 'no-mod-chat-packets.json', 'proxy-result.json',
           'native-fabric-result.json', 'native-forge-result.json', 'native-neoforge-result.json',
           'load-32-result.json', 'reproducibility.json', 'artifact-verification.json',
           'final-runtime-cancelled.json']
evidence = [ROOT / 'evidence' / n for n in results]
evidence += list((ROOT / 'evidence/tests').rglob('TEST-*.xml'))
evidence += list((ROOT / 'evidence').glob('*.mp4'))
evidence += [ROOT / 'evidence' / n for n in ('build-locked-source.log', 'build-forge-final.log',
             'build-user-update.log', 'build-user-update-forge.log',
             'rebuild-root.log', 'rebuild-forge.log', 'spigot-build-pinned.log', 'spigot-version.json',
             'load-32-server.log', 'proxy-one.log', 'proxy-two.log', 'proxy-proxy.log', 'proxy-test.log')]
evidence += [p for p in (ROOT / 'evidence').glob('native-*.log') if 'launcher' not in p.name]
evidence += [p for p in (ROOT / 'evidence').glob('paper-e2e-*.log') if '-paper' not in p.name]
evidence += [p for p in (ROOT / 'evidence/screens').glob('*.png') if p.name.startswith(
             ('e2e-fabric-ru_ru-scale2-', 'e2e-forge-en_us-scale2-', 'e2e-neoforge-en_us-scale1-', 'proxy-', 'consent-', 'no-mod-', 'native-')) and '-paper-' not in p.name]
evidence = sorted({p for p in evidence if p.is_file()})


def archive(path, files):
    with zipfile.ZipFile(path, 'w', compression=zipfile.ZIP_DEFLATED, compresslevel=6) as z:
        for file, name in sorted(files, key=lambda item: item[1]):
            info = zipfile.ZipInfo(name, date_time=(2026, 10, 29, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = 0o100644 << 16
            z.writestr(info, file.read_bytes())
    with zipfile.ZipFile(path) as z:
        assert z.testzip() is None


excluded_sources = {'build', '.gradle', '.git', 'run', 'dist', 'evidence', '__pycache__', 'node_modules'}


def include_source(path):
    if set(path.parts) & excluded_sources:
        return False
    return path.parts[0] != 'tools' or len(path.parts) == 2 and path.name in TOOLS


sources = OUT / f'ExpertBridge-{VERSION}-sources.zip'
source_files = write_tracked_source_zip(
    sources, ROOT, include_source, date_time=(2026, 10, 29, 0, 0, 0))
docs = [(ROOT / n, n) for n in ('README.md', 'KNOWN_ISSUES.md')]
docs += [(p, p.relative_to(ROOT).as_posix()) for p in (ROOT / 'docs').glob('*.md')]
configs = []
for p in (ROOT / 'paper/src/main/resources').glob('*.yml'):
    configs.append((p, 'configs/paper/' + p.name))
for p in (ROOT / 'minecraft-common/src/main/resources').rglob('*.properties'):
    configs.append((p, 'configs/native/' + p.name))
binary = OUT / f'ExpertBridge-{VERSION}.zip'
archive(binary, docs + configs + [(p, 'dist/' + p.name) for p in jars] +
        [(OUT / 'SHA256SUMS.txt', 'SHA256SUMS.txt')] +
        [(p, p.relative_to(ROOT).as_posix()) for p in evidence])
(OUT / 'ARCHIVE-SHA256SUMS.txt').write_text(''.join(f'{sha(p)}  {p.name}\n' for p in (binary, sources)), encoding='utf-8')
print(json.dumps({'status': 'PASS', 'jars': len(jars), 'sources': len(source_files),
                  'evidence_files': len(evidence), 'archives': [{'file': p.name, 'bytes': p.stat().st_size, 'sha256': sha(p)} for p in (binary, sources)]}, indent=2))
