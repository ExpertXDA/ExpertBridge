import pathlib
import re
import unittest
from urllib.parse import unquote, urlsplit


ROOT = pathlib.Path(__file__).resolve().parents[2]
LINK = re.compile(r"\[[^\]\n]+\]\(([^\s()]+)\)")


class DocumentationTests(unittest.TestCase):
    def test_language_guides_cover_the_same_pages(self):
        english = {page.name for page in (ROOT / 'docs/en').glob('*.md')}
        russian = {page.name for page in (ROOT / 'docs/ru').glob('*.md')}
        required = {'README.md', 'INSTALL.md', 'CONFIGURATION.md', 'ARCHITECTURE.md', 'PROTOCOL.md',
                    'SDK.md', 'RESOURCES.md', 'PHYSICS.md', 'PHYSICS_ABI_V1.md', 'BUILD.md', 'RELEASE.md',
                    'COMPATIBILITY.md', 'TROUBLESHOOTING.md', 'SECURITY.md', 'NOTICES.md', 'LICENSE.md'}
        self.assertEqual(required, english)
        self.assertEqual(english, russian)

    def test_readme_opens_in_english_and_links_russian(self):
        readme = (ROOT / 'README.md').read_text(encoding='utf-8-sig')
        self.assertLess(readme.index('docs/en/README.md'), readme.index('README.ru.md'))
        self.assertIn('## Install', readme)

    def test_docs_index_lists_english_first(self):
        docs = ROOT / 'docs'
        self.assertEqual({'README.md'}, {page.name for page in docs.glob('*.md')})
        text = (docs / 'README.md').read_text(encoding='utf-8')
        self.assertLess(text.index('en/README.md'), text.index('ru/README.md'))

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
