# PDF feature parity tracker

Last reviewed: 2026-12-19
Repository: `Joe-cell-ai/Adobe-PDF`
Working branch: `feature/sejda-editor-complete`

This checklist compares the native Android implementation with the documented workflows in Stirling PDF, BentoPDF, and Sejda. Status means evidence in this repository, not merely a visible menu item.

**Status definitions**
- **Implemented** — a real local operation exists and has automated or repeatable verification.
- **Partial** — a constrained implementation exists, or UI/engine support is incomplete.
- **Blocked** — the current engine/format model cannot safely deliver the requested behavior without a larger engine or platform change.
- **Unstarted** — no verified implementation found in the current source review.

## Editor and review

| Capability | Status | Current evidence / gap |
|---|---|---|
| Open and render PDFs full-width | Partial | Android PdfRenderer page rendering exists; device-level fit/safe-area checks still required. |
| Remove zoom +/-/Fit controls | Partial | Earlier viewer redesign removed them; verify every viewer state/device. |
| Theme-aware status-bar spacing | Partial | MainActivity sets status bar colors/icons from current UI mode; runtime configuration changes and all screens need verification. |
| Sentence selection in PDF | Partial | PDF text layout/glyph model and native selection ActionMode plumbing exist; verify drag handles, cross-line/range geometry and actual rendered-page coordinate mapping on devices. |
| Selection toolbar limited to Copy, Highlight, Underline, Strikethrough | Partial | ActionMode creates these four items; verify no other system/app actions leak in, and all actions operate on the exact selected glyph quads. |
| Copy selected text | Partial | ActionMode callback is present; verify multi-line selection and clipboard content. |
| Highlight/underline/strike selected text | Partial | Text-markup annotation engine exists; verify selected text quads, save, reopen and rendering. |
| Comments and freehand/shape annotation | Partial | Existing annotation and signature workflows exist; verify each tool, hit targets, persistence and undo. |
| Search within document | Partial | Search state/tooling exists; verify result navigation and scanned-document behavior. |
| Multi-document tabs | Unstarted | No verified tabbed editor workflow found. |
| AI Assistant removal | Unverified / required | User explicitly requires removal from all screens, menus, selection actions and branding. A complete source-wide audit and runtime check are still required; do not add AI entry points. |

## Text and image object editing

| Capability | Status | Current evidence / gap |
|---|---|---|
| Add text | Implemented | PDFBox content-stream append path exists; verify styling/placement UX and reopen. |
| Edit existing text objects | Partial | Direct content-stream replacement handles exact simple printable-ASCII `Tj` runs with a width constraint. It intentionally rejects complex `TJ` arrays, unsupported encodings and nested Form XObjects. Not a general font/size/style/color editor. |
| Preserve existing fonts, metrics and layout during replacement | Partial | Font-aware width check for the narrow direct replacement path; broader font/glyph rewriting remains unsupported. |
| Add images | Implemented | Local image import and PDF image XObject insertion exists; verify placement/resize UI. |
| Select/move/resize existing embedded images | Partial | Embedded image discovery and transform path exists; needs device-level selection/geometry and save/reopen verification across resource reuse, nested XObjects and transforms. |
| Extract embedded images | Implemented | Image export/ZIP and save-to-URI paths exist; verify multiple occurrences and masks/color spaces. |
| Replace existing embedded image object | Partial | Direct page content stream replacement is constrained; nested XObjects, shared resources, masks and complex graphics-state cases need explicit support/rejection. |
| Find and replace text | Partial | Direct simple text-object replacement is not a document-wide safe find/replace implementation. |

## Forms, links, signing and document security

| Capability | Status | Current evidence / gap |
|---|---|---|
| Fill existing AcroForm fields | Partial | AcroForm inspection/fill paths exist; XFA is detected but not interpreted. Verify appearance regeneration and save/reopen. |
| Create form fields | Partial | Text field creation UI/engine exists; dropdown, checkbox, radio, multiline and validation are not yet proven end-to-end. |
| Add links | Partial | URI link annotation workflow exists; verify editing existing links and page destinations. |
| Drawn/typed/image signatures | Partial | Signature placement and drawing paths exist; certificate-backed signing and validation are not implemented. |
| Redaction | Partial | A redaction workflow exists, but secure content removal must be independently verified; visual covering/whiteout is not secure redaction. |
| Password protect / unlock | Partial | PDFBox encryption and password-based unlock paths exist; permissions and encrypted edge cases require tests. |
| Permissions management | Partial | Some protection options exist; full permission matrix and reader compatibility require verification. |
| Undo/redo | Partial | Snapshot-based history exists; verify every mutation, undo/redo sequencing, file replacement and memory cleanup. |
| Save/export | Partial | SAF save and reopen verification exist; verify all result types, provider URIs and large files. |

## Page management

| Capability | Status | Current evidence / gap |
|---|---|---|
| Merge PDFs | Implemented | PDFMergerUtility path exists; bookmarks/forms/metadata merge behavior needs tests. |
| Extract pages | Implemented | Page extraction path exists; verify arbitrary page selections. |
| Reorder pages | Partial | Organizer page-order state and document rebuild path exist; drag interaction and persistence need device checks. |
| Rotate pages | Implemented | Page rotation/rebuild path exists; verify mixed rotations and crop boxes. |
| Delete pages | Partial | Organizer rebuild can omit pages; verify empty/invalid selection and final-page safeguards. |
| Duplicate pages | Partial | Rebuild supports repeated source indices; verify duplicate UI and links/annotations. |
| Split by ranges/bookmarks/text/size | Unstarted | No verified split workflow found. |
| Crop pages | Partial | Crop dialog/engine path exists; verify crop-box vs media-box behavior and rotated pages. |
| Page thumbnails and visual organizer | Partial | Organizer screen exists; drag/drop, selection, thumbnails and persistence need instrumentation checks. |

## Toolkit inspired by Stirling, BentoPDF and Sejda

| Capability | Status | Current evidence / gap |
|---|---|---|
| OCR / searchable scans | Partial | On-device ML Kit OCR dependencies and OCR workflow exist; verify text-layer positioning, languages and searchable output. |
| Compress PDF | Partial | Image-quality compression path exists and is described as flattening; not a structure-preserving optimizer. |
| Repair damaged PDF | Unstarted | No robust repair/recovery implementation. |
| Metadata edit/remove | Implemented | PDF document information/XMP removal and metadata editing paths exist; verify round-trip. |
| Bookmarks / outline edit | Unstarted | No verified outline editor. |
| Attachments add/extract/remove | Unstarted | No verified embedded-file manager. |
| Page numbers | Implemented in source; CI pending | Native vector text is appended to each page without flattening existing content. UI exposes starting number, prefix, suffix and font size; automated option-validation tests added. Promote to fully implemented after CI and save/reopen fixture verification. |
| Watermark / header / footer | Partial | Add-text/image overlays are building blocks, but no complete batch layout tool is verified. |
| Convert PDF pages to images | Implemented | Page image export to ZIP exists; verify format/quality/range. |
| Convert images to PDF | Implemented | Image-to-PDF workflow exists; verify orientation, multipage and large images. |
| PDF to Word/Excel/PowerPoint/HTML | Blocked | No compatible native conversion engine currently integrated; reliable layout-preserving conversion needs a dedicated converter. |
| Word/Office/HTML to PDF | Blocked | Android platform alone does not provide robust Office rendering; requires an offline converter/runtime or optional backend. |
| Protect/unlock/password | Partial | PDFBox encryption path exists; permissions and compatibility need tests. |
| Compare two PDFs | Unstarted | No verified text/visual diff engine or comparison UI. |
| Remove annotations | Unstarted | Existing annotation listing/deletion is not yet a verified bulk removal tool. |
| Flatten forms/annotations | Unstarted | No verified dedicated flatten workflow. |
| Sanitize JavaScript/embedded files | Unstarted | No verified sanitizer. |
| Accessibility/PDF-UA validation | Blocked | Requires a dedicated validator and tagged-PDF structure analysis. |
| Timestamp/certificate signing | Blocked | Requires certificate/key handling and compatible cryptographic signing/validation support. |
| Bates numbering / page labels / booklet layout | Unstarted | No verified implementation. |
| Deskew / scanned-photo detection / cleanup | Unstarted | OCR is a starting point; these are separate image-processing workflows. |
| Batch tool chains | Unstarted | No verified local automation pipeline. |

## Reference workflow notes

- **Stirling PDF** documents a PDF text editor, page editor, merge, compare, compress, convert, OCR, redact, signing, security, metadata, bookmarks, crop, page numbering, attachments, forms and repair. Its tool list distinguishes local/desktop from server-dependent tools.
- **BentoPDF** documents a browser-local editor with text insertion, annotation, highlight, underline, strikeout, comments, redaction, shapes, images and search, plus bookmark/page-label/page-number/watermark utilities. Its local-first model is a useful privacy target.
- **Sejda** documents selecting existing text to edit font family, size, bold/italic and color; dragging/resizing images; filling/creating forms; editing links; shapes; find/replace; annotations; then applying changes and downloading. Scanned-page text editing is explicitly unsupported by its web editor.

## Engineering constraints and next implementation order

1. Complete and device-test the existing text-selection ActionMode path. The viewer renders page bitmaps, so selection geometry must be mapped from extracted PDF glyph positions to the displayed page coordinates. Never show AI actions.
2. Expand safe text-object editing only where PDF content streams, font encoding and glyph metrics are understood. Reject unsupported structures with a clear message; do not substitute whiteout/rasterization and call it native editing.
3. Test embedded-image transforms against nested Form XObjects, reused resources, clipping, masks and nontrivial matrices before enabling those cases.
4. Verify every existing editor action through mutation → save → reopen → visual/content assertion. Add tests for undo/redo and SAF export.
5. Prioritize low-risk local tools (page operations, metadata, page numbers/watermarks, attachment/bookmark management) before converters/repair that need a separate engine.
6. Keep documents on-device by default. Any optional backend must be explicit, opt-in, disclose where the file goes, and never be silently invoked.

**No feature is marked fully complete solely because a button or dialog exists.** Status should be promoted only after an automated test or repeatable device test proves the output survives reopening.

## Latest verified CI (10 December 2026 review)

- Branch head reviewed: `8bf92c2db42e0e7a832db9a36ed4c8d854948157`.
- Android CI run #377 (`48216348116`) completed successfully. Unit tests, debug APK build and APK upload all passed.
- Artifact: `adobe-pdf-debug-apk`, ID `16243805776`, 45,979,620 bytes, SHA-256 `a2fee09d079a28863788e392a17b9e764ef723f762af7e1169140a6727f8ca87`. This is a CI debug artifact, not a device-verified release.
- No emulator/device instrumentation run is configured in the workflow. Gesture accuracy, floating toolbar placement and save/reopen behavior still require device QA.
- The four selection actions and glyph-range-to-PDF-annotation implementation are present in source. Keep them **Partial** until physical-device selection, multi-line geometry, annotation appearance and reopen tests pass.

## PDF engine assessment

The current app uses PdfBox-Android plus Android PdfRenderer. This is a reasonable local engine for page manipulation, standard annotations, form fields, metadata, text extraction and carefully constrained content-stream edits. It is not a general-purpose object editor: arbitrary font subsetting/encodings, glyph positioning, nested Form XObjects, clipping and shared resources make reliable in-place text/image replacement substantially more involved. Continue to reject unsupported structures rather than flattening or painting over them.

A separate open-source project, [Editor PDF](https://github.com/ahuttener/editor-pdf), documents an on-device architecture built around MuPDF, Tesseract, PDF.js, Fabric.js and pdf-lib. Its feature list is a useful engineering reference, but its repository is AGPL-3.0 and includes MuPDF under AGPL-3.0. Reusing or embedding that implementation in a differently licensed/distributed app requires a deliberate license review; it is not a drop-in permissively licensed Android SDK. MuPDF also offers commercial licensing, which would need evaluation and approval before adoption. Do not copy its code or vendor its engine without resolving licensing.

Suggested engine decision:
1. Keep PdfBox-Android for the existing local operations and safe annotations.
2. Prototype MuPDF Android integration on a disposable branch/build only after deciding AGPL compliance versus a commercial license.
3. Evaluate a commercial Android SDK (for example Apryse or Nutrient) against the required existing-text and embedded-image object editing, offline behavior, accessibility, APK size and licensing cost before committing to a dependency.
4. Keep Office/PDF round-trip conversion and robust damaged-file repair marked Blocked until an actual compatible local engine is selected and tested. Image/PDF and text extraction paths can remain local.

## Selection implementation evidence

- `PdfEngine.getPageTextLayout` extracts PDF glyph positions using PDFTextStripper.
- `MainActivity.PdfPagePreview` maps touch coordinates to glyph coordinates and supports long-press word selection plus drag handles.
- `MainActivity` exposes Copy, Highlight, Underline and Strikethrough only in the selection ActionMode.
- `PdfEngine.addTextMarkupForSelection` creates standard PDF text-markup annotations and reopens the saved file to verify the annotation and quad points.
- These are source-level and CI-tested paths, not proof of gesture usability on a physical Android device. Cross-line glyph grouping, rotated pages and OCR-derived glyph mapping remain limitations.


## Latest scheduled review — 13 December 2026

- Branch head before this review: db10ed5a0109f5a13d5f0cc4d15da514b5546af1.
- Latest CI run #380 (48924570009) completed successfully. All steps passed: SDK setup, unit tests, debug APK build and artifact upload.
- Artifact: adobe-pdf-debug-apk, ID 16595121017, 45,979,664 bytes, SHA-256 ca3d82a0f8181d28b23c2e491eb1b03deda400b3cb9a5dd4fa92887d5ef9266d, expires 12 March 2027. CI debug artifact only; not device-verified.
- Run #379 (48924551601) also passed on parent commit cca62293c2c1979f80519e31f7d7b2062facc5b5; its artifact is not the latest branch build.
- Selection-range validation uses the exact extracted text length passed by the viewer. Its tests passed in run #380. This proves range validation, not device-level selection geometry or annotation appearance.
- Source inspection confirms the ActionMode adds exactly Copy, Highlight, Underline and Strikethrough. No AI action appears in that inspected block; this is not a full resource/runtime audit.
- The workflow has no emulator or physical-device instrumentation job. Selection remains Partial until gesture, multiline, rotation, coordinate mapping and save/reopen checks pass.

## Native editing engine decision research — 13 December 2026

Reference workflows were rechecked against current official documentation:

- Stirling lists 57 in-app tools plus 48 conversions, including text/image editing, page formatting, comparison, compression, OCR, security, metadata, bookmarks, crop, page numbers and attachments. Its redaction guide distinguishes permanent removal from drawing a covering rectangle.
- BentoPDF documents local browser editing for annotations, search, comments, shapes, images and redaction, plus separate tools for existing-text editing, bookmarks, page labels/numbers, attachments, comparison and repair. Its docs describe local processing and AGPL/commercial licensing.
- Sejda documents existing-text font/size/style/color editing, image movement/resizing, links, forms, shapes, annotations, signatures and explicit apply/save. Its editor states scanned image-only documents cannot have existing text edited until OCR creates a text layer.

### Engine evaluation outcome

| Candidate | Relevant capability | Deployment/licensing implication | Assessment |
|---|---|---|---|
| Nutrient Android SDK | Official Android guide documents in-place text editing with font, size, color, bold/italic, paragraph movement/resizing; broader SDK includes page editing and annotations. | Commercial SDK; content editing is a separately licensed capability. Android package access requires vendor portal/trial. | Strongest directly documented Android fit for a time-boxed prototype. Obtain trial/quote and test offline behavior, image-object editing, export fidelity, APK size and SAF integration before adoption. |
| Apryse Android SDK | Official content-editing docs describe existing text/image editing, move/delete/resize and text reflow modes. | Commercial SDK; pricing, licence and redistribution terms require vendor evaluation. | Strong alternative; prototype against complex PDFs and compare edit fidelity and customization. |
| MuPDF Android | Native Android library and deep PDF engine. | AGPL requires releasing the complete app under a compatible licence with restrictions on proprietary dependencies, or purchasing a commercial licence. | Technically viable but licensing is a gating decision, not a drop-in dependency. |
| Current PDFBox-Android | Local page operations, extraction, standard annotations, forms, metadata and constrained content-stream edits. | Existing dependency; no new commercial licence. | Retain for supported operations. Do not claim arbitrary content editing. |

Decision: Do not add a commercial SDK without an explicit licence/cost decision. Prepare an isolated proof-of-concept only after vendor trial access is available. Keep production on PDFBox for safe operations until candidates pass fixture-based fidelity tests. Evaluate only on-device SDK routes; do not send user PDFs to vendor cloud services.

### Immediate engineering queue

1. Add instrumented selection tests on emulator/device: multiline, rotated page, scaled page and stale-selection cases.
2. Build representative PDF fixtures: standard fonts, subset fonts, Type0/CID fonts, RTL text, mixed TJ arrays, transparency masks, reused image XObjects, nested Form XObjects and rotated/cropped pages.
3. Run candidate SDK text/image edits against fixtures; compare text extraction, rendered page pixels, resources, annotations and reopened output.
4. Keep the four-action selection menu and full AI-entry-point audit as acceptance checks.
5. Continue local toolkit work (bookmarks, attachments, page numbers, headers/footers) only with round-trip tests; keep conversion/repair blocked until engine support is established.

No PR was opened, no changes were made to main, and no device test was available during this review.


## Scheduled repository review — 14 December 2026

- Branch head reviewed: `3cd24a95c56027dec4be14a3f8f14c2a5df43969`.
- Android CI run #381 (`49057274167`) completed successfully on this exact branch head. The build job completed SDK setup, unit tests, debug APK build and artifact upload with success.
- Artifact: `adobe-pdf-debug-apk`, ID `16652201682`, size 45,979,664 bytes, SHA-256 `73f0350cbd1baea5a7c405d4f31717aed133f9ed2f5aaf2ac58bd40edbfc4ee0`, expires 13 March 2027. This is a CI debug APK, not a physical-device-verified release.
- No new application source changes were made in this review. No new unit tests or instrumentation tests were added.
- A source scan of the complete tracked Kotlin/XML application and test files found no occurrences of `AI Assistant`, `Ask AI`, `Simplify` or `Define` in `MainActivity.kt`, `AdobeHomeActivity.kt`, `AndroidManifest.xml` or the inspected test source. This is evidence for those tracked files only; it does not prove absence of runtime strings in dependency/system UI or generated content.
- The current workflow has no emulator/physical-device instrumentation job. Selection gestures, annotation visual appearance, rotated-page coordinate mapping, save/reopen and editor workflows remain unverified on device.
- Open PR list was empty at review time. Do not open a PR until the consolidated implementation and checks are complete.
- Current production-engine limitation remains unchanged: PDFBox-Android supports constrained text content-stream edits, but arbitrary font/encoding/glyph rewriting and complex embedded-image transforms remain partial. Do not replace these with whiteout or rasterization and label them native editing.


## Scheduled repository review — 15 December 2026

- Branch head reviewed: `a90957a4892d14cc3a4de73968ca3b7f010064ec`.
- Android CI run #382 (`49200821222`) completed successfully on this exact branch head. The single build job passed all workflow steps: checkout, Java/Gradle setup, Android SDK setup, unit tests, debug APK build and artifact upload.
- Artifact: `adobe-pdf-debug-apk`, ID `16712079605`, 45,979,664 bytes, SHA-256 `59d4c046e22a0a2b0889dde9763569d6951949be01820358ce53ec8efaddd5ce`, expires 14 March 2027. This is a CI debug APK, not a physical-device-verified release.
- The branch head contains the December 14 parity/audit documentation commit. No application source or tests changed in that commit; the successful CI run confirms the current branch builds but does not add new editor capabilities.
- Current selection validation helper `PdfEditorValidation.requireTextRange` validates a half-open UTF-16 String index range against the extracted page text length. Unit tests cover valid boundaries, negative offsets, empty ranges, out-of-range end and negative text length. This validates range bounds only; it does not prove the glyph-to-screen mapping, multi-line selection, rotated-page behavior or selection-handle UX.
- The workflow has no emulator/physical-device instrumentation job. Device-level text selection, four-action toolbar placement, annotation rendering and save/reopen behavior remain unverified.
- The latest branch source inventory includes `MainActivity.kt`, `AdobeHomeActivity.kt`, `PdfEngine.kt`, validation/geometry/history helpers and unit tests. The selection ActionMode is documented in source as Copy, Highlight, Underline and Strikethrough only. Keep the selection feature Partial until device testing proves those actions operate on the exact selected glyph quads and persist after reopening.
- The current engine still has no general existing-text or arbitrary embedded-image object editor. PDFBox's constrained content-stream text replacement and simple image transformations must not be described as full Sejda/Acrobat parity.
- Historical PR #39 (`Fix embedded image transform compilation failure`) is closed and merged into main. It is not the pending consolidated PR for this work. No new PR was opened for this branch review.
- The source-level AI string checks recorded in the previous review are not a full runtime audit; retain AI Assistant removal as required and verify every menu, resource, selection action and branding surface before release.

### Current acceptance gate

1. Add/run Android instrumentation for text selection: long press, drag handles, multiline text, scaled display, rotated/cropped pages and stale selection.
2. For Copy/Highlight/Underline/Strikethrough, verify exact selected text/quads, save, reopen and render; selection toolbar must contain no AI actions.
3. Exercise the editor against representative PDFs with subset and Type0/CID fonts, kerning arrays, RTL text, nested Form XObjects, reused images, masks and nontrivial transforms. Unsupported cases must be rejected safely.
4. Require mutation → save/export → reopen → content/render assertion for each tool before promoting Partial to Implemented.
5. Keep office conversion and robust repair Blocked until a compatible local engine is integrated and tested. Keep all document processing local by default.


## 2026-12-16 repository and CI audit

- Branch head at start of review: `797cd6dc13f61e9dc2b2369374909cb7e0ee1409`.
- Workflow run #383 for that exact SHA completed successfully on 2026-12-15. Its single Android build job completed all nine principal steps: checkout, Java/Gradle setup, Android SDK setup, unit tests, debug APK build and artifact upload.
- Run URL: https://github.com/Joe-cell-ai/Adobe-PDF/actions/runs/49449579128
- Artifact: `adobe-pdf-debug-apk`, artifact ID `16838065287`, 45,979,665 bytes, SHA-256 `ecbd2498bc2a5457f2c7386ef00b319be363bdcb9dc8d857b9bfe2f5c6bbf700`, expires 2027-03-15T02:46:43Z.
- Artifact download: https://api.github.com/repos/Joe-cell-ai/Adobe-PDF/actions/artifacts/16838065287/zip
- The workflow verifies JVM unit tests and assembles a debug APK. It does not run Android instrumentation tests or physical-device interaction checks. No device result is inferred from CI.
- The source tree inspected includes `MainActivity.kt`, `AdobeHomeActivity.kt`, `PdfEngine.kt`, `PdfEditorValidation.kt`, `PdfEditorGeometry.kt`, `PdfEditHistory.kt`, and the corresponding JVM test files. Existing page extraction/rebuild/rotation, merge, add-text, markup, form, metadata, image extraction/transformation and OCR code remains as described above; constrained operations are not promoted to general Acrobat-equivalent capabilities.
- The editor UI explicitly describes added text as an overlay. That is not existing-text object editing. Compression explicitly rasterizes pages and loses selectable text/vector/form/link/annotation structure; it must remain labelled as a lossy option.
- No open PR was returned by the repository's open-pull-request listing at this audit. The one consolidated PR remains deferred.
- No source implementation was changed during this audit. This commit only records CI evidence and preserves honest capability classifications.
- AI-removal status remains **Unverified** globally. A narrow string scan of selected Kotlin/manifest files is not sufficient to certify all menus, resources, accessibility labels, system actions and runtime entry points.
- Latest audit date: 2026-12-16.


## 18 December 2026 live repository reconciliation

- Current feature branch ref at review: `7e43664147c2a7c68096c291ccf55105caa7d43b`.
- Latest push-triggered feature-branch CI for that exact SHA: run #389 (`49966839266`), completed successfully. Unit tests, debug APK assembly and artifact upload all passed.
- Artifact: `adobe-pdf-debug-apk`, ID `17076708412`, 45,985,582 bytes, expires 17 March 2027. This is a CI debug artifact, not a device-tested release.
- Run #390 (`49966853647`) also passed but was dispatched against older feature commit `4e038416d804707e2b3c3ceeb38d2ed50ac54d24`; it is not newer code than branch head #389.
- The repository's `main` branch has advanced independently to `4aeff43bed073579a2a16a44e976b75bf4a332b0`. It contains a 17 December audited-source import (`e2dc414`) adding document-wide search, Android TTS read-aloud, batch workflows, split-to-ZIP, FileProvider sharing, and related routing/security changes. **Those changes are not present on this feature branch.** Do not describe them as implemented in this branch or build an APK from main as the feature-branch deliverable. A deliberate source reconciliation is required before the final PR; no automatic overwrite or main-branch commit is authorized.
- The current feature branch's native vector page-number operation and its validation tests are present. CI #389 proves the branch compiles and its JVM tests pass, but no PDF fixture round-trip assertion or device rendering test was found for page-number placement. Keep the feature **Partial** until save/reopen and visual placement are verified.
- No Android emulator/device instrumentation run was found in the workflow. No physical-device result is available.
- No open PR was found at the time of review.

### Reconciliation risks in the newer main-branch import

The main-branch audit describes useful routes but explicitly records limitations: compression rasterizes pages and loses selectable text, vectors, forms and links; redaction rasterizes the document to remove source objects but loses PDF semantics; OCR uses the bundled Latin model and needs rotated/non-Latin testing; drawn/typed signatures are not certificate-backed digital signatures. These must remain accurately labelled. The import is not evidence of Acrobat parity and should be reviewed against this branch before integration.


## 2026-12-19 implementation note

- Added `PdfTextSearch.matches()` as a bounded, locale-independent substring search helper over extracted page text. It returns page index, normalized context excerpt, and UTF-16 text offset; invalid negative page indices and result limits are rejected.
- Added JVM tests for case-insensitive matches, page/offset preservation, empty/missing terms, result limits, overlapping terms, and invalid arguments.
- This is the search algorithm layer only. It does **not** by itself establish that the viewer search UI is wired to it or that search results navigate/highlight correctly. Keep document-wide search **Partial** until UI integration and save/open/device tests are verified.
- Branch reconciliation remains necessary: `main` contains a larger reader/tool change set (including search UI, text-to-speech, batch processing, split-to-ZIP and FileProvider sharing) that is not yet integrated into this branch. Do not merge the broad `MainActivity.kt`/`PdfEngine.kt` changes without reviewing their interaction with this branch's editing work.
