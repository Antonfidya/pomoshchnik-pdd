package ru.p10.pdd.core

import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.util.zip.ZipInputStream
import kotlinx.serialization.Serializable

/** A text the user added, such as the rules of an insurer. */
@Serializable
data class UserDocument(val id: String, val title: String, val text: String, val addedAt: Long, val useInAi: Boolean = true)

object OwnDocuments {
    const val MAX_DOCUMENTS = 10
    const val MAX_TEXT = 400_000
    private const val WHOLE = 5_000
    private const val CONTEXT = 6_000
    private const val PIECE = 900
    private const val HITS = 8

    /** The parts of the documents that answer [query]; short documents go whole. */
    fun context(documents: List<UserDocument>, query: String): String {
        val used = documents.filter { it.useInAi && it.text.isNotBlank() }
        if (used.sumOf { it.text.length } <= WHOLE) return used.joinToString("\n\n") { "Документ «${it.title}»\n${it.text.trim()}" }
        val books = used.map { document ->
            LawBook(document.id, "", "", "", pieces(document.text).mapIndexed { index, piece -> LawItem("$index", "", "", piece, "") })
        }
        val hits = LawIndex(books).search(query, HITS)
        val titles = used.associate { it.id to it.title }
        return buildString {
            hits.forEach { hit ->
                val entry = "Документ «${titles[hit.document]}», отрывок\n${hit.item.text}\n\n"
                if (length + entry.length <= CONTEXT) append(entry)
            }
        }.trim()
    }

    internal fun pieces(text: String): List<String> {
        val result = mutableListOf<String>()
        val piece = StringBuilder()
        fun close() {
            if (piece.isNotBlank()) result += piece.trim().toString()
            piece.clear()
        }
        for (line in text.lineSequence().flatMap { it.trim().chunked(PIECE) }) {
            if (piece.length + line.length > PIECE) close()
            piece.append(line).append('\n')
        }
        close()
        return result
    }
}

object TextFiles {
    /** Old Russian files are often not in UTF-8. */
    fun decode(bytes: ByteArray): String = try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: CharacterCodingException) {
        String(bytes, Charset.forName("windows-1251"))
    }.trimStart('\uFEFF')

    private val paragraph = Regex("""</w:p>|<w:br\s*/>""")
    private val tab = Regex("""<w:tab\s*/>""")
    private val tag = Regex("""<[^>]+>""")
    private val number = Regex("""&#(x?)([0-9a-fA-F]+);""")

    fun docx(input: InputStream): String {
        val zip = ZipInputStream(input)
        val entry = generateSequence(zip::getNextEntry).find { it.name == "word/document.xml" }
            ?: throw IOException("Это не документ Word")
        val xml = zip.readLimited(LIMIT, entry.name).decodeToString()
        return xml.substringAfter("<w:body>", xml).replace(Regex("""\r?\n"""), "").replace(paragraph, "\n").replace(tab, "\t").replace(tag, "")
            .replace(number) { match ->
                match.groupValues[2].toIntOrNull(if (match.groupValues[1].isEmpty()) 10 else 16)
                    ?.takeIf(Character::isValidCodePoint)?.let { String(Character.toChars(it)) }.orEmpty()
            }
            .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&").trim()
    }

    private const val LIMIT = 40 * 1024 * 1024
}

/** Reads at most [limit] bytes: a small archive may unpack into a huge one. */
fun InputStream.readLimited(limit: Int, name: String): ByteArray {
    val output = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val read = read(buffer)
        if (read < 0) return output.toByteArray()
        if (output.size() + read > limit) throw IOException("Слишком большой файл: $name")
        output.write(buffer, 0, read)
    }
}
