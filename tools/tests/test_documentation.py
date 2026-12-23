import pathlib
import re
import sys
import unittest
from urllib.parse import unquote, urlsplit


ROOT = pathlib.Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'tools'))
from package import distribution_doc
LINK = re.compile(r"\[[^\]\n]+\]\(([^\s()]+)\)")


class DocumentationTests(unittest.TestCase):
    def test_language_guides_cover_the_same_pages(self):
        english = {page.relative_to(ROOT / 'docs/en').as_posix()
                   for page in (ROOT / 'docs/en').rglob('*.md')}
        russian = {page.relative_to(ROOT / 'docs/ru').as_posix()
                   for page in (ROOT / 'docs/ru').rglob('*.md')}
        required = {'README.md', 'INSTALL.md', 'CONFIGURATION.md', 'ARCHITECTURE.md', 'PROTOCOL.md',
                    'SDK.md', 'RESOURCES.md', 'PHYSICS.md', 'PHYSICS_ABI_V1.md', 'BUILD.md', 'RELEASE.md',
                    'COMPATIBILITY.md', 'TROUBLESHOOTING.md', 'SECURITY.md', 'NOTICES.md', 'LICENSE.md',
                    'API_MIGRATION_3_TO_4.md', 'DEPENDENT_PROJECTS.md', 'ECOSYSTEM_COMPATIBILITY.md',
                    'MULTIMEDIA_API.md', 'MULTIMEDIA_ARCHITECTURE.md', 'VOICE_COMPATIBILITY.md'}
        self.assertEqual(set(), required - english)
        self.assertEqual(english, russian)

    def test_readme_opens_in_english_and_links_russian(self):
        readme = (ROOT / 'README.md').read_text(encoding='utf-8-sig')
        self.assertLess(readme.index('docs/en/README.md'), readme.index('README.ru.md'))
        self.assertIn('## Install', readme)

    def test_docs_index_lists_english_first(self):
        docs = ROOT / 'docs'
        packaged = {page.name for page in docs.glob('*.md')
                    if distribution_doc(page.relative_to(ROOT).as_posix())}
        self.assertEqual({'README.md'}, packaged)
        text = (docs / 'README.md').read_text(encoding='utf-8')
        self.assertLess(text.index('en/README.md'), text.index('ru/README.md'))

    def test_binary_documentation_keeps_link_targets(self):
        documents = sorted((ROOT / 'docs').rglob('*.md')) + sorted(ROOT.glob('*.md'))
        for document in documents:
            name = document.relative_to(ROOT).as_posix()
            if not distribution_doc(name):
                continue
            for link in LINK.findall(document.read_text(encoding='utf-8-sig')):
                url = urlsplit(link)
                if url.scheme or url.netloc or not url.path:
                    continue
                target = (document.parent / unquote(url.path)).resolve().relative_to(ROOT).as_posix()
                with self.subTest(path=name, link=link):
                    self.assertTrue(distribution_doc(target))

    def test_relative_documentation_links_resolve(self):
        documents = sorted((ROOT / 'docs').rglob('*.md')) + sorted(ROOT.glob('*.md'))
        for document in documents:
            for link in LINK.findall(document.read_text(encoding='utf-8-sig')):
                url = urlsplit(link)
                if url.scheme or url.netloc or not url.path:
                    continue
                with self.subTest(path=document.relative_to(ROOT), link=link):
                    self.assertTrue((document.parent / unquote(url.path)).exists())


if __name__ == '__main__':
    unittest.main()
