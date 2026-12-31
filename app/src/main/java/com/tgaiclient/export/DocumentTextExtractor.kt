package com.tgaiclient.export

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Xml
import com.tgaiclient.data.db.PromptAttachmentEntity
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

object DocumentTextExtractor {
    @Volatile
    private var pdfBoxInitialized = false

    private const val MAX_EXTRACTED_CHARS = 150_000

    suspend fun importDocumentAsAttachment(
        context: Context,
        promptId: Long,
        uri: Uri
    ): PromptAttachmentEntity = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val rawName = queryDisplayName(context, uri) ?: "document_${System.currentTimeMillis()}.txt"
        val rawMime = resolver.getType(uri).orEmpty()

        // Handle virtual Google Docs / Drive documents via openTypedAssetFileDescriptor if needed
        val (resolvedBytes, resolvedName, resolvedMime) = readDocumentBytes(context, uri, rawName, rawMime)

        val attachmentsDir = File(context.filesDir, "prompt_attachments").apply { mkdirs() }
        val safeName = resolvedName.replace(Regex("[^\\p{L}\\p{N}._-]+"), "_").take(80)
            .ifBlank { "doc_${System.currentTimeMillis()}.txt" }
        val savedFile = File(attachmentsDir, "p${promptId}_${System.currentTimeMillis()}_$safeName")
        savedFile.writeBytes(resolvedBytes)

        val extracted = extractTextFromBytes(
            context = context,
            bytes = resolvedBytes,
            fileName = resolvedName,
            mimeType = resolvedMime
        ).trim().take(MAX_EXTRACTED_CHARS)

        if (extracted.isBlank()) {
            throw IllegalStateException(
                "Не удалось извлечь текст из «$resolvedName» (возможно, это скан без текстового слоя). Попробуйте экспортировать файл в .txt или .docx."
            )
        }

        PromptAttachmentEntity(
            promptId = promptId,
            fileName = resolvedName,
            mimeType = resolvedMime.ifBlank { guessMimeType(resolvedName) },
            extractedText = extracted,
            localFilePath = savedFile.absolutePath,
            sizeBytes = resolvedBytes.size.toLong()
        )
    }

    suspend fun createTextAttachment(
        context: Context,
        promptId: Long,
        title: String,
        content: String
    ): PromptAttachmentEntity = withContext(Dispatchers.IO) {
        val cleanContent = content.trim().take(MAX_EXTRACTED_CHARS)
        if (cleanContent.isEmpty()) {
            throw IllegalArgumentException("Текст вложения не может быть пустым")
        }
        val baseTitle = title.trim()
            .ifBlank { "notes_${System.currentTimeMillis() % 10000}" }
            .removeSuffix(".txt")
        val fileName = "$baseTitle.txt"

        val attachmentsDir = File(context.filesDir, "prompt_attachments").apply { mkdirs() }
        val safeName = fileName.replace(Regex("[^\\p{L}\\p{N}._-]+"), "_").take(80)
        val savedFile = File(attachmentsDir, "p${promptId}_${System.currentTimeMillis()}_$safeName")
        val bytes = cleanContent.toByteArray(Charsets.UTF_8)
        savedFile.writeBytes(bytes)

        PromptAttachmentEntity(
            promptId = promptId,
            fileName = fileName,
            mimeType = "text/plain",
            extractedText = cleanContent,
            localFilePath = savedFile.absolutePath,
            sizeBytes = bytes.size.toLong()
        )
    }

    fun writeExtractedCopyForRestore(
        context: Context,
        promptId: Long,
        fileName: String,
        extractedText: String
    ): String? {
        return try {
            val dir = File(context.filesDir, "prompt_attachments").apply { mkdirs() }
            val safe = fileName.replace(Regex("[^\\p{L}\\p{N}._-]+"), "_").take(80)
                .ifBlank { "restored.txt" }
            val out = File(dir, "p${promptId}_${System.currentTimeMillis()}_$safe")
            out.writeText(extractedText, Charsets.UTF_8)
            out.absolutePath
        } catch (_: Throwable) {
            null
        }
    }

    private fun readDocumentBytes(
        context: Context,
        uri: Uri,
        rawName: String,
        rawMime: String
    ): Triple<ByteArray, String, String> {
        val resolver = context.contentResolver

        // Google Docs / Drive virtual files expose exportable stream types (text/plain, docx, pdf)
        val streamTypes = try {
            resolver.getStreamTypes(uri, "*/*")
        } catch (_: Throwable) {
            null
        }
        val isGoogleDocMime = rawMime.contains("google-apps.document", ignoreCase = true) ||
            rawName.endsWith(".gdoc", ignoreCase = true)

        if (isGoogleDocMime && !streamTypes.isNullOrEmpty()) {
            val preferred = listOf(
                "text/plain" to ".txt",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document" to ".docx",
                "application/pdf" to ".pdf"
            )
            for ((targetMime, ext) in preferred) {
                if (streamTypes.any { it.equals(targetMime, ignoreCase = true) }) {
                    try {
                        resolver.openTypedAssetFileDescriptor(uri, targetMime, null)?.use { afd ->
                            val bytes = afd.createInputStream().use { it.readBytes() }
                            val finalName = if (rawName.contains('.')) rawName else "$rawName$ext"
                            return Triple(bytes, finalName, targetMime)
                        }
                    } catch (_: Throwable) {
                    }
                }
            }
        }

        val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalStateException("Не удалось открыть выбранный файл")
        return Triple(bytes, rawName, rawMime)
    }

    fun extractTextFromBytes(
        context: Context?,
        bytes: ByteArray,
        fileName: String,
        mimeType: String
    ): String {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val mime = mimeType.lowercase()

        return when {
            ext == "pdf" || mime.contains("pdf") -> {
                extractPdf(context, bytes)
            }

            ext == "docx" || mime.contains("wordprocessingml") -> {
                extractDocx(ByteArrayInputStream(bytes))
            }

            ext == "odt" || mime.contains("opendocument.text") -> {
                extractOdt(ByteArrayInputStream(bytes))
            }

            ext == "html" || ext == "htm" || mime.contains("html") -> {
                stripHtml(bytes.toString(Charsets.UTF_8))
            }

            ext == "rtf" || mime.contains("rtf") -> {
                stripRtf(bytes.toString(Charsets.UTF_8))
            }

            ext == "doc" || mime == "application/msword" -> {
                extractLegacyDocFallback(bytes)
            }

            else -> {
                bytes.toString(Charsets.UTF_8)
            }
        }
    }

    private fun extractPdf(context: Context?, bytes: ByteArray): String {
        if (context != null && !pdfBoxInitialized) {
            PDFBoxResourceLoader.init(context.applicationContext)
            pdfBoxInitialized = true
        }
        PDDocument.load(ByteArrayInputStream(bytes)).use { document ->
            val stripper = PDFTextStripper()
            return stripper.getText(document).orEmpty()
        }
    }

    internal fun extractDocx(input: InputStream): String {
        ZipInputStream(input).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (entry.name == "word/document.xml") {
                    return parseXmlTextNodes(zip, paragraphTag = "p", textTag = "t", lineBreakTags = setOf("br", "cr"))
                }
                entry = zip.nextEntry
            }
        }
        return ""
    }

    internal fun extractOdt(input: InputStream): String {
        ZipInputStream(input).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (entry.name == "content.xml") {
                    return parseXmlTextNodes(zip, paragraphTag = "p", textTag = null, lineBreakTags = setOf("line-break"))
                }
                entry = zip.nextEntry
            }
        }
        return ""
    }

    private fun parseXmlTextNodes(
        input: InputStream,
        paragraphTag: String,
        textTag: String?,
        lineBreakTags: Set<String>
    ): String {
        val sb = StringBuilder()
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(input, "UTF-8")

        var insideTextTag = textTag == null
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val name = parser.name
                    if (textTag != null && name == textTag) {
                        insideTextTag = true
                    } else if (name in lineBreakTags) {
                        sb.append('\n')
                    } else if (name == "tab") {
                        sb.append('\t')
                    }
                }

                XmlPullParser.TEXT -> {
                    if (insideTextTag && !parser.text.isNullOrEmpty()) {
                        sb.append(parser.text)
                    }
                }

                XmlPullParser.END_TAG -> {
                    val name = parser.name
                    if (textTag != null && name == textTag) {
                        insideTextTag = false
                    } else if (name == paragraphTag || name == "h") {
                        if (sb.isNotEmpty() && sb.last() != '\n') {
                            sb.append('\n')
                        }
                    }
                }
            }
            event = parser.next()
        }
        return sb.toString().replace(Regex("\n{3,}"), "\n\n").trim()
    }

    internal fun stripHtml(html: String): String {
        return html
            .replace(Regex("(?is)<(script|style)[^>]*>.*?</\\1>"), " ")
            .replace(Regex("(?i)<(br|p|div|li|tr|h[1-6])[^>]*>"), "\n")
            .replace(Regex("<[^>]+>"), " ")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace(Regex("[ \\t]+"), " ")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }

    internal fun stripRtf(rtf: String): String {
        return rtf
            .replace(Regex("\\\\par[d]?\\b"), "\n")
            .replace(Regex("\\\\'[0-9a-fA-F]{2}"), "")
            .replace(Regex("\\\\[a-zA-Z]+-?\\d* ?"), "")
            .replace("{", "")
            .replace("}", "")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }

    private fun extractLegacyDocFallback(bytes: ByteArray): String {
        // Legacy binary .doc stores body text either as UTF-16LE or 8-bit text runs
        val utf16 = String(bytes, Charsets.UTF_16LE)
        val unicodeChunks = Regex("[\\p{L}\\p{N}\\s.,;:!?()\\-\"«»]{20,}")
            .findAll(utf16)
            .map { it.value.trim() }
            .filter { it.any { ch -> ch.isLetter() } }
            .toList()
        if (unicodeChunks.isNotEmpty()) {
            return unicodeChunks.joinToString("\n").trim()
        }
        val utf8 = String(bytes, Charsets.UTF_8)
        return Regex("[\\p{L}\\p{N}\\s.,;:!?()\\-\"«»]{20,}")
            .findAll(utf8)
            .map { it.value.trim() }
            .joinToString("\n")
            .trim()
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        } catch (_: Throwable) {
            null
        }
    }

    private fun guessMimeType(fileName: String): String {
        return when (fileName.substringAfterLast('.', "").lowercase()) {
            "txt", "md", "csv" -> "text/plain"
            "pdf" -> "application/pdf"
            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "doc" -> "application/msword"
            "odt" -> "application/vnd.oasis.opendocument.text"
            "html", "htm" -> "text/html"
            "rtf" -> "application/rtf"
            else -> "application/octet-stream"
        }
    }
}
