package com.joecell.adobepdf

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.graphics.BitmapFactory
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.google.android.gms.tasks.Tasks
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSString
import com.tom_roush.pdfbox.cos.COSFloat
import com.tom_roush.pdfbox.cos.COSNumber
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.common.PDStream
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationTextMarkup
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationText
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDAcroForm
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionURI
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdfparser.PDFStreamParser
import com.tom_roush.pdfbox.pdfwriter.ContentStreamWriter
import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.util.Matrix
import java.io.File
import java.io.FileOutputStream
import java.io.ByteArrayOutputStream

/**
 * Returns true only for a TJ array containing exactly one string with the requested text.
 * Splitting strings or numeric adjustment operands can carry intentional glyph positioning,
 * so direct replacement must not collapse those structures.
 */
internal fun isSingleStringTextArray(array: COSArray, expectedText: String): Boolean {
    if (array.size() != 1) return false
    return (array.getObject(0) as? COSString)?.getASCII() == expectedText
}

/** Capability report for AcroForm/XFA documents. XFA packets are detected and preserved, not interpreted. */
data class PdfFormFieldInfo(val name: String, val type: String, val value: String, val readOnly: Boolean, val required: Boolean)
data class PdfFormCapabilities(val hasAcroForm: Boolean, val hasXfaPacket: Boolean, val fields: List<PdfFormFieldInfo>)
data class PdfAnnotationInfo(val index: Int, val subtype: String, val contents: String, val x: Float, val y: Float, val width: Float, val height: Float, val readOnly: Boolean)
data class PdfPageText(val text: String, val pageIndex: Int)
data class PdfSearchMatch(val pageIndex: Int, val excerpt: String, val offset: Int)
data class PdfBatchResult(val archive: File, val succeeded: Int, val failed: Int)
data class PdfTextGlyph(val start: Int, val end: Int, val x: Float, val top: Float, val width: Float, val height: Float)
data class PdfPageTextLayout(val text: String, val pageIndex: Int, val pageWidth: Float, val pageHeight: Float, val glyphs: List<PdfTextGlyph>)
data class PdfEmbeddedImageInfo(val resourceName: String, val width: Int, val height: Int, val occurrence: Int)

/** Reopen a document and inspect its interactive form fields without mutating it. */
/** Reopen verification result for a saved PDF draft. */
data class PdfSaveVerification(val byteCount: Long, val pageCount: Int, val formFieldCount: Int, val signatureCount: Int)

/** Local-only PDF operations using Android's Storage Access Framework. */
class PdfEngine(private val context: Context) {
    init { PDFBoxResourceLoader.init(context) }

    fun inspectForm(uri: Uri): PdfFormCapabilities {
        val document = openDocument(uri)
        try {
            val form = document.documentCatalog.acroForm ?: return PdfFormCapabilities(false, false, emptyList())
            val fields = form.fields.mapNotNull { field ->
                val name = field.fullyQualifiedName ?: return@mapNotNull null
                PdfFormFieldInfo(name, field.fieldType ?: "Unknown", field.valueAsString ?: "", field.isReadOnly, field.isRequired)
            }.sortedBy { it.name }
            return PdfFormCapabilities(true, form.cosObject.containsKey(COSName.XFA), fields)
        } finally { document.close() }
    }

    /** Create a new text-based PDF document locally, with automatic page flow. */
    fun createPdfFromText(title: String, body: String): File {
        require(body.isNotBlank()) { "Enter some text before creating the PDF." }
        val document = PDDocument()
        try {
            val pageWidth = PDRectangle.LETTER.width
            val pageHeight = PDRectangle.LETTER.height
            val margin = 54f
            val fontSize = 11f
            val lineHeight = 16f
            val maxChars = 88
            val lines = mutableListOf<String>()
            body.replace("\r\n", "\n").split("\n").forEach { paragraph ->
                if (paragraph.isBlank()) {
                    lines += ""
                } else {
                    var current = ""
                    paragraph.trim().split(Regex("\\s+")).forEach { word ->
                        val candidate = if (current.isEmpty()) word else "$current $word"
                        if (candidate.length > maxChars && current.isNotEmpty()) {
                            lines += current
                            current = word
                        } else current = candidate
                    }
                    if (current.isNotEmpty()) lines += current
                }
            }
            val safeTitle = title.trim().ifBlank { "Untitled document" }.take(100)
            var stream: PDPageContentStream? = null
            var y = 0f
            fun startPage(first: Boolean) {
                stream?.close()
                val newPage = PDPage(PDRectangle.LETTER)
                document.addPage(newPage)
                stream = PDPageContentStream(document, newPage)
                y = pageHeight - margin
                if (first) {
                    stream!!.beginText()
                    stream!!.setFont(PDType1Font.HELVETICA_BOLD, 20f)
                    stream!!.newLineAtOffset(margin, y)
                    stream!!.showText(safeTitle)
                    stream!!.endText()
                    y -= 38f
                }
            }
            startPage(true)
            lines.forEach { line ->
                if (y < margin + lineHeight) startPage(false)
                stream!!.beginText()
                stream!!.setFont(PDType1Font.HELVETICA, fontSize)
                stream!!.newLineAtOffset(margin, y)
                stream!!.showText(line.map { if (it.code in 32..255) it else '?' }.joinToString("").take(140))
                stream!!.endText()
                y -= lineHeight
            }
            stream?.close()
            document.documentInformation.title = safeTitle
            val output = File(context.cacheDir, "created_text_${System.currentTimeMillis()}.pdf")
            document.save(output)
            return output
        } finally { document.close() }
    }

    fun merge(uris: List<Uri>): File {
        require(uris.size >= 2) { "Choose at least two PDF files to merge." }
        val merger = PDFMergerUtility()
        val streams = uris.mapIndexed { index, uri ->
            context.contentResolver.openInputStream(uri) ?: error("Cannot open selected PDF number ${index + 1}.")
        }
        try {
            streams.forEach { merger.addSource(it) }
            val output = File(context.cacheDir, "merged_${System.currentTimeMillis()}.pdf")
            FileOutputStream(output).use { stream ->
                merger.destinationStream = stream
                merger.mergeDocuments(null)
            }
            return output
        } finally { streams.forEach { runCatching { it.close() } } }
    }

    fun extractPages(uri: Uri, pageIndices: List<Int>): File {
        require(pageIndices.isNotEmpty()) { "Select at least one page." }
        val document = openDocument(uri)
        val result = PDDocument()
        try {
            pageIndices.forEach { index ->
                require(index in 0 until document.numberOfPages) { "Page selection is out of range." }
                result.importPage(document.getPage(index))
            }
            val output = File(context.cacheDir, "extracted_${System.currentTimeMillis()}.pdf")
            result.save(output)
            return output
        } finally { result.close(); document.close() }
    }

    /** Split every page into a separate PDF and bundle the outputs in one ZIP. */
    fun splitToZip(uri: Uri): File {
        val document = openDocument(uri)
        val archive = File(context.cacheDir, "split_${System.nanoTime()}.zip")
        try {
            require(document.numberOfPages > 0) { "This PDF has no pages." }
            java.util.zip.ZipOutputStream(FileOutputStream(archive).buffered()).use { zip ->
                for (index in 0 until document.numberOfPages) {
                    PDDocument().use { single ->
                        single.importPage(document.getPage(index))
                        val entry = "page_${(index + 1).toString().padStart(4, '0')}.pdf"
                        zip.putNextEntry(java.util.zip.ZipEntry(entry))
                        val pdfBytes = ByteArrayOutputStream()
                        single.save(pdfBytes)
                        zip.write(pdfBytes.toByteArray())
                        zip.closeEntry()
                    }
                }
            }
            return archive
        } catch (e: Exception) { archive.delete(); throw e }
        finally { document.close() }
    }

    fun rebuild(uri: Uri, pageOrder: List<Int>, rotations: Map<Int, Int> = emptyMap()): File {
        require(pageOrder.isNotEmpty()) { "A PDF must contain at least one page." }
        val document = openDocument(uri)
        val result = PDDocument()
        try {
            pageOrder.forEach { sourceIndex ->
                require(sourceIndex in 0 until document.numberOfPages) { "Page order contains an invalid page." }
                val imported = result.importPage(document.getPage(sourceIndex))
                imported.rotation = (document.getPage(sourceIndex).rotation + (rotations[sourceIndex] ?: 0)) % 360
            }
            val output = File(context.cacheDir, "organized_${System.currentTimeMillis()}.pdf")
            result.save(output)
            return output
        } finally { result.close(); document.close() }
    }

    fun rotateAllPages(uri: Uri): File {
        val document = openDocument(uri)
        try {
            for (page in document.pages) page.rotation = (page.rotation + 90) % 360
            val output = File(context.cacheDir, "rotated_${System.currentTimeMillis()}.pdf")
            document.save(output)
            return output
        } finally { document.close() }
    }

    fun addText(uri: Uri, text: String): File {
        require(text.isNotBlank()) { "Enter text to add." }
        val document = openDocument(uri)
        try {
            val page = document.getPage(0)
            PDPageContentStream(document, page, PDPageContentStream.AppendMode.APPEND, true, true).use { stream ->
                stream.beginText()
                stream.setFont(PDType1Font.HELVETICA, 12f)
                stream.newLineAtOffset(48f, page.mediaBox.height - 64f)
                stream.showText(text.take(500))
                stream.endText()
            }
            val output = File(context.cacheDir, "edited_${System.currentTimeMillis()}.pdf")
            document.save(output)
            return output
        } finally { document.close() }
    }


    fun addTextOverlay(
        uri: Uri, text: String, pageIndex: Int = 0,
        xRatio: Float = 0.08f, yRatio: Float = 0.10f, fontSize: Float = 14f
    ): File {
        require(text.isNotBlank()) { "Enter text to add." }
        PdfEditorValidation.requireNormalizedPoint(xRatio, yRatio)
        require(fontSize.isFinite() && fontSize in 6f..96f) { "Font size must be between 6 and 96 points." }
        val document = openDocument(uri)
        try {
            PdfEditorValidation.requirePageIndex(pageIndex, document.numberOfPages)
            val page = document.getPage(pageIndex)
            val box = page.cropBox
            PDPageContentStream(document, page, PDPageContentStream.AppendMode.APPEND, true, true).use { stream ->
                stream.beginText()
                stream.setFont(PDType1Font.HELVETICA, fontSize)
                stream.newLineAtOffset(box.lowerLeftX + box.width * xRatio, box.lowerLeftY + box.height * (1f - yRatio))
                stream.showText(text.take(500))
                stream.endText()
            }
            return saveEdited(document, "text")
        } finally { document.close() }
    }

    fun insertImage(
        uri: Uri, imageUri: Uri, pageIndex: Int = 0,
        xRatio: Float = 0.29f, yRatio: Float = 0.30f, widthRatio: Float = 0.42f,
        heightRatio: Float? = null
    ): File {
        PdfEditorValidation.requireNormalizedPoint(xRatio, yRatio)
        require(widthRatio.isFinite() && widthRatio in 0.02f..1f) { "Image width must be between 2 and 100 percent." }
        require(heightRatio == null || (heightRatio.isFinite() && heightRatio in 0.02f..1f)) {
            "Image height must be between 2 and 100 percent."
        }
        val document = openDocument(uri)
        try {
            require(pageIndex in 0 until document.numberOfPages) { "Page not found." }
            val bitmap = context.contentResolver.openInputStream(imageUri)?.use { BitmapFactory.decodeStream(it) }
                ?: error("Could not read the selected image.")
            try {
                val image = LosslessFactory.createFromImage(document, bitmap)
                val page = document.getPage(pageIndex)
                val box = page.mediaBox
                val targetWidth = box.width * widthRatio
                val maxHeight = box.height * (heightRatio ?: 0.8f)
                // Keep the source aspect ratio while fitting inside both user-selected bounds.
                val scale = minOf(targetWidth / image.width, maxHeight / image.height)
                val width = image.width * scale
                val height = image.height * scale
                val x = (box.width * xRatio).coerceIn(0f, box.width - width)
                val yTop = (box.height * yRatio).coerceIn(0f, box.height - height)
                PDPageContentStream(document, page, PDPageContentStream.AppendMode.APPEND, true, true).use {
                    it.drawImage(image, x, box.height - yTop - height, width, height)
                }
            } finally { bitmap.recycle() }
            return saveEdited(document, "image")
        } finally { document.close() }
    }

    /**
     * Edit one exact, simple ASCII Tj text-show object in the page content stream.
     * Complex TJ arrays, nested form XObjects, and unsupported font encodings are rejected
     * instead of being simulated with a white rectangle or flattened page.
     */
    fun replaceSimpleTextObject(uri: Uri, pageIndex: Int, originalText: String, replacementText: String): File {
        require(originalText.isNotBlank() && replacementText.isNotBlank()) { "Enter both the existing and replacement text." }
        require(originalText.all { it.code in 32..126 } && replacementText.all { it.code in 32..126 }) {
            "This direct text-object editor currently supports printable ASCII text only."
        }
        val document = openDocument(uri)
        try {
            PdfEditorValidation.requirePageIndex(pageIndex, document.numberOfPages)
            val page = document.getPage(pageIndex)
            val resources = page.resources ?: error("This page has no font resources.")
            val parser = PDFStreamParser(page)
            parser.parse()
            val tokens = parser.tokens.toMutableList()
            var currentFont: PDFont? = null
            var replacements = 0
            tokens.forEachIndexed { index, token ->
                val operator = token as? Operator ?: return@forEachIndexed
                when (operator.name) {
                    "Tf" -> {
                        val fontName = tokens.getOrNull(index - 2) as? COSName
                        currentFont = fontName?.let { resources.getFont(it) }
                    }
                    "Tj" -> {
                        val string = tokens.getOrNull(index - 1) as? COSString ?: return@forEachIndexed
                        if (string.getASCII() == originalText) {
                            val font = currentFont ?: error("The text run has no readable active font.")
                            val oldWidth = font.getStringWidth(originalText)
                            val newWidth = font.getStringWidth(replacementText)
                            require(newWidth <= oldWidth + 0.01f) {
                                "The replacement is wider than the existing text. Use shorter text to preserve the original layout."
                            }
                            tokens[index - 1] = COSString(font.encode(replacementText))
                            replacements++
                        }
                    }
                    "TJ" -> {
                        val array = tokens.getOrNull(index - 1) as? COSArray ?: return@forEachIndexed
                        // A multi-part TJ array can encode deliberate glyph spacing even without
                        // numeric kerning operands. Refuse it rather than collapsing its structure.
                        if (isSingleStringTextArray(array, originalText)) {
                            val font = currentFont ?: error("The text run has no readable active font.")
                            val oldWidth = font.getStringWidth(originalText)
                            val newWidth = font.getStringWidth(replacementText)
                            require(newWidth <= oldWidth + 0.01f) {
                                "The replacement is wider than the existing text. Use shorter text to preserve the original layout."
                            }
                            tokens[index - 1] = COSArray().apply { add(COSString(font.encode(replacementText))) }
                            replacements++
                        }
                    }
                }
            }
            require(replacements == 1) {
                if (replacements == 0) "That exact text is not stored as a single editable PDF text object on this page. It may use a kerning TJ array, a form XObject, or an embedded encoding."
                else "That text appears in more than one object. Select a more specific phrase."
            }
            val rewritten = PDStream(document)
            rewritten.createOutputStream().use { output -> ContentStreamWriter(output).writeTokens(tokens) }
            page.setContents(rewritten)
            val result = saveEdited(document, "text_object_edited")
            openDocument(Uri.fromFile(result)).use { reopened ->
                val savedText = PDFTextStripper().apply {
                    startPage = pageIndex + 1
                    endPage = pageIndex + 1
                    sortByPosition = true
                }.getText(reopened)
                require(savedText.contains(replacementText)) {
                    "The replacement text did not survive saving and reopening the PDF."
                }
            }
            return result
        } finally { document.close() }
    }

    /** List image XObjects directly referenced by a page's resources. */
    fun listEmbeddedImages(uri: Uri, pageIndex: Int): List<PdfEmbeddedImageInfo> {
        val document = openDocument(uri)
        try {
            PdfEditorValidation.requirePageIndex(pageIndex, document.numberOfPages)
            val resources = document.getPage(pageIndex).resources ?: return emptyList()
            val images = resources.xObjectNames.mapNotNull { name ->
                val image = runCatching { resources.getXObject(name) as? PDImageXObject }.getOrNull() ?: return@mapNotNull null
                name.name to image
            }.toMap()
            val parser = PDFStreamParser(document.getPage(pageIndex))
            parser.parse()
            val counts = mutableMapOf<String, Int>()
            return parser.tokens.mapIndexedNotNull { index, token ->
                val operator = token as? Operator ?: return@mapIndexedNotNull null
                if (operator.name != "Do") return@mapIndexedNotNull null
                val resourceName = (parser.tokens.getOrNull(index - 1) as? COSName)?.name ?: return@mapIndexedNotNull null
                val image = images[resourceName] ?: return@mapIndexedNotNull null
                val occurrence = counts.getOrDefault(resourceName, 0)
                counts[resourceName] = occurrence + 1
                PdfEmbeddedImageInfo(resourceName, image.width, image.height, occurrence)
            }
        } finally { document.close() }
    }

    /** Extract an embedded page image as a standalone PNG without changing the PDF. */
    fun extractEmbeddedImage(uri: Uri, pageIndex: Int, resourceName: String): File {
        val document = openDocument(uri)
        try {
            PdfEditorValidation.requirePageIndex(pageIndex, document.numberOfPages)
            val resources = document.getPage(pageIndex).resources ?: error("This page has no image resources.")
            val image = resources.getXObject(COSName.getPDFName(resourceName)) as? PDImageXObject
                ?: error("The selected image is not available.")
            val bitmap = image.image.copy(Bitmap.Config.ARGB_8888, false)
                ?: error("Could not decode the embedded image.")
            val output = File(context.cacheDir, "extracted_${resourceName}_${System.nanoTime()}.png")
            try {
                FileOutputStream(output).use { stream ->
                    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) { "Could not encode the extracted image." }
                }
            } finally { bitmap.recycle() }
            require(output.isFile && output.length() > 0L) { "The extracted image is empty." }
            return output
        } finally { document.close() }
    }

    /** Move or resize a simple axis-aligned image XObject by updating its original cm matrix. */
    fun transformEmbeddedImage(
        uri: Uri, pageIndex: Int, resourceName: String, occurrence: Int,
        left: Float, top: Float, width: Float, height: Float
    ): File {
        PdfEditorValidation.requireNormalizedRectangle(left, top, width, height)
        require(resourceName.isNotBlank() && occurrence >= 0) { "Choose an embedded image first." }
        val document = openDocument(uri)
        try {
            PdfEditorValidation.requirePageIndex(pageIndex, document.numberOfPages)
            val page = document.getPage(pageIndex)
            require(page.rotation % 360 == 0) { "Move/resize is not supported on rotated pages yet." }
            val resources = page.resources ?: error("This page has no image resources.")
            require(resources.getXObject(COSName.getPDFName(resourceName)) is PDImageXObject) {
                "The selected image is no longer available."
            }
            val parser = PDFStreamParser(page)
            parser.parse()
            val tokens = parser.tokens.toMutableList()
            var seen = 0
            var matrixIndex = -1
            var drawOperatorIndex = -1
            tokens.forEachIndexed { tokenIndex, token ->
                val op = token as? Operator ?: return@forEachIndexed
                if (op.name == "Do" && (tokens.getOrNull(tokenIndex - 1) as? COSName)?.name == resourceName) {
                    if (seen == occurrence) {
                        matrixIndex = tokenIndex - 2
                        drawOperatorIndex = tokenIndex
                    }
                    seen++
                }
            }
            require(matrixIndex >= 7 && (tokens.getOrNull(matrixIndex) as? Operator)?.name == "cm") {
                "This image uses a complex or shared transform that cannot be safely moved by this editor."
            }
            val drawStart = matrixIndex - 7
            require((tokens.getOrNull(drawStart) as? Operator)?.name == "q") {
                "The image draw is not isolated by a graphics-state save; refusing to change neighbouring page content."
            }
            require((tokens.getOrNull(drawOperatorIndex + 1) as? Operator)?.name == "Q") {
                "The image draw is not isolated by a graphics-state restore; refusing to change neighbouring page content."
            }
            val matrix = (matrixIndex - 6 until matrixIndex).map { tokens[it] as? COSNumber
                ?: error("The image transform is not a simple six-number matrix.") }
            require(kotlin.math.abs(matrix[1].floatValue()) < 0.001f && kotlin.math.abs(matrix[2].floatValue()) < 0.001f) {
                "Rotated or skewed images are not supported by the move/resize control yet."
            }
            require(seen > occurrence) { "The selected image occurrence was not found." }
            val box = page.cropBox
            val x = box.lowerLeftX + left * box.width
            val y = box.lowerLeftY + (1f - top - height) * box.height
            val w = width * box.width
            val h = height * box.height
            val values = listOf(w, 0f, 0f, h, x, y)
            values.forEachIndexed { i, value -> tokens[matrixIndex - 6 + i] = COSFloat(value) }
            val rewritten = PDStream(document)
            rewritten.createOutputStream().use { output -> ContentStreamWriter(output).writeTokens(tokens) }
            page.setContents(rewritten)
            return saveEdited(document, "embedded_image_transformed")
        } finally { document.close() }
    }

    /** Remove one simple axis-aligned image draw from the page content stream without rasterizing the page. */
    fun deleteEmbeddedImage(uri: Uri, pageIndex: Int, resourceName: String, occurrence: Int): File {
        require(resourceName.isNotBlank() && occurrence >= 0) { "Choose an embedded image first." }
        val document = openDocument(uri)
        try {
            PdfEditorValidation.requirePageIndex(pageIndex, document.numberOfPages)
            val page = document.getPage(pageIndex)
            require(page.rotation % 360 == 0) { "Image removal is not supported on rotated pages yet." }
            val resources = page.resources ?: error("This page has no image resources.")
            require(resources.getXObject(COSName.getPDFName(resourceName)) is PDImageXObject) {
                "The selected image is no longer available."
            }
            val parser = PDFStreamParser(page)
            parser.parse()
            val tokens = parser.tokens.toMutableList()
            var seen = 0
            var start = -1
            tokens.forEachIndexed { index, token ->
                val op = token as? Operator ?: return@forEachIndexed
                if (op.name == "Do" && (tokens.getOrNull(index - 1) as? COSName)?.name == resourceName) {
                    if (seen == occurrence) {
                        val matrixIndex = index - 2
                        require(matrixIndex >= 7 && (tokens.getOrNull(matrixIndex) as? Operator)?.name == "cm") {
                            "This image uses a complex transform that cannot be safely removed by this editor."
                        }
                        require((tokens.getOrNull(matrixIndex - 7) as? Operator)?.name == "q" &&
                            (tokens.getOrNull(index + 1) as? Operator)?.name == "Q") {
                            "The image draw is not isolated by a graphics-state save and restore; refusing to remove neighbouring page content."
                        }
                        val matrix = (matrixIndex - 6 until matrixIndex).map {
                            tokens.getOrNull(it) as? COSNumber
                                ?: error("The image transform is not a simple six-number matrix.")
                        }
                        require(kotlin.math.abs(matrix[1].floatValue()) < 0.001f &&
                            kotlin.math.abs(matrix[2].floatValue()) < 0.001f) {
                            "Rotated or skewed images are not supported by image removal yet."
                        }
                        start = index - 9
                    }
                    seen++
                }
            }
            require(seen > occurrence && start >= 0) { "The selected image occurrence was not found." }
            val end = start + 9
            require((tokens.getOrNull(start) as? Operator)?.name == "q" &&
                (tokens.getOrNull(end - 2) as? Operator)?.name == "cm" &&
                (tokens.getOrNull(end - 1) as? COSName)?.name == resourceName &&
                (tokens.getOrNull(end) as? Operator)?.name == "Do" &&
                (tokens.getOrNull(end + 1) as? Operator)?.name == "Q") {
                "The selected image draw could not be isolated safely; neighbouring content was left unchanged."
            }
            // Remove the matching Q as well as q/cm/Do, keeping the surrounding graphics-state stack balanced.
            repeat(end - start + 2) { tokens.removeAt(start) }
            val rewritten = PDStream(document)
            rewritten.createOutputStream().use { output -> ContentStreamWriter(output).writeTokens(tokens) }
            page.setContents(rewritten)
            return saveEdited(document, "embedded_image_deleted")
        } finally { document.close() }
    }

    /** Replace only one selected image draw, preserving other uses of the same image resource. */
    fun replaceEmbeddedImage(
        uri: Uri, imageUri: Uri, pageIndex: Int, resourceName: String, occurrence: Int
    ): File {
        require(resourceName.isNotBlank() && occurrence >= 0) { "Choose an image in the PDF first." }
        val document = openDocument(uri)
        try {
            PdfEditorValidation.requirePageIndex(pageIndex, document.numberOfPages)
            val page = document.getPage(pageIndex)
            val resources = page.resources ?: error("This page has no image resources.")
            val oldKey = COSName.getPDFName(resourceName)
            require(resources.getXObject(oldKey) is PDImageXObject) {
                "The selected image is no longer available on this page."
            }
            val bitmap = context.contentResolver.openInputStream(imageUri)?.use { BitmapFactory.decodeStream(it) }
                ?: error("Cannot read the replacement image.")
            val expectedWidth = bitmap.width
            val expectedHeight = bitmap.height
            val replacementImage = try { LosslessFactory.createFromImage(document, bitmap) }
                finally { bitmap.recycle() }
            val parser = PDFStreamParser(page)
            parser.parse()
            val tokens = parser.tokens.toMutableList()
            var seen = 0
            var drawIndex = -1
            tokens.forEachIndexed { index, token ->
                val op = token as? Operator ?: return@forEachIndexed
                if (op.name == "Do" && (tokens.getOrNull(index - 1) as? COSName)?.name == resourceName) {
                    if (seen == occurrence) drawIndex = index
                    seen++
                }
            }
            require(seen > occurrence && drawIndex > 0) {
                "The selected image occurrence was not found in the page content."
            }
            val replacementKey = COSName.getPDFName("ImReplacement_${System.nanoTime()}")
            resources.put(replacementKey, replacementImage)
            tokens[drawIndex - 1] = replacementKey
            val rewritten = PDStream(document)
            rewritten.createOutputStream().use { output -> ContentStreamWriter(output).writeTokens(tokens) }
            page.setContents(rewritten)
            val result = saveEdited(document, "embedded_image_replaced")
            openDocument(Uri.fromFile(result)).use { reopened ->
                val savedImage = reopened.getPage(pageIndex).resources?.getXObject(replacementKey) as? PDImageXObject
                require(savedImage != null && savedImage.width == expectedWidth && savedImage.height == expectedHeight) {
                    "The replacement image did not survive saving and reopening the PDF."
                }
            }
            return result
        } finally { document.close() }
    }

    /** Extract page text and glyph bounds for direct selection over the rendered PDF page. */
    fun getPageTextLayout(uri: Uri, pageIndex: Int): PdfPageTextLayout {
        val document = openDocument(uri)
        try {
            PdfEditorValidation.requirePageIndex(pageIndex, document.numberOfPages)
            val page = document.getPage(pageIndex)
            require(page.rotation % 360 == 0) { "Direct text selection is not supported on rotated pages yet." }
            val crop = page.cropBox
            val glyphs = mutableListOf<PdfTextGlyph>()
            val output = StringBuilder()
            val stripper = object : PDFTextStripper() {
                override fun writeString(text: String, textPositions: MutableList<TextPosition>) {
                    var localCursor = 0
                    textPositions.forEach { position ->
                        val value = position.unicode.orEmpty()
                        if (value.isNotEmpty()) {
                            val found = text.indexOf(value, localCursor)
                            val localStart = if (found >= 0) found else localCursor
                            val start = output.length + localStart
                            glyphs += PdfTextGlyph(start, start + value.length, position.xDirAdj,
                                position.yDirAdj - position.heightDir, position.widthDirAdj, position.heightDir)
                            localCursor = localStart + value.length
                        }
                    }
                    output.append(text).append('\n')
                }
            }.apply {
                startPage = pageIndex + 1
                endPage = pageIndex + 1
                sortByPosition = true
            }
            stripper.getText(document)
            val text = output.toString().trimEnd()
            require(text.isNotBlank() && glyphs.isNotEmpty()) { "This page has no selectable text. Run OCR on scanned pages first." }
            return PdfPageTextLayout(text, pageIndex, crop.width, crop.height, glyphs)
        } finally { document.close() }
    }

    /** Extract real selectable text from a page; scanned pages need OCR first. */
    fun getPageText(uri: Uri, pageIndex: Int): PdfPageText {
        val document = openDocument(uri)
        try {
            PdfEditorValidation.requirePageIndex(pageIndex, document.numberOfPages)
            val stripper = PDFTextStripper().apply {
                startPage = pageIndex + 1
                endPage = pageIndex + 1
                sortByPosition = true
            }
            val text = stripper.getText(document).trimEnd()
            require(text.isNotBlank()) { "This page has no selectable text. Run OCR on scanned pages first." }
            return PdfPageText(text, pageIndex)
        } finally { document.close() }
    }

    /** Extract selectable text for accessible on-device reading. Scans need OCR first. */
    fun getDocumentText(uri: Uri, maxCharacters: Int = 350_000): String {
        require(maxCharacters in 1..1_000_000)
        val document = openDocument(uri)
        try {
            val stripper = PDFTextStripper().apply { sortByPosition = true }
            return stripper.getText(document).take(maxCharacters).trim()
        } finally { document.close() }
    }

    /** Search all text pages without sending document content to a server. */
    fun searchText(uri: Uri, term: String, maximumMatches: Int = 250): List<PdfSearchMatch> {
        val needle = term.trim()
        if (needle.isEmpty()) return emptyList()
        require(needle.length <= 200) { "Search query is too long." }
        require(maximumMatches in 1..1000)
        val document = openDocument(uri)
        try {
            val result = mutableListOf<PdfSearchMatch>()
            val stripper = PDFTextStripper().apply { sortByPosition = true }
            for (pageIndex in 0 until document.numberOfPages) {
                stripper.startPage = pageIndex + 1
                stripper.endPage = pageIndex + 1
                val text = stripper.getText(document)
                result.addAll(PdfTextSearch.matches(text, needle, pageIndex, maximumMatches - result.size))
                if (result.size == maximumMatches) break
            }
            return result
        } finally { document.close() }
    }

    /** Perform a selected local operation on each file and collect successful copies in a ZIP. */
    fun batchProcess(uris: List<Uri>, action: String): PdfBatchResult {
        require(uris.isNotEmpty()) { "Choose at least one PDF." }
        require(uris.size <= 100) { "Select no more than 100 PDFs per batch." }
        require(action in setOf("Rotate pages", "Remove metadata", "OCR PDF", "Compress PDF")) { "Unsupported batch action." }
        val archive = File(context.cacheDir, "batch_${System.nanoTime()}.zip")
        var succeeded = 0
        var failed = 0
        val report = StringBuilder("Action: $action\n")
        try {
            java.util.zip.ZipOutputStream(FileOutputStream(archive).buffered()).use { zip ->
                uris.forEachIndexed { index, uri ->
                    var processed: File? = null
                    try {
                        val created = when (action) {
                            "Rotate pages" -> rotateAllPages(uri)
                            "Remove metadata" -> removeMetadata(uri)
                            "OCR PDF" -> createSearchablePdf(uri)
                            else -> compressPdf(uri)
                        }
                        processed = created
                        val name = "document_${(index + 1).toString().padStart(3, '0')}.pdf"
                        zip.putNextEntry(java.util.zip.ZipEntry(name))
                        created.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                        report.append("SUCCESS input ").append(index + 1).append(" -> ").append(name).append('\n')
                        succeeded++
                    } catch (e: Exception) {
                        failed++
                        report.append("FAILED input ").append(index + 1).append(": ")
                            .append(e.message?.replace('\n', ' ')?.take(200) ?: "processing error").append('\n')
                    } finally {
                        runCatching { zip.closeEntry() } // Close any partially written entry after failure.
                        processed?.delete()
                    }
                }
                zip.putNextEntry(java.util.zip.ZipEntry("batch_report.txt"))
                zip.write(report.toString().toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            return PdfBatchResult(archive, succeeded, failed)
        } catch (e: Exception) { archive.delete(); throw e }
    }

    /** Apply real PDF text-markup annotations to the selected character range. */
    fun addTextMarkupForSelection(uri: Uri, pageIndex: Int, start: Int, end: Int, subtype: String): File {
        require(start >= 0 && end > start) { "Select some text first." }
        val annotationSubtype = when (subtype.lowercase()) {
            "highlight" -> "Highlight"
            "underline" -> "Underline"
            "strikethrough" -> "StrikeOut"
            else -> error("Unsupported text markup type.")
        }
        val document = openDocument(uri)
        try {
            PdfEditorValidation.requirePageIndex(pageIndex, document.numberOfPages)
            val positions = mutableListOf<Pair<Int, TextPosition>>()
            var outputOffset = 0
            val stripper = object : PDFTextStripper() {
                override fun writeString(text: String, textPositions: MutableList<TextPosition>) {
                    var localCursor = 0
                    textPositions.forEach { position ->
                        val value = position.unicode.orEmpty()
                        if (value.isNotEmpty()) {
                            val found = text.indexOf(value, localCursor)
                            val localStart = if (found >= 0) found else localCursor
                            positions += (outputOffset + localStart) to position
                            localCursor = localStart + value.length
                        }
                    }
                    outputOffset += text.length + 1
                }
            }.apply {
                startPage = pageIndex + 1
                endPage = pageIndex + 1
                sortByPosition = true
            }
            stripper.getText(document)
            val selected = positions.filter { (index, position) ->
                val length = position.unicode.orEmpty().length
                index < end && index + length > start
            }
            require(selected.isNotEmpty()) { "The selected range has no matching PDF text positions." }
            val page = document.getPage(pageIndex)
            val crop = page.cropBox
            val lineRects = selected.groupBy { (_, p) -> (p.yDirAdj / 3f).toInt() }
                .values.map { line ->
                    val left = line.minOf { it.second.xDirAdj }
                    val right = line.maxOf { it.second.xDirAdj + it.second.widthDirAdj }
                    val top = line.minOf { it.second.yDirAdj - it.second.heightDir }
                    val bottom = line.maxOf { it.second.yDirAdj }
                    val x0 = crop.lowerLeftX + left
                    val x1 = crop.lowerLeftX + right
                    val y1 = crop.upperRightY - top
                    val y0 = crop.upperRightY - bottom
                    floatArrayOf(x0, y1, x1, y1, x0, y0, x1, y0)
                }
            val all = lineRects.flatMap { it.toList() }.toFloatArray()
            val xMin = lineRects.minOf { minOf(it[0], it[4]) }
            val xMax = lineRects.maxOf { maxOf(it[2], it[6]) }
            val yMin = lineRects.minOf { minOf(it[5], it[7]) }
            val yMax = lineRects.maxOf { maxOf(it[1], it[3]) }
            val annotation = PDAnnotationTextMarkup(annotationSubtype).apply {
                rectangle = PDRectangle(xMin, yMin, xMax - xMin, yMax - yMin)
                quadPoints = all
                contents = "${annotationSubtype} selected text"
            }
            page.annotations.add(annotation)
            val result = saveEdited(document, "selected_text_${annotationSubtype.lowercase()}")
            openDocument(Uri.fromFile(result)).use { reopened ->
                val savedMarkup = reopened.getPage(pageIndex).annotations.filterIsInstance<PDAnnotationTextMarkup>()
                require(savedMarkup.any { it.contents == annotation.contents && it.quadPoints?.contentEquals(all) == true }) {
                    "The selected-text markup did not survive saving and reopening the PDF."
                }
            }
            return result
        } finally { document.close() }
    }

    /** Add a selectable PDF text-markup annotation over a normalized page rectangle. */
    fun addTextMarkup(uri: Uri, pageIndex: Int, left: Float, top: Float, width: Float, height: Float, subtype: String): File {
        PdfEditorValidation.requireNormalizedRectangle(left, top, width, height)
        val annotationSubtype = when (subtype.lowercase()) {
            "underline" -> "Underline"
            "strikethrough" -> "StrikeOut"
            else -> error("Unsupported text markup type.")
        }
        val document = openDocument(uri)
        try {
            PdfEditorValidation.requirePageIndex(pageIndex, document.numberOfPages)
            val page = document.getPage(pageIndex)
            val box = page.cropBox
            val x0 = box.lowerLeftX + left * box.width
            val x1 = x0 + width * box.width
            val yTop = box.lowerLeftY + (1f - top) * box.height
            val yBottom = yTop - height * box.height
            val annotation = PDAnnotationTextMarkup(annotationSubtype).apply {
                rectangle = PDRectangle(x0, yBottom, x1 - x0, yTop - yBottom)
                quadPoints = floatArrayOf(x0, yTop, x1, yTop, x0, yBottom, x1, yBottom)
                contents = if (annotationSubtype == "Underline") "Underline" else "Strikethrough"
            }
            page.annotations.add(annotation)
            return saveEdited(document, annotationSubtype.lowercase())
        } finally {
            document.close()
        }
    }

    fun addHighlight(uri: Uri, pageIndex: Int = 0): File {
        val document = openDocument(uri)
        try {
            require(pageIndex in 0 until document.numberOfPages) { "Page not found." }
            val box = document.getPage(pageIndex).mediaBox
            PDPageContentStream(document, document.getPage(pageIndex), PDPageContentStream.AppendMode.APPEND, true, true).use { stream ->
                stream.setNonStrokingColor(255, 238, 120)
                stream.addRect(box.width * 0.22f, box.height * 0.52f, box.width * 0.56f, 24f)
                stream.fill()
            }
            return saveEdited(document, "highlight")
        } finally { document.close() }
    }

    fun addTypedSignature(uri: Uri, signature: String, pageIndex: Int = 0): File {
        require(signature.isNotBlank()) { "Enter a signature." }
        val document = openDocument(uri)
        try {
            require(pageIndex in 0 until document.numberOfPages) { "Page not found." }
            val page = document.getPage(pageIndex)
            PDPageContentStream(document, page, PDPageContentStream.AppendMode.APPEND, true, true).use { stream ->
                stream.beginText()
                stream.setFont(PDType1Font.TIMES_ITALIC, 24f)
                stream.newLineAtOffset(48f, 54f)
                stream.showText(signature.take(100))
                stream.endText()
            }
            return saveEdited(document, "signature")
        } finally { document.close() }
    }

    private fun saveEdited(document: PDDocument, prefix: String, verificationPassword: String? = null): File {
        val expectedPages = document.numberOfPages
        val output = File(context.cacheDir, "${prefix}_${System.currentTimeMillis()}.pdf")
        document.save(output)
        verifySavedPdf(output, expectedPages, verificationPassword)
        return output
    }

    /** Reopen generated output before allowing it into the chained-edit workflow. */
    fun verifySavedPdf(file: File, expectedPageCount: Int? = null, password: String? = null): PdfSaveVerification {
        require(file.isFile && file.length() > 0L) { "The saved PDF is missing or empty." }
        val reopened = PDDocument.load(file, password ?: "")
        try {
            val pages = reopened.numberOfPages
            require(pages > 0) { "The saved PDF contains no pages." }
            if (expectedPageCount != null) require(pages == expectedPageCount) {
                "Save verification failed: expected $expectedPageCount pages but reopened $pages."
            }
            val fields = reopened.documentCatalog.acroForm?.fields?.size ?: 0
            val signatures = reopened.signatureDictionaries.size
            return PdfSaveVerification(file.length(), pages, fields, signatures)
        } finally { reopened.close() }
    }

    fun verifySavedUri(uri: Uri, expectedPageCount: Int? = null, password: String? = null): PdfSaveVerification {
        val input = if (uri.scheme == "file") File(uri.path ?: error("Invalid PDF path.")).inputStream()
            else context.contentResolver.openInputStream(uri) ?: error("Cannot reopen the saved PDF.")
        val temp = File(context.cacheDir, "verify_${System.nanoTime()}.pdf")
        try {
            input.use { source -> FileOutputStream(temp).use { target -> source.copyTo(target) } }
            return verifySavedPdf(temp, expectedPageCount, password)
        } finally { temp.delete() }
    }


    /**
     * Renders each page locally, recognises Latin text with the bundled ML Kit model,
     * and adds invisible PDF text positioned over the recognised words.
     */
    fun createSearchablePdf(uri: Uri): File {
        val document = openDocument(uri)
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            require(document.numberOfPages > 0) { "This PDF has no pages." }
            val descriptor = openPdfFileDescriptor(uri)
                ?: error("Cannot open PDF for OCR.")
            try {
                PdfRenderer(descriptor).use { renderer ->
                    require(renderer.pageCount == document.numberOfPages) { "PDF page count changed while opening." }
                    for (pageIndex in 0 until renderer.pageCount) {
                        renderer.openPage(pageIndex).use { renderedPage ->
                            val scale = minOf(2.0f, 2400f / maxOf(renderedPage.width, renderedPage.height))
                            val bitmapWidth = (renderedPage.width * scale).toInt().coerceAtLeast(1)
                            val bitmapHeight = (renderedPage.height * scale).toInt().coerceAtLeast(1)
                            val bitmap = Bitmap.createBitmap(bitmapWidth, bitmapHeight, Bitmap.Config.ARGB_8888)
                            try {
                                bitmap.eraseColor(android.graphics.Color.WHITE)
                                renderedPage.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                                val recognized = Tasks.await(recognizer.process(InputImage.fromBitmap(bitmap, 0)))
                                val pdfPage = document.getPage(pageIndex)
                                val scaleX = pdfPage.mediaBox.width / bitmap.width.toFloat()
                                val scaleY = pdfPage.mediaBox.height / bitmap.height.toFloat()
                                PDPageContentStream(document, pdfPage, PDPageContentStream.AppendMode.APPEND, true, true).use { stream ->
                                    recognized.textBlocks.flatMap { it.lines }.forEach { line ->
                                        val bounds = line.boundingBox ?: return@forEach
                                        val cleanText = line.text
                                            .replace(Regex("[^\\u0020-\\u007E]"), "?")
                                            .take(1000)
                                        if (cleanText.isNotBlank()) {
                                            val fontSize = (bounds.height() * scaleY * 0.78f).coerceIn(5f, 36f)
                                            val x = bounds.left * scaleX
                                            val y = pdfPage.mediaBox.height - bounds.bottom * scaleY
                                            stream.beginText()
                                            stream.setFont(PDType1Font.HELVETICA, fontSize)
                                            stream.setRenderingMode(RenderingMode.NEITHER)
                                            stream.setTextMatrix(Matrix.getTranslateInstance(x, y))
                                            runCatching { stream.showText(cleanText) }
                                            stream.endText()
                                        }
                                    }
                                }
                            } finally { bitmap.recycle() }
                        }
                    }
                }
            } finally { descriptor.close() }
            return saveEdited(document, "searchable")
        } finally {
            recognizer.close()
            document.close()
        }
    }


    /** Convert selected image files into a single multi-page PDF, preserving image aspect ratio. */
    fun imagesToPdf(imageUris: List<Uri>): File {
        require(imageUris.isNotEmpty()) { "Choose at least one image." }
        val document = PDDocument()
        try {
            imageUris.forEachIndexed { index, uri ->
                val bitmap = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                    ?: error("Could not read image ${index + 1}.")
                try {
                    val pageSize = PDRectangle(595f, 842f)
                    val page = PDPage(pageSize)
                    document.addPage(page)
                    val maxW = pageSize.width - 48f
                    val maxH = pageSize.height - 48f
                    val scale = minOf(maxW / bitmap.width, maxH / bitmap.height)
                    val width = bitmap.width * scale
                    val height = bitmap.height * scale
                    val x = (pageSize.width - width) / 2f
                    val y = (pageSize.height - height) / 2f
                    val image = LosslessFactory.createFromImage(document, bitmap)
                    PDPageContentStream(document, page).use { it.drawImage(image, x, y, width, height) }
                } finally { bitmap.recycle() }
            }
            return saveEdited(document, "images")
        } finally { document.close() }
    }

    /**
     * Export a selected page range as JPEG files inside one ZIP archive.
     * Pages are rendered sequentially to keep peak bitmap memory bounded.
     */
    fun exportPagesAsImages(
        uri: Uri,
        firstPage: Int = 1,
        lastPage: Int,
        jpegQuality: Int = 85,
        maxDimension: Int = 2400
    ): File {
        require(firstPage >= 1 && lastPage >= firstPage) { "Choose a valid page range." }
        require(jpegQuality in 40..95) { "Image quality must be between 40 and 95." }
        require(maxDimension in 800..4000) { "Image size must be between 800 and 4000 pixels." }
        val descriptor = openPdfFileDescriptor(uri)
            ?: error("Cannot open PDF for image export.")
        try {
            val output = File(context.cacheDir, "pdf_pages_${System.currentTimeMillis()}.zip")
            android.graphics.pdf.PdfRenderer(descriptor).use { renderer ->
                require(lastPage <= renderer.pageCount) { "The selected page range exceeds this PDF." }
                java.util.zip.ZipOutputStream(FileOutputStream(output).buffered()).use { zip ->
                    for (index in (firstPage - 1) until lastPage) {
                        renderer.openPage(index).use { page ->
                            val scale = minOf(1f, maxDimension.toFloat() / maxOf(page.width, page.height))
                            val bitmap = Bitmap.createBitmap(
                                (page.width * scale).toInt().coerceAtLeast(1),
                                (page.height * scale).toInt().coerceAtLeast(1),
                                Bitmap.Config.ARGB_8888
                            )
                            try {
                                bitmap.eraseColor(android.graphics.Color.WHITE)
                                page.render(bitmap, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                                val entry = java.util.zip.ZipEntry("page_${(index + 1).toString().padStart(4, '0')}.jpg")
                                zip.putNextEntry(entry)
                                check(bitmap.compress(Bitmap.CompressFormat.JPEG, jpegQuality, zip)) {
                                    "Could not encode page ${index + 1}."
                                }
                                zip.closeEntry()
                            } finally {
                                bitmap.recycle()
                            }
                        }
                    }
                }
            }
            return output
        } catch (error: Exception) {
            throw error
        } finally {
            descriptor.close()
        }
    }

    /**
     * Create a smaller raster-optimised PDF. This deliberately flattens page content;
     * it is best for scanned/image-heavy files, not documents needing selectable text.
     */
    fun compressPdf(uri: Uri, jpegQuality: Int = 68): File {
        require(jpegQuality in 35..90) { "Compression quality must be between 35 and 90." }
        val source = openDocument(uri)
        val descriptor = openPdfFileDescriptor(uri)
            ?: run { source.close(); error("Cannot open PDF for compression.") }
        val result = PDDocument()
        try {
            PdfRenderer(descriptor).use { renderer ->
                require(renderer.pageCount == source.numberOfPages) { "PDF page count changed while opening." }
                for (index in 0 until renderer.pageCount) {
                    val rendered = renderer.openPage(index)
                    try {
                        val scale = minOf(1.5f, 1800f / maxOf(rendered.width, rendered.height))
                        val bitmap = Bitmap.createBitmap(
                            (rendered.width * scale).toInt().coerceAtLeast(1),
                            (rendered.height * scale).toInt().coerceAtLeast(1),
                            Bitmap.Config.ARGB_8888
                        )
                        try {
                            bitmap.eraseColor(android.graphics.Color.WHITE)
                            rendered.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                            val bytes = ByteArrayOutputStream().use { out ->
                                bitmap.compress(Bitmap.CompressFormat.JPEG, jpegQuality, out)
                                out.toByteArray()
                            }
                            val image = PDImageXObject.createFromByteArray(result, bytes, "compressed_page_${index + 1}")
                            val sourcePage = source.getPage(index)
                            val sourceBox = sourcePage.mediaBox
                            val pageWidth = if (sourcePage.rotation % 180 != 0) sourceBox.height else sourceBox.width
                            val pageHeight = if (sourcePage.rotation % 180 != 0) sourceBox.width else sourceBox.height
                            val page = PDPage(PDRectangle(pageWidth, pageHeight))
                            result.addPage(page)
                            PDPageContentStream(result, page).use { it.drawImage(image, 0f, 0f, pageWidth, pageHeight) }
                        } finally { bitmap.recycle() }
                    } finally { rendered.close() }
                }
            }
            return saveEdited(result, "compressed")
        } finally {
            result.close()
            source.close()
            descriptor.close()
        }
    }


    /** Add a real PDF sticky-note annotation on a selected page. */
    fun addNoteAnnotation(uri: Uri, note: String, pageIndex: Int): File {
        require(note.isNotBlank()) { "Enter a note." }
        val document = openDocument(uri)
        try {
            require(pageIndex in 0 until document.numberOfPages) { "Page not found." }
            val page = document.getPage(pageIndex)
            val box = page.mediaBox
            val annotation = PDAnnotationText().apply {
                contents = note.take(2000)
                rectangle = PDRectangle(box.width - 52f, box.height - 76f, 28f, 28f)
                titlePopup = "Note"
            }
            page.annotations.add(annotation)
            return saveEdited(document, "annotated")
        } finally { document.close() }
    }

    /** Add a clickable web link annotation to the selected page. */
    fun addWebLink(
        uri: Uri, url: String, pageIndex: Int,
        left: Float = 0.08f, top: Float = 0.10f, width: Float = 0.84f, height: Float = 0.06f
    ): File {
        PdfEditorValidation.requireHttpUrl(url)
        PdfEditorValidation.requireNormalizedRectangle(left, top, width, height)
        val parsed = android.net.Uri.parse(url.trim())
        val document = openDocument(uri)
        try {
            PdfEditorValidation.requirePageIndex(pageIndex, document.numberOfPages)
            val page = document.getPage(pageIndex)
            val box = page.cropBox
            val x = box.lowerLeftX + left * box.width
            val y = box.lowerLeftY + (1f - top - height) * box.height
            val link = PDAnnotationLink().apply {
                rectangle = PDRectangle(x, y, width * box.width, height * box.height)
                action = PDActionURI().apply { this.uri = parsed.toString() }
            }
            page.annotations.add(link)
            return saveEdited(document, "linked")
        } finally { document.close() }
    }

    /** Update standard PDF document properties without changing page content. */
    fun updateMetadata(uri: Uri, title: String, author: String, subject: String, keywords: String): File {
        val document = openDocument(uri)
        try {
            document.documentInformation.apply {
                this.title = title.take(250)
                this.author = author.take(150)
                this.subject = subject.take(500)
                this.keywords = keywords.take(500)
            }
            return saveEdited(document, "metadata")
        } finally { document.close() }
    }

    /** Encrypt a PDF with a user-open password and a separate owner password. */
    fun protectPdf(uri: Uri, userPassword: String, ownerPassword: String): File {
        require(userPassword.length >= 6) { "User password must be at least 6 characters." }
        require(ownerPassword.length >= 8) { "Owner password must be at least 8 characters." }
        require(userPassword != ownerPassword) { "Use different user and owner passwords." }
        val document = openDocument(uri)
        try {
            val policy = StandardProtectionPolicy(ownerPassword, userPassword, AccessPermission()).apply {
                encryptionKeyLength = 128
                permissions = AccessPermission().apply {
                    setCanPrint(true)
                    setCanModify(false)
                    setCanExtractContent(false)
                    setCanModifyAnnotations(false)
                    setCanFillInForm(false)
                    setCanAssembleDocument(false)
                    setCanPrintDegraded(true)
                }
            }
            document.protect(policy)
            return saveEdited(document, "protected", userPassword)
        } finally { document.close() }
    }


    /** Place text using normalized page coordinates (0..1, origin at top-left). */
    fun addPositionedText(uri: Uri, text: String, pageIndex: Int, xRatio: Float, yRatio: Float, fontSize: Float = 16f): File {
        require(text.isNotBlank()) { "Enter text to add." }
        PdfEditorValidation.requireNormalizedPoint(xRatio, yRatio)
        require(fontSize in 6f..72f) { "Font size must be between 6 and 72 points." }
        val document = openDocument(uri)
        try {
            require(pageIndex in 0 until document.numberOfPages) { "Page not found." }
            val page = document.getPage(pageIndex)
            val box = page.mediaBox
            PDPageContentStream(document, page, PDPageContentStream.AppendMode.APPEND, true, true).use { stream ->
                stream.beginText()
                stream.setFont(PDType1Font.HELVETICA, fontSize)
                stream.newLineAtOffset((box.width * xRatio).coerceIn(0f, box.width - 8f),
                    (box.height * (1f - yRatio)).coerceIn(8f, box.height - 8f))
                stream.showText(text.take(500))
                stream.endText()
            }
            return saveEdited(document, "positioned_text")
        } finally { document.close() }
    }

    /** Add a hand-drawn signature while preserving separate pen strokes. */
    fun addDrawnSignature(
        uri: Uri, pageIndex: Int, strokes: List<List<Pair<Float, Float>>>,
        left: Float = 0.08f, top: Float = 0.72f,
        width: Float = 0.32f, height: Float = 0.12f
    ): File {
        PdfEditorValidation.requireSignatureStrokes(strokes)
        PdfEditorValidation.requireNormalizedRectangle(left, top, width, height)
        val document = openDocument(uri)
        try {
            PdfEditorValidation.requirePageIndex(pageIndex, document.numberOfPages)
            val page = document.getPage(pageIndex)
            val box = page.cropBox
            val x = box.lowerLeftX + left * box.width
            val yTop = box.lowerLeftY + (1f - top) * box.height
            val targetWidth = width * box.width
            val targetHeight = height * box.height
            PDPageContentStream(document, page, PDPageContentStream.AppendMode.APPEND, true, true).use { stream ->
                stream.setStrokingColor(25, 45, 85)
                stream.setLineWidth((targetHeight * 0.035f).coerceIn(0.8f, 4.5f))
                stream.setLineCapStyle(1)
                stream.setLineJoinStyle(1)
                strokes.filter { it.size >= 2 }.forEach { stroke ->
                    val first = stroke.first()
                    stream.moveTo(x + first.first * targetWidth, yTop - first.second * targetHeight)
                    stroke.drop(1).forEach { point ->
                        stream.lineTo(x + point.first * targetWidth, yTop - point.second * targetHeight)
                    }
                    stream.stroke()
                }
            }
            return saveEdited(document, "signed")
        } finally { document.close() }
    }

    /**
     * Replace an existing visible signature region with newly drawn strokes.
     * This rasterizes the PDF so the old flattened signature pixels are removed.
     * Output pages are images; selectable text, vectors, links and form fields are lost.
     */
    fun replaceSignatureRegion(
        uri: Uri, pageIndex: Int, left: Float, top: Float, width: Float, height: Float,
        strokes: List<List<Pair<Float, Float>>>
    ): File {
        PdfEditorValidation.requireSignatureStrokes(strokes)
        PdfEditorValidation.requireNormalizedRectangle(left, top, width, height)
        val source = openDocument(uri)
        val descriptor = openPdfFileDescriptor(uri)
            ?: run { source.close(); error("Cannot open PDF for signature replacement.") }
        val result = PDDocument()
        try {
            require(pageIndex in 0 until source.numberOfPages) { "Page not found." }
            android.graphics.pdf.PdfRenderer(descriptor).use { renderer ->
                require(renderer.pageCount == source.numberOfPages) { "PDF page count changed while opening." }
                for (index in 0 until renderer.pageCount) {
                    renderer.openPage(index).use { rendered ->
                        val scale = minOf(1.5f, 1800f / maxOf(rendered.width, rendered.height))
                        val bitmap = Bitmap.createBitmap(
                            (rendered.width * scale).toInt().coerceAtLeast(1),
                            (rendered.height * scale).toInt().coerceAtLeast(1),
                            Bitmap.Config.ARGB_8888
                        )
                        try {
                            bitmap.eraseColor(android.graphics.Color.WHITE)
                            rendered.render(bitmap, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                            if (index == pageIndex) {
                                val canvas = android.graphics.Canvas(bitmap)
                                val x = left * bitmap.width
                                val y = top * bitmap.height
                                val targetWidth = width * bitmap.width
                                val targetHeight = height * bitmap.height
                                val cover = android.graphics.Paint().apply { color = android.graphics.Color.WHITE }
                                canvas.drawRect(x, y, x + targetWidth, y + targetHeight, cover)
                                val pen = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                                    color = android.graphics.Color.rgb(25, 45, 85)
                                    style = android.graphics.Paint.Style.STROKE
                                    strokeWidth = (targetHeight * 0.035f).coerceIn(1f, 8f)
                                    strokeCap = android.graphics.Paint.Cap.ROUND
                                    strokeJoin = android.graphics.Paint.Join.ROUND
                                }
                                strokes.filter { it.size >= 2 }.forEach { stroke ->
                                    val path = android.graphics.Path()
                                    path.moveTo(x + stroke.first().first * targetWidth, y + stroke.first().second * targetHeight)
                                    stroke.drop(1).forEach { point ->
                                        path.lineTo(x + point.first * targetWidth, y + point.second * targetHeight)
                                    }
                                    canvas.drawPath(path, pen)
                                }
                            }
                            val bytes = ByteArrayOutputStream().use { out ->
                                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                                out.toByteArray()
                            }
                            val sourcePage = source.getPage(index)
                            val sourceBox = sourcePage.mediaBox
                            val pageWidth = if (sourcePage.rotation % 180 != 0) sourceBox.height else sourceBox.width
                            val pageHeight = if (sourcePage.rotation % 180 != 0) sourceBox.width else sourceBox.height
                            val page = PDPage(PDRectangle(pageWidth, pageHeight))
                            result.addPage(page)
                            val pageImage = PDImageXObject.createFromByteArray(result, bytes, "signature_replaced_page_${index + 1}")
                            PDPageContentStream(result, page).use { it.drawImage(pageImage, 0f, 0f, pageWidth, pageHeight) }
                        } finally { bitmap.recycle() }
                    }
                }
            }
            return saveEdited(result, "signature_replaced")
        } finally {
            result.close()
            source.close()
            descriptor.close()
        }
    }

    /**
     * Permanently redact a normalized rectangle by rasterizing every page and painting
     * the target pixels black before rebuilding the PDF. This removes selectable text,
     * vector objects, links, annotations and form fields from the output by design.
     */
    fun redactRegion(uri: Uri, pageIndex: Int, left: Float, top: Float, width: Float, height: Float): File {
        require(pageIndex >= 0) { "Page index is invalid." }
        PdfEditorValidation.requireNormalizedRectangle(left, top, width, height)
        val source = openDocument(uri)
        val descriptor = openPdfFileDescriptor(uri)
            ?: run { source.close(); error("Cannot open PDF for redaction.") }
        val result = PDDocument()
        try {
            require(pageIndex < source.numberOfPages) { "Page not found." }
            android.graphics.pdf.PdfRenderer(descriptor).use { renderer ->
                require(renderer.pageCount == source.numberOfPages) { "PDF page count changed while opening." }
                for (index in 0 until renderer.pageCount) {
                    renderer.openPage(index).use { rendered ->
                        val scale = minOf(1.5f, 1800f / maxOf(rendered.width, rendered.height))
                        val bitmap = Bitmap.createBitmap(
                            (rendered.width * scale).toInt().coerceAtLeast(1),
                            (rendered.height * scale).toInt().coerceAtLeast(1),
                            Bitmap.Config.ARGB_8888
                        )
                        try {
                            bitmap.eraseColor(android.graphics.Color.WHITE)
                            rendered.render(bitmap, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                            if (index == pageIndex) {
                                val paint = android.graphics.Paint().apply {
                                    color = android.graphics.Color.BLACK
                                    style = android.graphics.Paint.Style.FILL
                                }
                                android.graphics.Canvas(bitmap).drawRect(
                                    left * bitmap.width, top * bitmap.height,
                                    (left + width) * bitmap.width, (top + height) * bitmap.height, paint
                                )
                            }
                            val bytes = ByteArrayOutputStream().use { out ->
                                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                                out.toByteArray()
                            }
                            val sourcePage = source.getPage(index)
                            val sourceBox = sourcePage.mediaBox
                            val pageWidth = if (sourcePage.rotation % 180 != 0) sourceBox.height else sourceBox.width
                            val pageHeight = if (sourcePage.rotation % 180 != 0) sourceBox.width else sourceBox.height
                            val page = PDPage(PDRectangle(pageWidth, pageHeight))
                            result.addPage(page)
                            val image = PDImageXObject.createFromByteArray(result, bytes, "redacted_page_${index + 1}")
                            PDPageContentStream(result, page).use { it.drawImage(image, 0f, 0f, pageWidth, pageHeight) }
                        } finally { bitmap.recycle() }
                    }
                }
            }
            // Do not copy source metadata into the redacted output.
            return saveEdited(result, "redacted")
        } finally {
            result.close()
            source.close()
            descriptor.close()
        }
    }

    /**
     * Replace the visible contents of a page region with new text.
     * The page is rasterized so covered source glyphs are not left extractable.
     * This is a visual replacement workflow, not editable native PDF text; pages in
     * the output are flattened to images and lose selectable text and vector objects.
     */
    fun replaceTextRegion(
        uri: Uri, pageIndex: Int, left: Float, top: Float, width: Float, height: Float,
        replacement: String, fontSize: Float = 14f
    ): File {
        require(replacement.isNotBlank()) { "Enter replacement text." }
        PdfEditorValidation.requireNormalizedRectangle(left, top, width, height)
        require(fontSize.isFinite() && fontSize in 6f..72f) { "Font size must be between 6 and 72 points." }
        val source = openDocument(uri)
        val descriptor = openPdfFileDescriptor(uri)
            ?: run { source.close(); error("Cannot open PDF for text replacement.") }
        val result = PDDocument()
        try {
            require(pageIndex in 0 until source.numberOfPages) { "Page not found." }
            android.graphics.pdf.PdfRenderer(descriptor).use { renderer ->
                require(renderer.pageCount == source.numberOfPages) { "PDF page count changed while opening." }
                for (index in 0 until renderer.pageCount) {
                    renderer.openPage(index).use { rendered ->
                        val scale = minOf(1.5f, 1800f / maxOf(rendered.width, rendered.height))
                        val bitmap = Bitmap.createBitmap(
                            (rendered.width * scale).toInt().coerceAtLeast(1),
                            (rendered.height * scale).toInt().coerceAtLeast(1),
                            Bitmap.Config.ARGB_8888
                        )
                        try {
                            bitmap.eraseColor(android.graphics.Color.WHITE)
                            rendered.render(bitmap, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                            if (index == pageIndex) {
                                val canvas = android.graphics.Canvas(bitmap)
                                val x = left * bitmap.width
                                val y = top * bitmap.height
                                val regionWidth = width * bitmap.width
                                val regionHeight = height * bitmap.height
                                val white = android.graphics.Paint().apply {
                                    color = android.graphics.Color.WHITE
                                    style = android.graphics.Paint.Style.FILL
                                }
                                canvas.drawRect(x, y, x + regionWidth, y + regionHeight, white)
                                val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                                    color = android.graphics.Color.BLACK
                                    textSize = (fontSize * bitmap.height / rendered.height).coerceIn(6f, 180f)
                                    typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
                                }
                                val lines = replacement.take(1000).split('\n')
                                val lineHeight = paint.fontSpacing
                                var baseline = y + paint.textSize
                                lines.take(12).forEach { line ->
                                    if (baseline <= y + regionHeight) {
                                        val fitted = android.text.TextUtils.ellipsize(
                                            line, android.text.TextPaint(paint), regionWidth.coerceAtLeast(1f),
                                            android.text.TextUtils.TruncateAt.END
                                        ).toString()
                                        canvas.drawText(fitted, x + 2f, baseline, paint)
                                    }
                                    baseline += lineHeight
                                }
                            }
                            val bytes = ByteArrayOutputStream().use { out ->
                                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                                out.toByteArray()
                            }
                            val sourcePage = source.getPage(index)
                            val sourceBox = sourcePage.mediaBox
                            val pageWidth = if (sourcePage.rotation % 180 != 0) sourceBox.height else sourceBox.width
                            val pageHeight = if (sourcePage.rotation % 180 != 0) sourceBox.width else sourceBox.height
                            val page = PDPage(PDRectangle(pageWidth, pageHeight))
                            result.addPage(page)
                            val image = PDImageXObject.createFromByteArray(result, bytes, "text_replaced_page_${index + 1}")
                            PDPageContentStream(result, page).use { it.drawImage(image, 0f, 0f, pageWidth, pageHeight) }
                        } finally { bitmap.recycle() }
                    }
                }
            }
            return saveEdited(result, "text_replaced")
        } finally {
            result.close()
            source.close()
            descriptor.close()
        }
    }

    /**
     * Visually replace an image-sized page region with a user-selected image.
     * Existing page content is rasterized to ensure the old image is not left underneath.
     * The result is flattened; original selectable text, vectors, links and form fields are lost.
     */
    fun replaceImageRegion(
        uri: Uri, imageUri: Uri, pageIndex: Int, left: Float, top: Float, width: Float, height: Float
    ): File {
        PdfEditorValidation.requireNormalizedRectangle(left, top, width, height)
        val source = openDocument(uri)
        val descriptor = openPdfFileDescriptor(uri)
            ?: run { source.close(); error("Cannot open PDF for image replacement.") }
        val replacement = context.contentResolver.openInputStream(imageUri)?.use { BitmapFactory.decodeStream(it) }
            ?: run { source.close(); descriptor.close(); error("Could not read the selected replacement image.") }
        val result = PDDocument()
        try {
            require(pageIndex in 0 until source.numberOfPages) { "Page not found." }
            android.graphics.pdf.PdfRenderer(descriptor).use { renderer ->
                require(renderer.pageCount == source.numberOfPages) { "PDF page count changed while opening." }
                for (index in 0 until renderer.pageCount) {
                    renderer.openPage(index).use { rendered ->
                        val scale = minOf(1.5f, 1800f / maxOf(rendered.width, rendered.height))
                        val bitmap = Bitmap.createBitmap(
                            (rendered.width * scale).toInt().coerceAtLeast(1),
                            (rendered.height * scale).toInt().coerceAtLeast(1),
                            Bitmap.Config.ARGB_8888
                        )
                        try {
                            bitmap.eraseColor(android.graphics.Color.WHITE)
                            rendered.render(bitmap, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                            if (index == pageIndex) {
                                val canvas = android.graphics.Canvas(bitmap)
                                val x = left * bitmap.width
                                val y = top * bitmap.height
                                val targetWidth = width * bitmap.width
                                val targetHeight = height * bitmap.height
                                val white = android.graphics.Paint().apply { color = android.graphics.Color.WHITE }
                                canvas.drawRect(x, y, x + targetWidth, y + targetHeight, white)
                                val factor = minOf(targetWidth / replacement.width, targetHeight / replacement.height)
                                val drawWidth = replacement.width * factor
                                val drawHeight = replacement.height * factor
                                val dst = android.graphics.RectF(
                                    x + (targetWidth - drawWidth) / 2f,
                                    y + (targetHeight - drawHeight) / 2f,
                                    x + (targetWidth + drawWidth) / 2f,
                                    y + (targetHeight + drawHeight) / 2f
                                )
                                canvas.drawBitmap(replacement, null, dst, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
                            }
                            val bytes = ByteArrayOutputStream().use { out ->
                                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                                out.toByteArray()
                            }
                            val sourcePage = source.getPage(index)
                            val sourceBox = sourcePage.mediaBox
                            val pageWidth = if (sourcePage.rotation % 180 != 0) sourceBox.height else sourceBox.width
                            val pageHeight = if (sourcePage.rotation % 180 != 0) sourceBox.width else sourceBox.height
                            val page = PDPage(PDRectangle(pageWidth, pageHeight))
                            result.addPage(page)
                            val pageImage = PDImageXObject.createFromByteArray(result, bytes, "image_replaced_page_${index + 1}")
                            PDPageContentStream(result, page).use { it.drawImage(pageImage, 0f, 0f, pageWidth, pageHeight) }
                        } finally { bitmap.recycle() }
                    }
                }
            }
            return saveEdited(result, "image_replaced")
        } finally {
            replacement.recycle()
            result.close()
            source.close()
            descriptor.close()
        }
    }

    /**
     * Visually cover a normalized page region with white, matching Sejda's Whiteout tool.
     * This is not secure redaction: underlying PDF objects may remain extractable.
     */
    fun whiteoutRegion(uri: Uri, pageIndex: Int, left: Float, top: Float, width: Float, height: Float): File {
        require(pageIndex >= 0) { "Page index is invalid." }
        PdfEditorValidation.requireNormalizedRectangle(left, top, width, height)
        val document = openDocument(uri)
        try {
            require(pageIndex < document.numberOfPages) { "Page not found." }
            val page = document.getPage(pageIndex)
            val box = page.cropBox
            val rectX = box.lowerLeftX + left * box.width
            val rectY = box.lowerLeftY + (1f - top - height) * box.height
            com.tom_roush.pdfbox.pdmodel.PDPageContentStream(
                document, page,
                com.tom_roush.pdfbox.pdmodel.PDPageContentStream.AppendMode.APPEND,
                true, true
            ).use { stream ->
                stream.setNonStrokingColor(255, 255, 255)
                stream.addRect(rectX, rectY, width * box.width, height * box.height)
                stream.fill()
            }
            return saveEdited(document, "whiteout")
        } finally {
            document.close()
        }
    }

    /** Crop every page to a normalized rectangle measured from the visible top-left. */
    fun cropPages(uri: Uri, left: Float, top: Float, right: Float, bottom: Float): File {
        require(left >= 0f && top >= 0f && right <= 1f && bottom <= 1f && right - left >= 0.05f && bottom - top >= 0.05f) {
            "Crop bounds must form a valid rectangle within the page."
        }
        val document = openDocument(uri)
        try {
            document.pages.forEach { page ->
                val media = page.mediaBox
                val crop = PDRectangle(
                    media.lowerLeftX + media.width * left,
                    media.lowerLeftY + media.height * (1f - bottom),
                    media.width * (right - left),
                    media.height * (bottom - top)
                )
                page.cropBox = crop
            }
            return saveEdited(document, "cropped")
        } finally { document.close() }
    }

    /** Detect mostly-white pages locally and remove them from a new PDF copy. */
    fun removeBlankPages(uri: Uri, darknessThreshold: Int = 245, maxInkRatio: Float = 0.0015f): File {
        require(darknessThreshold in 200..254 && maxInkRatio in 0.0001f..0.05f)
        val source = openDocument(uri)
        val descriptor = openPdfFileDescriptor(uri)
            ?: run { source.close(); error("Cannot open PDF for blank-page detection.") }
        val result = PDDocument()
        try {
            val kept = mutableListOf<Int>()
            android.graphics.pdf.PdfRenderer(descriptor).use { renderer ->
                require(renderer.pageCount == source.numberOfPages) { "PDF page count changed while opening." }
                for (index in 0 until renderer.pageCount) {
                    renderer.openPage(index).use { page ->
                        val scale = minOf(1f, 320f / maxOf(page.width, page.height))
                        val bitmap = Bitmap.createBitmap(
                            (page.width * scale).toInt().coerceAtLeast(1),
                            (page.height * scale).toInt().coerceAtLeast(1),
                            Bitmap.Config.ARGB_8888
                        )
                        try {
                            bitmap.eraseColor(android.graphics.Color.WHITE)
                            page.render(bitmap, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            val pixels = IntArray(bitmap.width * bitmap.height)
                            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                            val ink = pixels.count { pixel ->
                                val luminance = (android.graphics.Color.red(pixel) * 299 +
                                    android.graphics.Color.green(pixel) * 587 +
                                    android.graphics.Color.blue(pixel) * 114) / 1000
                                luminance < darknessThreshold
                            }
                            val inkRatio = ink.toFloat() / pixels.size.coerceAtLeast(1)
                            if (inkRatio > maxInkRatio) kept += index
                        } finally { bitmap.recycle() }
                    }
                }
            }
            require(kept.isNotEmpty()) { "Every page appears blank; no output was created." }
            kept.forEach { result.importPage(source.getPage(it)) }
            return saveEdited(result, "without_blank_pages")
        } finally {
            result.close()
            source.close()
            descriptor.close()
        }
    }

    /** Remove standard document information and embedded XMP metadata. */
    fun removeMetadata(uri: Uri): File {
        val document = openDocument(uri)
        try {
            document.documentInformation.apply {
                title = ""
                author = ""
                subject = ""
                keywords = ""
                creator = ""
                producer = ""
                creationDate = null
                modificationDate = null
                trapped = null
            }
            document.documentCatalog.metadata = null
            return saveEdited(document, "metadata_removed")
        } finally { document.close() }
    }

    /** Decrypt a PDF only when the supplied password is valid and export a separate copy. */
    fun unlockPdf(uri: Uri, password: String): File {
        require(password.isNotEmpty()) { "Enter the PDF password." }
        val input = if (uri.scheme == "file") {
            File(uri.path ?: error("Invalid draft PDF path.")).inputStream()
        } else {
            context.contentResolver.openInputStream(uri) ?: error("Cannot open PDF.")
        }
        val document = input.use { PDDocument.load(it, password) }
        try {
            require(document.isEncrypted) { "This PDF is not password protected." }
            document.isAllSecurityToBeRemoved = true
            return saveEdited(document, "unlocked")
        } finally { document.close() }
    }

    /** Return editable AcroForm field names for the form-fill screen. */
    fun listFormFields(uri: Uri): List<String> {
        val document = openDocument(uri)
        try {
            val form = document.documentCatalog.acroForm ?: return emptyList()
            return form.fields.mapNotNull { it.fullyQualifiedName }.sorted()
        } finally { document.close() }
    }

    /**
     * Add a real interactive text form field to a page. Coordinates and dimensions
     * are normalized from the page's top-left corner; field remains editable in PDF readers.
     */
    fun addTextFormField(
        uri: Uri, fieldName: String, pageIndex: Int,
        left: Float, top: Float, width: Float, height: Float,
        fontSize: Float = 11f
    ): File {
        require(fieldName.isNotBlank() && fieldName.matches(Regex("[A-Za-z][A-Za-z0-9_.-]{0,63}"))) {
            "Use a field name beginning with a letter and containing only letters, numbers, dots, dashes or underscores."
        }
        PdfEditorValidation.requireNormalizedRectangle(left, top, width, height)
        require(fontSize.isFinite() && fontSize in 6f..36f) { "Field font size must be between 6 and 36 points." }
        val document = openDocument(uri)
        try {
            PdfEditorValidation.requirePageIndex(pageIndex, document.numberOfPages)
            val form = document.documentCatalog.acroForm ?: PDAcroForm(document).also {
                document.documentCatalog.acroForm = it
                it.defaultResources = PDResources()
                it.defaultResources!!.put(COSName.getPDFName("Helv"), PDType1Font.HELVETICA)
            }
            require(form.getField(fieldName) == null) { "A form field with this name already exists." }
            if (form.defaultResources == null) {
                form.defaultResources = PDResources()
                form.defaultResources!!.put(COSName.getPDFName("Helv"), PDType1Font.HELVETICA)
            }
            val field = PDTextField(form)
            field.partialName = fieldName
            field.defaultAppearance = "/Helv ${fontSize} Tf 0 g"
            val page = document.getPage(pageIndex)
            val box = page.cropBox
            val rect = PDRectangle(
                box.lowerLeftX + box.width * left,
                box.lowerLeftY + box.height * (1f - top - height),
                box.width * width,
                box.height * height
            )
            val widget = field.widgets.first()
            widget.rectangle = rect
            widget.page = page
            page.annotations.add(widget)
            form.fields.add(field)
            form.needAppearances = true
            return saveEdited(document, "form_field_added")
        } finally { document.close() }
    }

    /** Fill a named AcroForm field and export a separate PDF copy. */
    fun fillFormField(uri: Uri, fieldName: String, value: String): File {
        require(fieldName.isNotBlank()) { "Choose a form field." }
        val document = openDocument(uri)
        try {
            val form = document.documentCatalog.acroForm ?: error("This PDF has no interactive form.")
            val field = form.getField(fieldName) ?: error("Form field not found.")
            field.setValue(value)
            return saveEdited(document, "form_filled")
        } finally { document.close() }
    }

    /** List annotations and their page-space rectangles for selection/editing tools. */
    fun listPageAnnotations(uri: Uri, pageIndex: Int): List<PdfAnnotationInfo> {
        val document = openDocument(uri)
        try {
            PdfEditorValidation.requirePageIndex(pageIndex, document.numberOfPages)
            return document.getPage(pageIndex).annotations.mapIndexed { index, annotation ->
                val rect = annotation.rectangle
                PdfAnnotationInfo(index, annotation.subtype ?: "Unknown", annotation.contents ?: "",
                    rect.lowerLeftX, rect.lowerLeftY, rect.width, rect.height, annotation.isReadOnly)
            }
        } finally { document.close() }
    }

    /** Move or resize an existing annotation in PDF points; content objects are not flattened. */
    fun transformAnnotation(uri: Uri, pageIndex: Int, annotationIndex: Int, x: Float, y: Float, width: Float, height: Float): File {
        require(listOf(x, y, width, height).all { it.isFinite() }) { "Invalid annotation geometry." }
        require(width > 0f && height > 0f) { "Annotation size must be positive." }
        val document = openDocument(uri)
        try {
            PdfEditorValidation.requirePageIndex(pageIndex, document.numberOfPages)
            val page = document.getPage(pageIndex)
            val annotation = page.annotations.getOrNull(annotationIndex) ?: error("Annotation not found.")
            require(!annotation.isReadOnly) { "This annotation is read-only." }
            require(x >= 0f && y >= 0f && x + width <= page.mediaBox.width && y + height <= page.mediaBox.height) {
                "Annotation must remain inside the page bounds."
            }
            annotation.rectangle = PDRectangle(x, y, width, height)
            return saveEdited(document, "annotation_edit")
        } finally { document.close() }
    }
    /** Remove one selected annotation without flattening the underlying page content. */
    fun deleteAnnotation(uri: Uri, pageIndex: Int, annotationIndex: Int): File {
        val document = openDocument(uri)
        try {
            PdfEditorValidation.requirePageIndex(pageIndex, document.numberOfPages)
            val annotations = document.getPage(pageIndex).annotations
            require(annotationIndex in annotations.indices) { "Annotation not found." }
            val annotation = annotations[annotationIndex]
            require(!annotation.isReadOnly) { "This annotation is read-only." }
            annotations.removeAt(annotationIndex)
            return saveEdited(document, "annotation_deleted")
        } finally { document.close() }
    }

    fun pageCount(uri: Uri): Int {
        val input = if (uri.scheme == "file") {
            File(uri.path ?: error("Invalid draft PDF path.")).inputStream()
        } else {
            context.contentResolver.openInputStream(uri) ?: error("Cannot open PDF.")
        }
        return input.use { PDDocument.load(it).use { pdf -> pdf.numberOfPages } }
    }

    private fun openPdfFileDescriptor(uri: Uri): android.os.ParcelFileDescriptor? {
        return if (uri.scheme == "file") {
            runCatching {
                android.os.ParcelFileDescriptor.open(
                    File(uri.path ?: error("Invalid draft PDF path.")),
                    android.os.ParcelFileDescriptor.MODE_READ_ONLY
                )
            }.getOrNull()
        } else {
            context.contentResolver.openFileDescriptor(uri, "r")
        }
    }

    private fun openDocument(uri: Uri): PDDocument {
        // Edited drafts are kept in the app cache and addressed with file:// URIs.
        // Supporting them here lets subsequent editing operations consume the
        // previous operation's output instead of silently restarting from the source.
        val input = if (uri.scheme == "file") {
            val path = uri.path ?: error("Invalid draft PDF path.")
            File(path).inputStream()
        } else {
            context.contentResolver.openInputStream(uri) ?: error("Cannot open PDF.")
        }
        return input.use { PDDocument.load(it) }
    }

    /** Save a PDF to the user-selected destination and verify the actual stored bytes. */
    fun savePdfToUri(source: File, resolver: ContentResolver, target: Uri, password: String? = null): PdfSaveVerification {
        val sourceVerification = verifySavedPdf(source, password = password)
        source.inputStream().use { input ->
            resolver.openOutputStream(target)?.use { output -> input.copyTo(output) }
                ?: error("Cannot write to the selected destination.")
        }
        val savedVerification = verifySavedUri(target, sourceVerification.pageCount, password)
        require(savedVerification.byteCount == sourceVerification.byteCount) {
            "Save verification failed: destination size does not match the edited PDF."
        }
        return savedVerification
    }

    /** Generic copy for non-PDF exports such as ZIP archives. */
    fun saveToUri(source: File, resolver: ContentResolver, target: Uri) {
        source.inputStream().use { input ->
            resolver.openOutputStream(target)?.use { output -> input.copyTo(output) }
                ?: error("Cannot write to the selected destination.")
        }
    }
}
