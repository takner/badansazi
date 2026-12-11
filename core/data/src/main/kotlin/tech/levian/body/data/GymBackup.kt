package tech.levian.body.data

import android.content.Context
import android.database.sqlite.*
import android.net.Uri
import android.provider.DocumentsContract
import android.system.ErrnoException
import android.system.OsConstants
import java.io.*
import java.security.DigestInputStream
import java.time.format.DateTimeParseException
import java.util.zip.ZipException
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tech.levian.body.contract.BackupService
import tech.levian.body.model.*

internal interface BackupFiles {
    fun read(name: String): InputStream
    fun write(name: String): OutputStream
    fun delete(name: String)
}

internal class SafFiles(private val context: Context) : BackupFiles {
    private fun uri(name: String) = Uri.parse(name).takeIf { it.scheme == "content" } ?: throw FileNotFoundException()
    override fun read(name: String) = context.contentResolver.openInputStream(uri(name)) ?: throw FileNotFoundException()
    override fun write(name: String) = context.contentResolver.openOutputStream(uri(name), "rwt") ?: throw FileNotFoundException()
    override fun delete(name: String) { DocumentsContract.deleteDocument(context.contentResolver, uri(name)) }
}

internal class GymBackup(private val context: Context, private val store: GymStore, private val versionCode: Int,
    private val files: BackupFiles, private val replace: suspend (GymDatabase) -> Unit) : BackupService {
    override val reminderDue = store.observe("Workout", "BackupLog") {
        store.dao.closedCount() - (store.dao.backupLog()?.sessionCountAtBackup ?: 0) >= tech.levian.body.engine.EngineConfig.backupSessionInterval
    }

    private var inspected: Pair<String, String>? = null
    private val work get() = stagingDirectory(context)
    companion object {
        private val lock = Mutex()
        private fun stagingDirectory(context: Context) = File(context.cacheDir, "manual-backup")

        /** A killed inspect/export may have left plaintext photo staging in the private cache. */
        suspend fun clearAbandonedStaging(context: Context) = lock.withLock {
            val directory = stagingDirectory(context)
            if (directory.exists() && !directory.deleteRecursively()) throw IOException("Cannot clear staging")
        }
    }

    private suspend fun <T> operation(password: CharArray, failed: (BackupFailure) -> T, run: suspend (File) -> T): T =
        withContext(Dispatchers.IO) {
            lock.withLock {
                try {
                    if (password.isEmpty()) throw InvalidBackup(BackupFailure.EMPTY_PASSWORD)
                    if (work.exists() && !work.deleteRecursively()) throw IOException("Cannot clear staging")
                    java.nio.file.Files.createDirectories(work.toPath())
                    run(File(work, "package.zip"))
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    failed(failure(error))
                } finally { work.deleteRecursively() }
            }
        }

    override suspend fun export(target: String, password: CharArray, includePhotos: Boolean): BackupResult =
        operation(password, BackupResult::Failed) { zip ->
            // ACTION_CREATE_DOCUMENT returns a new file. Remove it on snapshot, write or close failure.
            try {
                val created = store.clock.instant()
                val (info, baseline) = store.transaction {
                    val count = store.dao.closedCount()
                    BackupArchive(store.db.openHelper.readableDatabase).write(zip, created, versionCode, includePhotos, count) to count
                }
                files.write(target).use { out -> BackupCrypto.encrypt(zip, out, password) }
                store.transaction { store.dao.put(BackupLog(createdAt = created.toString(), includedPhotos = includePhotos,
                    sessionCountAtBackup = baseline)) }
                BackupResult.Exported(info)
            } catch (error: Exception) {
                try { files.delete(target) } catch (_: Exception) { /* The provider may have gone away. */ }
                throw error
            }
        }

    override suspend fun inspect(source: String, password: CharArray): InspectResult =
        operation(password, InspectResult::Failed) { zip ->
            inspected = null
            validated(source, password, zip) { _, info, fingerprint ->
                inspected = source to fingerprint
                InspectResult.Valid(info)
            }
        }

    /** Invocation is the UI's explicit confirmation of its last preview. Bind it to the exact bytes. */
    override suspend fun restore(source: String, password: CharArray): RestoreResult =
        operation(password, RestoreResult::Failed) { zip ->
            validated(source, password, zip) { staged, info, fingerprint ->
                if (inspected != (source to fingerprint)) throw InvalidBackup(BackupFailure.PREVIEW_REQUIRED)
                replace(staged)
                inspected = null
                RestoreResult.Restored(info)
            }
        }

    private suspend fun <T> validated(source: String, password: CharArray, zip: File,
        use: suspend (GymDatabase, BackupInfo, String) -> T): T {
        val digest = sha256()
        files.read(source).use { BackupCrypto.decrypt(DigestInputStream(it, digest), zip, password) }
        val staged = GymDatabase.open(context, File(work, "validation.db").absolutePath)
        try {
            val staging = GymStore(staged, store.data, store.clock)
            val info = staging.transaction {
                val read = BackupArchive(staged.openHelper.writableDatabase).read(zip)
                staging.validateBackup()
                read
            }
            return use(staged, info, digest.digest().hex())
        } finally { staged.close() }
    }

    private fun failure(error: Exception): BackupFailure {
        if (error is InvalidBackup) return error.failure
        val causes = generateSequence<Throwable>(error) { it.cause }
        if (causes.any { it is SQLiteFullException || (it is ErrnoException && it.errno == OsConstants.ENOSPC) ||
                it.message?.contains("ENOSPC") == true || it.message?.contains("No space left on device") == true })
            return BackupFailure.NO_SPACE
        return when (error) {
            is EOFException, is ZipException, is IllegalArgumentException, is IllegalStateException,
            is SQLiteConstraintException, is DateTimeParseException, is NoSuchElementException,
            is android.util.MalformedJsonException -> BackupFailure.CORRUPT
            is IOException, is SecurityException, is SQLiteException -> BackupFailure.FILE_UNAVAILABLE
            else -> BackupFailure.UNAVAILABLE
        }
    }
}
