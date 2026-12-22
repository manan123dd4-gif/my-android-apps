package app.strictlock.core

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

/** A small text file that is replaced in one step, so a power cut leaves the old or the new copy. */
class TextFile(private val file: File) {
    /** Null when there is no file. An unreadable file comes back as text that will not decode. */
    fun read(): String? = try {
        if (file.exists()) file.readText() else null
    } catch (e: IOException) {
        ""
    }

    fun write(text: String): Boolean = try {
        file.parentFile?.mkdirs()
        val temp = File(file.path + ".new")
        FileOutputStream(temp).use {
            it.write(text.toByteArray())
            it.fd.sync()
        }
        Files.move(temp.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        true
    } catch (e: IOException) {
        false
    }

    fun delete() {
        file.delete()
    }
}

class FileLockStore(private val file: TextFile) : LockStore {
    override fun load(): Loaded<LockRecord> = file.read()?.let(LockCodec::decode) ?: Loaded.Missing
    override fun save(record: LockRecord): Boolean = file.write(LockCodec.encode(record))
    override fun clear() = file.delete()
}
