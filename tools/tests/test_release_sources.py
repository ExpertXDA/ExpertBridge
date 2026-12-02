from io import BytesIO
from pathlib import Path
import subprocess
import sys
import tarfile
from tempfile import TemporaryDirectory
import unittest
from unittest import mock
import zipfile

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from release_sources import write_tracked_source_zip


def git_archive(files=(), symlinks=()):
    output = BytesIO()
    with tarfile.open(fileobj=output, mode='w') as archive:
        for name, data in files:
            info = tarfile.TarInfo(name)
            info.size = len(data)
            archive.addfile(info, BytesIO(data))
        for name, target in symlinks:
            info = tarfile.TarInfo(name)
            info.type = tarfile.SYMTYPE
            info.linkname = target
            archive.addfile(info)
    return output.getvalue()


class ReleaseSourcesTest(unittest.TestCase):
    def archive_result(self, payload):
        return subprocess.CompletedProcess([], 0, stdout=payload, stderr=b'')

    def test_uses_committed_files_not_untracked_worktree_files(self):
        with TemporaryDirectory() as directory:
            root = Path(directory)
            (root / 'local-secret.env').write_text('not for release', encoding='utf-8')
            output = root / 'sources.zip'
            payload = git_archive(files=[('README.md', b'committed content')])
            with mock.patch('release_sources.subprocess.run', return_value=self.archive_result(payload)) as run:
                names = write_tracked_source_zip(
                    output, root, lambda path: True, date_time=(2026, 1, 1, 0, 0, 0))

            run.assert_called_once_with(
                ['git', '-C', str(root), '-c', 'core.autocrlf=false', '-c', 'core.eol=lf',
                 'archive', '--format=tar', 'HEAD'],
                stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=False)
            self.assertEqual(['README.md'], names)
            with zipfile.ZipFile(output) as archive:
                self.assertEqual(['README.md'], archive.namelist())
                self.assertEqual(b'committed content', archive.read('README.md'))

    def test_source_zip_is_independent_of_checkout_line_endings(self):
        with TemporaryDirectory() as directory:
            root = Path(directory)
            subprocess.run(['git', 'init', '-q', directory], check=True)
            subprocess.run(['git', '-C', directory, 'config', 'core.autocrlf', 'false'], check=True)
            (root / 'README.md').write_bytes(b'First line\nSecond line\n')
            subprocess.run(['git', '-C', directory, 'add', 'README.md'], check=True)
            subprocess.run(['git', '-C', directory, '-c', 'user.name=Test',
                            '-c', 'user.email=test@example.test', 'commit', '-qm', 'Fixture'], check=True)
            snapshots = []
            for mode in ('false', 'true'):
                subprocess.run(['git', '-C', directory, 'config', 'core.autocrlf', mode], check=True)
                out = root / 'source.zip'
                write_tracked_source_zip(out, root, lambda name: name.suffix == '.md',
                                         date_time=(2026, 1, 1, 0, 0, 0))
                snapshots.append(out.read_bytes())
            self.assertEqual(*snapshots)

    def test_rejects_selected_symlink_without_reading_target(self):
        with TemporaryDirectory() as directory:
            root = Path(directory)
            target = root / 'secret'
            target.write_text('not for release', encoding='utf-8')
            payload = git_archive(symlinks=[('api/credentials', str(target))])
            with mock.patch('release_sources.subprocess.run', return_value=self.archive_result(payload)):
                with self.assertRaisesRegex(RuntimeError, 'non-regular tracked source'):
                    write_tracked_source_zip(
                        root / 'sources.zip', root, lambda path: True,
                        date_time=(2026, 1, 1, 0, 0, 0))

            self.assertFalse((root / 'sources.zip').exists())

    def test_preserves_filters_and_executable_metadata(self):
        with TemporaryDirectory() as directory:
            root = Path(directory)
            payload = git_archive(files=[('gradlew', b'launcher'), ('build/output.txt', b'generated')])
            include = lambda path: 'build' not in path.parts
            with mock.patch('release_sources.subprocess.run', return_value=self.archive_result(payload)):
                names = write_tracked_source_zip(
                    root / 'sources.zip', root, include, date_time=(2026, 1, 1, 0, 0, 0),
                    executable_names={'gradlew'})

            self.assertEqual(['gradlew'], names)
            with zipfile.ZipFile(root / 'sources.zip') as archive:
                mode = archive.getinfo('gradlew').external_attr >> 16
                self.assertEqual(0o755, mode & 0o777)

    def test_requires_explicit_sources_before_writing_archive(self):
        with TemporaryDirectory() as directory:
            root = Path(directory)
            payload = git_archive(files=[('README.md', b'committed content')])
            with mock.patch('release_sources.subprocess.run', return_value=self.archive_result(payload)):
                with self.assertRaisesRegex(RuntimeError, 'Missing required committed sources'):
                    write_tracked_source_zip(
                        root / 'sources.zip', root, lambda path: True,
                        date_time=(2026, 1, 1, 0, 0, 0), required_names={'gradlew'})

            self.assertFalse((root / 'sources.zip').exists())


if __name__ == '__main__':
    unittest.main()
