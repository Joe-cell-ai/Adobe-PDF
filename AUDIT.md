# PDF Workspace — source audit (17 December 2026)

## Scope and verification

Input: user-supplied `Adobe-PDF-main.zip`, containing a Kotlin/Jetpack Compose Android application, not a web application or Adobe's source code. Inspected the Home / Tools routing, MainActivity launch and click actions, PdfEngine operations, Android manifest, README, unit tests and CI. Compared capability categories with the supplied Stirling, BentoPDF and Sejda references. Source-level static inspection is not equivalent to running the app.

The **18 Home Tools catalog cards** were checked against their dispatch routes. All 18 have a dispatch path after these changes; batch and split are now implemented rather than just forwarding to a generic organizer. This is a routing audit, **not** proof that all PDF formats, inputs, export outcomes or device UIs work.

### Tool-by-tool route status

| Home Tools option | Action / output | Status / caveat |
|---|---|---|
| Edit PDF | Main editor: text, image, markup and links | Present; existing-text rewrite limited to simple supported text objects; region replacement rasterizes |
| Fill & Sign | Typed and drawn visible signatures; form-value dialog | Present; not certificate-backed digital signing |
| Add form fields | Form discovery, filling, and new text field | Fixed missing creation path from form dialog; only text-field creation |
| Add comments | Sticky-note annotation dialog | Present; review threads and cloud sync unavailable |
| Organize pages | Select, move, rotate, duplicate, extract, delete | Present; verify imported page resources and links on complex PDFs |
| Batch PDF workflows | Rotate, metadata removal, OCR or compress up to 100 selected PDFs; ZIP and report | Added; sequential local processing, file-level errors logged |
| Merge PDFs | Android multi-select, PDF merge | Present |
| Split PDF | Separate PDF for each page, ZIP output | Added; previously routed to organizer without actually splitting |
| Remove blank pages | Heuristic blank-page removal | Present; visually inspect results |
| Compress PDF | Rasterize pages to JPEG, rebuild PDF | Present; loses text/vectors/forms/links and may grow PDFs |
| Crop PDF | Set page crop rectangles | Present; crop hides content, not redaction |
| OCR PDF | Latin ML Kit on-device text-layer OCR | Present; rotated pages / other scripts require testing |
| PDF to images | Page-range JPEGs in ZIP | Fixed; export no longer masquerades as PDF edit; Save ZIP surfaced in viewer |
| Images to PDF | Android multi-select images and merge | Present |
| Protect PDF | PDFBox password and 128-bit encryption | Fixed password-aware reopening/verification; encrypted draft not opened in unpassworded renderer; user and owner passwords required |
| Unlock PDF | Reopen with correct password and strip protection | Present; no password recovery or bypass |
| Redact PDF | Rasterize to remove source object layer | Present; loses other PDF semantics; visual verification mandatory |
| Edit metadata | Update PDF document information | Present; draft workflow now targets current edited document |

### Reader control and safety corrections

- **Find in document** previously showed an inert text field; now finds case-insensitive matches in selectable text, displays snippets and takes the reader to the associated page.
- **Read aloud** previously only toggled an icon; now uses the Android TTS engine to speak extracted text in bounded chunks with a stop action. An installed, initialized speech engine is required. There is no synchronized line highlighting.
- **Liquid Mode** was a dialog stating "not implemented". Replaced the misleading label with an explicitly named **Text reading view** that displays extracted selectable text, with vertical scrolling. It is not Adobe Liquid Mode or layout-aware reflow.
- **Save ZIP** added to the reader for page-image and split export results, not only the workspace tool screen.
- **Share PDF** from a cached draft now uses a content URI from FileProvider; no raw `file://` URI is passed to receiving apps.
- **Android backup disabled** so cache and app-managed metadata are not eligible for normal app backup. Revisit platform/device exceptions during a formal security review.
- **Recent document display-name persistence** used an escaped Kotlin interpolation in the preference key. Corrected to save the actual URI key.
- **App display label** changed to PDF Workspace to distinguish independent software from proprietary Adobe Acrobat and Reader. No Adobe source/assets are included.

### Not implemented or only partial (must not be advertised as complete)

- Genuine Adobe Reader/Acrobat exact visual or functional parity, proprietary Liquid Mode, Adobe cloud features, cross-device synchronization and collaboration.
- Qualified or certificate-based **digital signatures**, PKI validation, trusted timestamps and long-term validation. Typed/drawn signature **marks** are not digital signatures.
- PDF/A and advanced preflight, PDF/UA accessibility conformance, tagged structural reflow, automatic form extraction, advanced accessibility reading order, editable XFA dynamic forms, full form designer with radio/checkbox widgets.
- OCR beyond bundled Latin text, scanned handwriting recognition, reliable OCR text geometry on rotated and unusual page boxes.
- Lossless/vector-preserving optimization, high-fidelity text edit and replacement across arbitrary fonts/encodings, advanced redaction audit or enterprise policy enforcement.
- Batch UI with persistent multi-job queues, pause/resume or scheduled workflows. A single batch can include up to 100 PDFs.
- PDF to Word/Excel/PPT, e-signing services, PDF comparisons, attachment extraction, layers, 3D PDF, advanced bookmark editing, complete annotation review workflows.
- Browser-based local-first web tool collection: this project is a native **Android** app and handles selected PDFs on-device; it is not a clone of BentoPDF's browser app.

### Testing and deployment notes

- Original source archive passed ZIP integrity check.
- Static route audit: 18 of 18 Home Tools entries map to action routes. New pure search helper `PdfTextSearch` has JVM test cases for case-insensitive search, absence and result limits.
- No Android SDK/Gradle/Kotlin compiler is installed in this execution container. Android build, JVM tests, emulator tests and APK installation could **not** be run here. `.github/workflows/android.yml` still configures a Gradle 8.9 / Android SDK 35 / JDK 17 CI build and unit test job; a successful CI result is not claimed.
- Verify with fresh and password-protected PDFs: open/reader/zoom; search and jump; TTS; ordinary/edit-form-field and XFA documents; split/ZIP export; batch mixed valid/invalid inputs; encryption save and open with password; rotate/crop/markups/signature; OCR scan and non-Latin scans; accessibility/dark mode; storage permission and canceled export.
- Security-sensitive redaction, PDF password handling and signature trust need independent tests and specialized review prior to deployment. The current security permissions are advisory to third-party readers; password strength and file-sharing controls matter.

## Repository map

- `app/src/main/java/com/joecell/adobepdf/AdobeHomeActivity.kt`: home screen, recent documents, spaces, and 18-tool catalog.
- `app/src/main/java/com/joecell/adobepdf/MainActivity.kt`: reader, editor UI, route handlers, search, speech, batch, export and save.
- `app/src/main/java/com/joecell/adobepdf/PdfEngine.kt`: PDFBox processing, ML Kit OCR, form/annotation edits, split and batch engine.
- `app/src/main/java/com/joecell/adobepdf/PdfTextSearch.kt`: pure testable match logic.
- `app/src/main/res/xml/file_paths.xml` and `AndroidManifest.xml`: safe share URI declaration.
- `app/src/test/`: existing JVM tests plus new text-search tests.

This app is an independent PDF workspace inspired by categories of the referenced products; it is not and cannot be claimed to be an exact copy of Adobe Reader.
