package com.flowstate.app

import android.content.ContentResolver
import android.content.res.AssetManager
import android.net.Uri
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException

/**
 * Model assets are copied out of the APK once so llama.cpp can memory-map them.
 * Keeps the selected GGUF model in FlowState's private app storage.
 * The previous model remains recoverable until llama.cpp confirms the new one loads.
 */
class ModelStorage(private val filesDir: File, private val resolver: ContentResolver) {
    data class ImportResult(val file: File, val bytes: Long)

    private val modelDirectory = File(filesDir, "models")
    private val modelFile = File(modelDirectory, "gemma-model.gguf")
    private val previousFile = File(modelDirectory, "gemma-model.gguf.previous")
    private val sourceMarker = File(modelDirectory, "gemma-model.source")

    fun currentModel(): File? = modelFile.takeIf(::isGgufFile)

    /**
     * Migrates pre-bundled installs to the APK's verified model exactly once.
     * A model explicitly imported and tested by the user is preserved on later launches.
     */
    @Synchronized
    @Throws(IOException::class)
    fun installBundledModel(assets: AssetManager): File {
        val current = currentModel()
        val source = sourceMarker.takeIf { it.isFile }?.readText()?.trim().orEmpty()
        if (current != null && (source == BUNDLED_MODEL_VERSION || source == USER_IMPORTED_MARKER)) {
            return current
        }
        if (!modelDirectory.exists() && !modelDirectory.mkdirs()) {
            throw IOException("Could not create private model storage.")
        }

        val tempFile = File(modelDirectory, "gemma-model.gguf.bundled")
        val legacyFile = File(modelDirectory, "gemma-model.gguf.pre-bundle")
        try {
            assets.open(BUNDLED_MODEL_ASSET).use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(1024 * 1024)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_MODEL_BYTES) {
                            throw IOException("The bundled model exceeds the 4 GB safety limit.")
                        }
                        output.write(buffer, 0, count)
                    }
                    output.fd.sync()
                }
            }

            if (!isGgufFile(tempFile)) {
                throw IOException("The bundled AI model is incomplete or is not a valid GGUF file.")
            }

            if (legacyFile.exists() && !legacyFile.delete()) {
                throw IOException("Could not clear the previous model migration file.")
            }
            val hadCurrent = modelFile.exists()
            if (hadCurrent && !modelFile.renameTo(legacyFile)) {
                throw IOException("Could not safely stage the older local model.")
            }
            if (!tempFile.renameTo(modelFile)) {
                if (hadCurrent) legacyFile.renameTo(modelFile)
                throw IOException("Could not finish installing the bundled AI model.")
            }

            runCatching { legacyFile.delete() }
            writeSourceMarker(BUNDLED_MODEL_VERSION)
            return modelFile
        } finally {
            if (tempFile.exists()) tempFile.delete()
        }
    }

    @Synchronized
    @Throws(IOException::class)
    private fun writeSourceMarker(value: String) {
        val temp = File(modelDirectory, "gemma-model.source.tmp")
        FileOutputStream(temp).use { output ->
            output.write(value.toByteArray(Charsets.UTF_8))
            output.fd.sync()
        }
        if (sourceMarker.exists() && !sourceMarker.delete()) {
            temp.delete()
            throw IOException("Could not update the model source marker.")
        }
        if (!temp.renameTo(sourceMarker)) {
            temp.delete()
            throw IOException("Could not finish updating the model source marker.")
        }
    }

    private fun isGgufFile(file: File): Boolean {
        if (!file.isFile || file.length() < 4L) return false
        return runCatching {
            FileInputStream(file).use { input ->
                val magic = ByteArray(4)
                input.read(magic) == 4 &&
                    magic[0] == 'G'.code.toByte() &&
                    magic[1] == 'G'.code.toByte() &&
                    magic[2] == 'U'.code.toByte() &&
                    magic[3] == 'F'.code.toByte()
            }
        }.getOrDefault(false)
    }

    /**
     * If a previous model activation crashed the process before committing or
     * rolling back, restore the previous known-good model on startup so the
     * app neither crash-loops nor stays locked out of future imports.
     */
    @Synchronized
    fun recoverPendingImport() {
        if (!previousFile.exists()) return
        if (isGgufFile(previousFile)) {
            if (modelFile.exists()) modelFile.delete()
            if (!previousFile.renameTo(modelFile)) {
                previousFile.delete()
            }
        } else {
            previousFile.delete()
        }
    }

    @Synchronized
    @Throws(IOException::class)
    fun importGguf(uri: Uri): ImportResult {
        if (!modelDirectory.exists() && !modelDirectory.mkdirs()) {
            throw IOException("Could not create private model storage.")
        }
        if (previousFile.exists()) {
            recoverPendingImport()
        }

        val tempFile = File(modelDirectory, "gemma-model.gguf.importing")
        try {
            val input = resolver.openInputStream(uri)
                ?: throw IOException("Android could not open the selected file.")

            input.use { source ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(1024 * 1024)
                    var total = 0L
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_MODEL_BYTES) {
                            throw IOException("The selected file is larger than the 4 GB import limit.")
                        }
                        output.write(buffer, 0, count)
                    }
                    output.fd.sync()
                }
            }

            if (tempFile.length() < 4L) {
                throw IOException("The selected file is too small to be a GGUF model.")
            }

            FileInputStream(tempFile).use { input ->
                val magic = ByteArray(4)
                if (input.read(magic) != 4 ||
                    magic[0] != 'G'.code.toByte() ||
                    magic[1] != 'G'.code.toByte() ||
                    magic[2] != 'U'.code.toByte() ||
                    magic[3] != 'F'.code.toByte()
                ) {
                    throw IOException("This file is not a GGUF model. Choose the .gguf file from PocketPal.")
                }
            }

            val hadPrevious = modelFile.exists()
            if (hadPrevious && !modelFile.renameTo(previousFile)) {
                throw IOException("Could not safely stage the previous model.")
            }
            if (!tempFile.renameTo(modelFile)) {
                if (hadPrevious) previousFile.renameTo(modelFile)
                throw IOException("Could not finish saving the model.")
            }
            return ImportResult(modelFile, modelFile.length())
        } finally {
            if (tempFile.exists()) tempFile.delete()
        }
    }

    /** Call only after llama.cpp successfully loads the newly imported model. */
    @Synchronized
    fun commitImportedModel() {
        if (previousFile.exists()) previousFile.delete()
        runCatching { writeSourceMarker(USER_IMPORTED_MARKER) }
    }

    /** Restore the last known model if native loading rejects the replacement. */
    @Synchronized
    fun rollbackImportedModel(): Boolean {
        if (modelFile.exists()) modelFile.delete()
        return if (previousFile.exists()) previousFile.renameTo(modelFile) else false
    }

    companion object {
        private const val BUNDLED_MODEL_ASSET = "gemma-3-it-1B-Q4_K_M.gguf"
        private const val BUNDLED_MODEL_VERSION = "gemma3-1b-it-q4km-bundled-v1"
        private const val USER_IMPORTED_MARKER = "user-imported-and-tested"
        private const val MAX_MODEL_BYTES = 4L * 1024L * 1024L * 1024L
    }
}
