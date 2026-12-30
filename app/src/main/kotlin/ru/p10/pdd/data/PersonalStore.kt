package ru.p10.pdd.data

import android.content.Context
import android.graphics.pdf.PdfRenderer
import android.graphics.pdf.PdfRendererPreV
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.ext.SdkExtensions
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import ru.p10.pdd.core.OwnDocuments
import ru.p10.pdd.core.TextFiles
import ru.p10.pdd.core.UserDocument
import ru.p10.pdd.core.readLimited

/** What the driver would otherwise copy by hand into the accident notice. */
@Serializable
data class DriverProfile(
    val name: String = "", val birth: String = "", val address: String = "", val phone: String = "",
    val licence: String = "", val categories: String = "", val licenceDate: String = "", val right: String = "",
    val model: String = "", val plate: String = "", val vin: String = "", val certificate: String = "",
    /** Empty when the driver is the owner. */
    val owner: String = "", val ownerAddress: String = "",
    val insurer: String = "", val policy: String = "", val policyUntil: String = "", val casco: Boolean = false,
) {
    val isEmpty: Boolean get() = this == DriverProfile(casco = casco)

    /** Texts for the points of the notice, by their numbers. */
    fun notice(): Map<String, String> {
        fun line(vararg parts: String) = parts.filter(String::isNotBlank).joinToString(", ")
        fun part(label: String, value: String) = if (value.isBlank()) "" else "$label ${value.trim()}"
        return mapOf(
            "4" to line(model.trim(), part("госномер", plate), part("VIN", vin), part("СТС", certificate)),
            "5" to if (owner.isBlank()) line(name.trim(), address.trim()) else line(owner.trim(), ownerAddress.trim()),
            "6" to line(name.trim(), part("дата рождения", birth), address.trim(), part("тел.", phone), part("права", licence),
                part("категории", categories), part("выданы", licenceDate), part("документ на машину:", right)),
            "7" to line(insurer.trim(), part("полис", policy), part("до", policyUntil)).let {
                if (it.isEmpty()) it else "$it, КАСКО ${if (casco) "есть" else "нет"}"
            },
        ).filterValues(String::isNotEmpty)
    }

    /** Fills only the empty points of the car [car], what is typed by hand stays. */
    fun fill(notice: Map<String, String>, car: String): Map<String, String> =
        notice + notice().mapKeys { "${it.key}.$car" }.plus("14" to car).filterKeys { notice[it].isNullOrBlank() }
}

/** One encrypted file. A new copy replaces the old one only after it is fully written. */
private class SecretFile<T>(private val file: File, private val serializer: KSerializer<T>) {
    private val binding = "personal:${file.name}"

    fun read(): T? {
        if (!file.exists()) return null
        return json.decodeFromString(serializer, CaseCipher.decrypt(file.readBytes(), binding).decodeToString())
    }

    fun write(value: T) {
        file.parentFile?.mkdirs()
        val fresh = File(file.path + ".new")
        fresh.outputStream().use {
            it.write(CaseCipher.encrypt(json.encodeToString(serializer, value).encodeToByteArray(), binding))
            it.fd.sync()
        }
        Files.move(fresh.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}

/** The data of the driver and own documents: encrypted, on this phone only. */
class PersonalStore private constructor(context: Context) {
    private val directory = File(context.noBackupFilesDir, "personal")
    private val profileFile = SecretFile(File(directory, "profile"), DriverProfile.serializer())
    private val documentsFile = SecretFile(File(directory, "documents"), ListSerializer(UserDocument.serializer()))
    private val lock = Mutex()

    var profile by mutableStateOf(DriverProfile())
        private set
    var documents by mutableStateOf(emptyList<UserDocument>())
        private set

    /** The files exist but cannot be read: they are not overwritten without a new command of the user. */
    var unreadable by mutableStateOf(false)
        private set

    private fun load() {
        try {
            profile = profileFile.read() ?: DriverProfile()
            documents = documentsFile.read().orEmpty()
        } catch (_: Exception) {
            unreadable = true
        }
    }

    suspend fun save(value: DriverProfile) = store {
        profileFile.write(value)
        profile = value
    }

    suspend fun change(edit: (List<UserDocument>) -> List<UserDocument>) = store {
        val next = edit(documents)
        documentsFile.write(next)
        documents = next
    }

    private suspend fun store(write: () -> Unit) = withContext(NonCancellable + Dispatchers.IO) { lock.withLock { write() } }

    companion object {
        private val creation = Mutex()
        private var store: PersonalStore? = null

        suspend fun get(context: Context): PersonalStore = creation.withLock {
            store ?: withContext(Dispatchers.IO) { PersonalStore(context.applicationContext).also { it.load() } }.also { store = it }
        }
    }
}

/** The message is shown to the user as it is. */
class DocumentError(message: String) : IOException(message)

internal fun fileName(context: Context, uri: Uri): String =
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    }.orEmpty().filterNot(Char::isISOControl).trim().take(120).ifEmpty { "Без названия" }

internal object DocumentReader {
    private const val MAX_FILE = 30 * 1024 * 1024

    suspend fun read(context: Context, uri: Uri): UserDocument = withContext(Dispatchers.IO) {
        val name = fileName(context, uri)
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readLimited(MAX_FILE, name) } ?: throw DocumentError("Файл не открылся.")
        val text = when {
            bytes.startsWith("%PDF") -> pdf(context, bytes)
            bytes.startsWith("PK") -> try {
                TextFiles.docx(bytes.inputStream())
            } catch (_: IOException) {
                throw DocumentError("Этот файл не читается. Подойдут PDF, DOCX и TXT.")
            }
            bytes.any { it == 0.toByte() } -> throw DocumentError("Этот файл не читается. Подойдут PDF, DOCX и TXT.")
            else -> TextFiles.decode(bytes)
        }
        document(name.substringBeforeLast('.'), text)
    }

    fun document(title: String, text: String): UserDocument {
        val clean = text.replace("\u0000", "").replace(Regex("""[ \t]+"""), " ").replace(Regex("""\n\s*\n+"""), "\n").trim()
        if (clean.isEmpty()) throw DocumentError("В файле нет текста. Скорее всего, это скан или фото: скопируйте текст и вставьте его вручную.")
        if (clean.length > OwnDocuments.MAX_TEXT) throw DocumentError("Документ слишком большой. Оставьте нужные разделы и добавьте их отдельно.")
        return UserDocument(UUID.randomUUID().toString(), title.trim().ifEmpty { "Документ" }, clean, System.currentTimeMillis())
    }

    private fun ByteArray.startsWith(text: String) = size >= text.length && text.indices.all { this[it].toInt() == text[it].code }

    /** The reader needs a real file; the copy lives only while it is read. */
    private fun pdf(context: Context, bytes: ByteArray): String {
        val newest = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM
        val updated = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S) >= 13
        if (!newest && !updated) throw DocumentError("На этой версии Android приложение не читает PDF. Скопируйте нужный текст и вставьте его вручную.")
        val copy = File.createTempFile("document", ".pdf", context.cacheDir)
        try {
            copy.writeBytes(bytes)
            val file = ParcelFileDescriptor.open(copy, ParcelFileDescriptor.MODE_READ_ONLY)
            return if (newest) PdfRenderer(file).use { reader ->
                (0 until reader.pageCount).joinToString("\n") { index -> reader.openPage(index).use { page -> page.textContents.joinToString("") { it.text } } }
            } else PdfRendererPreV(file).use { reader ->
                (0 until reader.pageCount).joinToString("\n") { index -> reader.openPage(index).use { page -> page.textContents.joinToString("") { it.text } } }
            }
        } catch (_: SecurityException) {
            throw DocumentError("PDF закрыт паролем. Снимите пароль или вставьте текст вручную.")
        } catch (error: IOException) {
            throw DocumentError("PDF не читается. Скопируйте нужный текст и вставьте его вручную.").apply { initCause(error) }
        } finally {
            copy.delete()
        }
    }
}
