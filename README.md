# Adobe PDF

A privacy-first, open-source native Android PDF workspace built from scratch.

## Implemented on main

- Native Kotlin + Jetpack Compose Android app
- Android Storage Access Framework PDF selection and export
- On-device PDF reader with continuous page rendering and pinch-to-zoom
- Page organizer with thumbnails, selection, reorder, delete, duplicate, extract and rotate operations
- Local PDF merge, page extraction, crop, blank-page detection/removal, page rotation and multi-tool page organizer
- PDF editor overlays: add text, insert an image, add a highlight rectangle and add a typed italic signature
- Offline OCR using the bundled ML Kit Latin text model; create a searchable PDF by adding an invisible text layer to scanned pages
- Convert multiple images into a multi-page PDF
- Compress image-heavy PDFs by rendering pages to JPEG and rebuilding a smaller PDF
- PDF sticky-note annotations and clickable HTTP/HTTPS link annotations
- On-device document-wide text search with page-jump results, selectable-text reflow reading view and Android text-to-speech playback
- Batch processing for rotate, remove metadata, OCR and compress; per-file error report packaged into one ZIP
- Safe sharing of cached edited PDFs through Android FileProvider rather than exposed file:// URIs
- Edit or remove standard PDF metadata, including embedded XMP metadata
- Password-protect PDFs with separate user and owner passwords (128-bit encryption); decrypt/unlock with the correct supplied password
- Edited files are exported as separate PDFs; the source document is not overwritten
- No account or cloud upload is required for these local operations

## Build

Use Android Studio with JDK 17 and Android SDK 35. Open the repository and run the `:app` configuration. GitHub Actions builds a debug APK and publishes it as a workflow artifact after CI passes.

## Next roadmap

- Rotated-page OCR coordinate correction and additional OCR positioning tests
- PDF-to-image export with page-range and output-quality controls
- Safer handling and compatibility tests for encrypted PDFs and AcroForm variants
- Accessibility review, dark theme, large-file memory testing and release hardening
- Evaluate text/vector-preserving compression without adding large runtime dependencies

## Feature references

- [Stirling PDF](https://stirling.com/app) — advanced processing, OCR, security and batch workflows
- [BentoPDF](https://www.bentopdf.com/) — local-first tool collection and page workflows
- [Sejda PDF Editor](https://www.sejda.com/pdf-editor) — document editing, annotations, forms and signatures

Compression currently rasterises page content, so selectable text, vector graphics and form elements are not preserved in the compressed copy. Keep the original when those properties matter. Annotation and web-link placement currently targets page 1 with a preset position. Free-position text uses page-relative percentages. Permanent redaction rebuilds all pages as images after painting the selected region, so the output no longer contains the original selectable text, vectors, annotations, links or form fields; keep the source file. AcroForm filling supports standard text-like fields and may not support every specialized field type. Password protection uses standard 128-bit PDF encryption; it is not a substitute for secure file sharing or a strong password. These products are feature references, not bundled source code, branding or assets. This project is independently implemented. Review third-party library licences and attribution requirements before redistribution.


## Phase 8–9 completion batch

- Page-relative text placement with configurable page, X/Y position and font size
- Interactive AcroForm field discovery and field-value updates
- Permanent redaction by rasterizing pages and replacing the selected region with black pixels
- Metadata fields can now be cleared by submitting empty values

The redaction workflow intentionally flattens the output to prevent recovery of the redacted page content from the PDF object layer. Verify redacted output visually before sharing; the source document is never overwritten.


- Handwritten signature drawing pad with vector stroke output
- Selected launcher icon concept B applied as an adaptive purple/cyan icon, with a legacy fallback for older Android versions


## Editor placement, safety and verification

- Text and images can be positioned with a page-relative drag control; image width can be adjusted as a percentage of page width.
- Typed and drawn signatures, sticky notes and web links support choosing a target page.
- Permanent redaction flattens every page and paints the selected region into the page image. It deliberately removes the original text/vector layer, annotations, links, form fields and document metadata from the output. Always inspect the result before sharing; keep the untouched source.
- PDF link URLs are restricted to HTTP and HTTPS. Page indices and normalized redaction/placement coordinates are validated.
- CI runs JVM unit tests for page bounds, normalized coordinates, redaction rectangles and safe link schemes before assembling the debug APK.
- OCR currently uses the bundled Latin model only to avoid shipping multiple large language models in the APK. Other scripts are not included in this build.
- OCR coordinates on rotated/nonstandard PDFs and password-protection interoperability still require device-level testing in multiple PDF readers. PDF permission flags are advisory in some readers and should not be treated as DRM.
- Compression remains a raster-based size-reduction mode; it trades searchable text and vector fidelity for smaller image-based output. Choose the original file when editability matters.


## APK size controls

- GitHub Actions produces one universal debug APK containing the configured Android ABIs, so users install a single file.
- Release builds enable code shrinking and resource shrinking.
- OCR intentionally includes only the Latin recognition model in this version; extra bundled scripts would increase install size substantially.


## Local PDF toolkit additions

The current feature branch adds a page crop tool (normalized crop rectangle applied to all pages), on-device blank-page detection/removal, metadata removal, password-based PDF unlocking, and a PDF Multi Tool shortcut to the page organizer. Blank-page detection is heuristic: it treats pages with very little dark pixel content as blank, so inspect the output before sharing documents containing faint scans, pale diagrams or intentionally empty pages. Unlocking requires the document's correct password and does not bypass encryption. The original input is never overwritten.

The editor remains a native offline implementation. Existing editing actions include positioned text, image insertion, highlights, sticky notes, links, drawn/typed signatures, redaction and AcroForm filling where supported. Some advanced Sejda/BentoPDF capabilities (such as full reflow editing of existing text, XFA forms, advanced form creation, vector-preserving compression, and digital-signature certificate workflows) are not claimed by this build.

## Audit and implementation caveats (December 2026)

The Tools listing is routed to real operations, but **this is not Adobe Acrobat Reader, nor an exact visual or functional replica**. Adobe's proprietary Liquid Mode, PDF accessibility heuristics, certificate-based digital signatures, cloud collaboration, scripting/Preflight, advanced conversion, and complex/XFA forms are not implemented. "Text reading view" is selectable PDF text in extraction order, not genuine Adobe Liquid Mode. Drawn/typed signatures are visible marks, **not cryptographic digital signatures**. Read-aloud uses the Android system's installed speech engine and cannot read images before OCR. Image export produces JPEGs in ZIP and does not change the current PDF. Batch workflows perform selected actions locally and report failures in `batch_report.txt`; processed PDFs are not uploaded.

See `AUDIT.md` for the feature-by-feature status, security constraints and verification requirements. This source archive requires Android SDK 35, JDK 17, and Gradle 8.9 to compile. Test generated PDFs on real devices and third-party readers before production use.

## Audited source import

The source snapshot supplied as `Adobe-PDF-audited-2026-12-17.zip` was imported into this repository's `main` branch. Its route-audit script reports 18 tool-card routes and the associated reader, engine, file-provider, XML, security and test-presence checks. This is a static smoke check, not a substitute for Android unit tests, a successful APK build or device validation. See [AUDIT.md](AUDIT.md) for the snapshot's documented limitations.
