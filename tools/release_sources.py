"""Create source release ZIPs from regular files in the committed Git tree."""
from io import BytesIO
from pathlib import PurePosixPath
import subprocess
import tarfile
import zipfile


def write_tracked_source_zip(output, root, include, *, date_time, compresslevel=6,
                             executable_names=(), required_names=()):
    """Write selected regular files from HEAD without reading the live worktree."""
    result = subprocess.run(
        ['git', '-C', str(root), '-c', 'core.autocrlf=false', '-c', 'core.eol=lf',
         'archive', '--format=tar', 'HEAD'],
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        check=False,
    )
    if result.returncode:
        detail = result.stderr.decode('utf-8', errors='replace').strip()
        raise RuntimeError(f'Unable to read committed sources from Git HEAD: {detail}')

    selected = []
    with tarfile.open(fileobj=BytesIO(result.stdout), mode='r:') as source:
        for member in source:
            name = member.name
            if member.isdir():
                continue
            parts = name.split('/')
            if not name or name.startswith('/') or any(part in ('', '.', '..') for part in parts):
                raise RuntimeError(f'Unsafe path in Git source archive: {name!r}')
            path = PurePosixPath(name)
            if not include(path):
                continue
            if not member.isfile():
                raise RuntimeError(f'Refusing non-regular tracked source: {name}')
            stream = source.extractfile(member)
            if stream is None:
                raise RuntimeError(f'Unable to read tracked source: {name}')
            selected.append((name, stream.read()))

    missing = frozenset(required_names) - {name for name, _ in selected}
    if missing:
        raise RuntimeError(f'Missing required committed sources: {sorted(missing)}')

    executable_names = frozenset(executable_names)
    with zipfile.ZipFile(output, 'w', compression=zipfile.ZIP_DEFLATED,
                         compresslevel=compresslevel) as archive:
        for name, data in sorted(selected):
            info = zipfile.ZipInfo(name, date_time=date_time)
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = (0o100755 if name in executable_names else 0o100644) << 16
            archive.writestr(info, data)
    with zipfile.ZipFile(output) as archive:
        assert archive.testzip() is None
    return [name for name, _ in selected]
