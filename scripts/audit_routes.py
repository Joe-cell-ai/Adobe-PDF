#!/usr/bin/env python3
"""Static smoke checks; these do not replace Android build or runtime tests."""
from pathlib import Path
from zipfile import ZipFile
from xml.etree import ElementTree
import re

root = Path(__file__).resolve().parent.parent
main = (root / 'app/src/main/java/com/joecell/adobepdf/MainActivity.kt').read_text()
home = (root / 'app/src/main/java/com/joecell/adobepdf/AdobeHomeActivity.kt').read_text()
engine = (root / 'app/src/main/java/com/joecell/adobepdf/PdfEngine.kt').read_text()
search = (root / 'app/src/main/java/com/joecell/adobepdf/PdfTextSearch.kt').read_text()
names = re.findall(r'PdfTool\("([^"]+)"', home)
assert len(names) == len(set(names)) == 18, f'Expected 18 unique tool cards; got {names}'
routes = main.split('when (toolActionOnOpen) {', 1)[1].split('        }\n    }', 1)[0]
special = {'OCR PDF', 'Compress PDF', 'Images to PDF', 'Merge PDFs', 'Batch PDF workflows'}
missing = [name for name in names if f'"{name}"' not in routes and name not in special]
assert not missing, f'Tool cards with no launch route: {missing}'
for token in ['engine.searchText(', 'engine.getDocumentText(', 'engine.batchProcess(', 'engine.splitToZip(',
              'saveZip.launch(', 'FileProvider.getUriForFile(', 'showCreateFormFieldDialog = true',
              'TextToSpeech(', 'readerListState.animateScrollToItem(']:
    assert token in main, f'Missing reader UI action: {token}'
for token in ['fun searchText(', 'fun getDocumentText(', 'fun batchProcess(', 'fun splitToZip(',
              'fun protectPdf(', 'fun createSearchablePdf(', 'fun addTextFormField(']:
    assert token in engine, f'Missing engine implementation: {token}'
assert 'internal object PdfTextSearch' in search
assert 'not implemented in this app yet' not in main
assert 'name_\\${it.uri}' not in home
manifest = ElementTree.parse(root / 'app/src/main/AndroidManifest.xml').getroot()
app = manifest.find('application')
ns = 'http://schemas.android.com/apk/res/android'
assert app.attrib.get('{' + ns + '}allowBackup') == 'false'
assert app.find('provider') is not None
ElementTree.parse(root / 'app/src/main/res/xml/file_paths.xml')
assert (root / 'app/src/test/java/com/joecell/adobepdf/PdfTextSearchTest.kt').is_file()
print(f'PASS: {len(names)} tool card routes, reader controls, PDF engine methods, file provider, XML, security and tests presence')
print('NOTE: static smoke check only; build, JVM tests and device behavior not tested.')
