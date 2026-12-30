package ru.p10.pdd.data

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.room.Room
import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import ru.p10.pdd.core.AccidentDraft
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.time.ZoneId
import java.util.UUID

@Serializable
data class EvidenceAsset(
    val id: String,
    val caseId: String,
    val name: String,
    val mime: String,
    val bytes: Long,
    val sha256: String,
    val importedAtMillis: Long,
)

@Serializable
data class CaseEvent(val createdAtMillis: Long, val action: String)

internal enum class DraftWriteStatus { SAVING, SAVED, FAILED }

internal class DraftEdit(val draft: AccidentDraft, val status: DraftWriteStatus)

class CaseRepository(context: Context) {
    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver
    private val directory = File(appContext.noBackupFilesDir, "case-images")
    private val db = database(appContext)
    private val dao = db.cases()
    // Changes are serialized by imageLock, which is shared by all repository instances.
    @Volatile
    private var recoveredOnOpen = false

    fun observeCases(): Flow<List<AccidentDraft>> = dao.observeCases()
        .map { rows -> rows.map(::decodeCase) }.afterRecovery()

    fun observeCase(id: String): Flow<AccidentDraft?> = dao.observeCase(id)
        .map { it?.let(::decodeCase) }.afterRecovery()

    fun observeEvidence(caseId: String): Flow<List<EvidenceAsset>> = dao.observeEvidence(caseId)
        .map { rows -> rows.map(::decodeEvidence) }.afterRecovery()

    fun observeEvents(caseId: String): Flow<List<CaseEvent>> = dao.observeEvents(caseId)
        .map { rows -> rows.map { CaseEvent(it.createdAtMillis, it.action) } }.afterRecovery()

    suspend fun create(): AccidentDraft = withContext(Dispatchers.IO) {
        ensureRecovered()
        val now = System.currentTimeMillis()
        val draft = AccidentDraft(UUID.randomUUID().toString(), now, now, ZoneId.systemDefault().id)
        db.withTransaction {
            dao.insert(encodeCase(draft))
            dao.insert(EventRow(caseId = draft.id, createdAtMillis = now, action = "Дело создано"))
        }
        draft
    }

    suspend fun save(draft: AccidentDraft) = withContext(Dispatchers.IO) {
        ensureRecovered()
        val row = encodeCase(draft)
        db.withTransaction {
            check(dao.update(row) == 1) { "Дело не найдено" }
            dao.insert(EventRow(caseId = draft.id, createdAtMillis = draft.updatedAtMillis, action = "Дело сохранено"))
        }
    }

    internal fun currentEdit(id: String): DraftEdit? = edits.value[id]

    internal fun observeEdit(id: String): Flow<DraftEdit?> =
        edits.map { it[id] }.distinctUntilChanged()

    internal fun submitEdit(initial: AccidentDraft, transform: (AccidentDraft) -> AccidentDraft) {
        queueEdit(initial.id) { edit ->
            val latest = edit?.draft ?: initial
            transform(latest).takeIf { it != latest }
        }
    }

    internal fun retryEdit(id: String) {
        queueEdit(id) { edit -> edit?.takeIf { it.status == DraftWriteStatus.FAILED }?.draft }
    }

    private fun queueEdit(id: String, transform: (DraftEdit?) -> AccidentDraft?) {
        while (true) {
            val current = edits.value
            val draft = transform(current[id]) ?: return
            val edit = DraftEdit(draft.copy(updatedAtMillis = System.currentTimeMillis()), DraftWriteStatus.SAVING)
            if (edits.compareAndSet(current, current + (id to edit))) {
                editScope.launch {
                    editLock.withLock {
                        if (edits.value[id] === edit) persistEdit(id, edit)
                    }
                }
                return
            }
        }
    }

    internal suspend fun savedSnapshot(initial: AccidentDraft): AccidentDraft? = withContext(NonCancellable) {
        editLock.withLock {
            val edit = edits.value[initial.id] ?: return@withLock initial
            persistEdit(initial.id, edit)
        }
    }

    private suspend fun persistEdit(id: String, edit: DraftEdit): AccidentDraft? {
        if (edit.status == DraftWriteStatus.SAVED) return edit.draft
        val status = try {
            save(edit.draft)
            DraftWriteStatus.SAVED
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            DraftWriteStatus.FAILED
        }
        edits.update { current ->
            if (current[id] === edit) current + (id to DraftEdit(edit.draft, status)) else current
        }
        return edit.draft.takeIf { status == DraftWriteStatus.SAVED }
    }

    suspend fun delete(id: String) = editLock.withLock {
        withContext(Dispatchers.IO) { deleteStoredCase(id) }
    }

    private suspend fun deleteStoredCase(id: String) {
        imageLock.withLock {
            currentCoroutineContext().ensureActive()
            withContext(NonCancellable) {
                dao.delete(id)
                edits.update { it - id }
                recoveredOnOpen = false
                recoverOnOpen()
            }
        }
    }

    suspend fun importImage(caseId: String, uri: Uri): EvidenceAsset = withContext(Dispatchers.IO) {
        require(uri.scheme == ContentResolver.SCHEME_CONTENT) { "Выберите фотографию через системное окно" }
        imageLock.withLock {
            removeOrphans()
            recoveredOnOpen = true
            if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Не удалось открыть хранилище фото")
            val id = UUID.randomUUID().toString()
            val temp = File(directory, "$id.pending")
            val published = imageFile(id)
            var committed = false
            try {
                val name = displayName(uri)
                val metadata = writeImage(caseId, id, uri, temp, name)
                EvidenceImages.decode(readOriginal(temp, metadata)).recycle()
                val row = EvidenceRow(id, caseId, metadata.importedAtMillis, encodeEvidence(metadata))
                currentCoroutineContext().ensureActive()
                withContext(NonCancellable) {
                    if (!temp.renameTo(published)) throw IOException("Не удалось сохранить фотографию")
                    db.withTransaction {
                        dao.insert(row)
                        dao.insert(EventRow(caseId = caseId, createdAtMillis = metadata.importedAtMillis, action = "Фото добавлено"))
                    }
                    committed = true
                }
                metadata
            } finally {
                temp.delete()
                if (!committed) published.delete()
            }
        }
    }

    /** The record goes first, then its file; an interrupted removal is finished on the next opening. */
    suspend fun deleteImage(assetId: String) = withContext(Dispatchers.IO) {
        imageLock.withLock {
            currentCoroutineContext().ensureActive()
            withContext(NonCancellable) {
                db.withTransaction {
                    val row = dao.evidence(assetId) ?: return@withTransaction
                    dao.deleteEvidence(row.id)
                    dao.insert(EventRow(caseId = row.caseId, createdAtMillis = System.currentTimeMillis(), action = "Фото удалено"))
                }
                recoveredOnOpen = false
                recoverOnOpen()
            }
        }
    }

    suspend fun readPreview(assetId: String): ByteArray = withContext(Dispatchers.IO) {
        imageLock.withLock {
            recoverOnOpen()
            val row = checkNotNull(dao.evidence(assetId)) { "Фотография не найдена" }
            EvidenceImages.preview(readOriginal(imageFile(row.id), decodeEvidence(row)))
        }
    }

    /** Everything about all cases, unsaved edits included, for a copy of the data. */
    internal suspend fun copies(): List<CaseCopy> = withContext(Dispatchers.IO) {
        observeCases().first().map { stored ->
            val draft = savedSnapshot(stored) ?: throw IOException("Последние изменения дела не сохранились")
            CaseCopy(draft, observeEvidence(draft.id).first(), observeEvents(draft.id).first())
        }
    }

    internal suspend fun original(asset: EvidenceAsset): ByteArray = withContext(Dispatchers.IO) {
        imageLock.withLock { readOriginal(imageFile(asset.id), asset) }
    }

    /**
     * Adds the cases that are not on the phone yet and returns their number. [images] gives the photos one by one;
     * until all of them are in place, the cases do not appear.
     */
    internal suspend fun restore(copies: List<CaseCopy>, images: ((String, ByteArray) -> Unit) -> Unit): Int = withContext(Dispatchers.IO) {
        imageLock.withLock {
            recoverOnOpen()
            val known = dao.caseIds().toSet()
            val fresh = copies.filter { it.draft.id !in known }
            require(fresh.all { copy -> UUID.fromString(copy.draft.id).toString() == copy.draft.id && copy.evidence.all { it.caseId == copy.draft.id } }) { "Недопустимое дело" }
            val assets = fresh.flatMap(CaseCopy::evidence).associateBy(EvidenceAsset::id)
            if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Не удалось открыть хранилище фото")
            val written = mutableSetOf<String>()
            var committed = false
            try {
                images { id, bytes ->
                    val asset = assets[id] ?: return@images
                    check(MessageDigest.getInstance("SHA-256").digest(bytes).toHex() == asset.sha256) { "Фотография повреждена" }
                    val target = imageFile(id)
                    check(!target.exists()) { "Фотография уже есть" }
                    written += id
                    FileOutputStream(target).use {
                        it.write(CaseCipher.encrypt(bytes, imageBinding(asset.caseId, id)))
                        it.fd.sync()
                    }
                }
                check(written == assets.keys) { "Не хватает фотографий" }
                db.withTransaction {
                    fresh.forEach { copy ->
                        dao.insert(encodeCase(copy.draft))
                        copy.evidence.forEach { dao.insert(EvidenceRow(it.id, it.caseId, it.importedAtMillis, encodeEvidence(it))) }
                        // The journal is read from the newest entry, so the oldest goes in first.
                        copy.events.asReversed().forEach { dao.insert(EventRow(caseId = copy.draft.id, createdAtMillis = it.createdAtMillis, action = it.action)) }
                        dao.insert(EventRow(caseId = copy.draft.id, createdAtMillis = System.currentTimeMillis(), action = "Дело перенесено из копии"))
                    }
                }
                committed = true
            } finally {
                if (!committed) written.forEach { imageFile(it).delete() }
            }
            fresh.size
        }
    }

    private fun displayName(uri: Uri): String {
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            val column = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (column >= 0 && it.moveToFirst()) it.getString(column) else null
        }
        return name.orEmpty().filterNot(Char::isISOControl).trim().take(255).ifEmpty { "Фото" }
    }

    private suspend fun writeImage(caseId: String, id: String, uri: Uri, temp: File, name: String): EvidenceAsset {
        val declared = resolver.getType(uri)
        val digest = MessageDigest.getInstance("SHA-256")
        val cipher = CaseCipher.encryptor(imageBinding(caseId, id))
        val input = resolver.openInputStream(uri) ?: throw IOException("Не удалось открыть фотографию")
        var count = 0L
        val mime = input.buffered().use { source ->
            val prefix = ByteArray(16)
            var readPrefix = 0
            while (readPrefix < prefix.size) {
                val read = source.read(prefix, readPrefix, prefix.size - readPrefix)
                if (read < 0) break
                readPrefix += read
            }
            val header = prefix.copyOf(readPrefix)
            val actual = EvidenceImages.mime(header)
            EvidenceImages.validateDeclaredMime(declared, actual)
            FileOutputStream(temp).use { output ->
                output.write(cipher.iv)
                output.write(cipher.update(header) ?: byteArrayOf())
                digest.update(header)
                count += header.size
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = source.read(buffer)
                    if (read < 0) break
                    count += read
                    require(count <= EvidenceImages.MAX_BYTES) { "Фотография больше 20 МиБ" }
                    digest.update(buffer, 0, read)
                    cipher.update(buffer, 0, read)?.let(output::write)
                }
                output.write(cipher.doFinal())
                output.fd.sync()
            }
            actual
        }
        return EvidenceAsset(id, caseId, name, mime, count, digest.digest().toHex(), System.currentTimeMillis())
    }

    private fun readOriginal(file: File, asset: EvidenceAsset): ByteArray {
        require(asset.bytes in 1..EvidenceImages.MAX_BYTES.toLong()) { "Недопустимый размер файла" }
        val length = (asset.bytes + 28).toInt()
        val encrypted = ByteArray(length)
        DataInputStream(FileInputStream(file)).use { input ->
            input.readFully(encrypted)
            check(input.read() == -1) { "Фотография повреждена" }
        }
        val original = CaseCipher.decrypt(encrypted, imageBinding(asset.caseId, asset.id))
        check(MessageDigest.getInstance("SHA-256").digest(original).toHex() == asset.sha256) { "Фотография повреждена" }
        return original
    }

    private fun <T> Flow<T>.afterRecovery(): Flow<T> =
        onStart { ensureRecovered() }.flowOn(Dispatchers.IO)

    private suspend fun ensureRecovered() {
        if (!recoveredOnOpen) imageLock.withLock { recoverOnOpen() }
    }

    private suspend fun recoverOnOpen() {
        if (recoveredOnOpen) return
        removeOrphans()
        recoveredOnOpen = true
    }

    private suspend fun removeOrphans() {
        if (!directory.exists()) return
        val referenced = dao.evidenceIds().toHashSet()
        val entries = directory.listFiles() ?: throw IOException("Не удалось прочитать хранилище фото")
        for (file in entries) {
            val id = file.name.substringBeforeLast('.')
            if ((file.extension == "pending" || file.extension == "image" && id !in referenced) && !file.delete()) {
                throw IOException("Не удалось удалить локальный файл фотографии")
            }
        }
    }

    private fun imageFile(id: String): File {
        require(UUID.fromString(id).toString() == id) { "Недопустимый идентификатор фотографии" }
        return File(directory, "$id.image")
    }

    private fun encodeCase(draft: AccidentDraft) = CaseRow(
        draft.id, draft.updatedAtMillis, CaseCipher.encrypt(Json.encodeToString(draft).encodeToByteArray(), "case:${draft.id}"),
    )

    private fun decodeCase(row: CaseRow): AccidentDraft =
        Json.decodeFromString(CaseCipher.decrypt(row.payload, "case:${row.id}").decodeToString())

    private fun encodeEvidence(asset: EvidenceAsset): ByteArray =
        CaseCipher.encrypt(Json.encodeToString(asset).encodeToByteArray(), "asset:${asset.caseId}:${asset.id}")

    private fun decodeEvidence(row: EvidenceRow): EvidenceAsset =
        Json.decodeFromString(CaseCipher.decrypt(row.payload, "asset:${row.caseId}:${row.id}").decodeToString())

    private fun imageBinding(caseId: String, id: String) = "image:$caseId:$id"

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private companion object {
        val imageLock = Mutex()
        val editLock = Mutex()
        // Accept an edit synchronously; its writer outlives the Compose screen and Activity.
        val editScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val edits = MutableStateFlow<Map<String, DraftEdit>>(emptyMap())
        private var instance: CaseDatabase? = null

        @Synchronized
        fun database(context: Context): CaseDatabase = instance ?: Room.databaseBuilder(
            context, CaseDatabase::class.java, File(context.noBackupFilesDir, "cases.db").absolutePath,
        ).addMigrations(CaseDatabase.MIGRATION_1_2).build().also { instance = it }
    }
}

