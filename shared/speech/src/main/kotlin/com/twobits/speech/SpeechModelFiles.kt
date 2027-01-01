package com.twobits.speech

import com.twobits.core.localmodels.SpeechModel
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.File
import java.io.IOException

/**
 * Where a speech model lives on the phone and how its sherpa-onnx archive is unpacked. Shared by
 * Scrybe's model manager and [SpeechModelInstaller], so both apps install the same way.
 */
object SpeechModelFiles {
    /** The model's folder under [modelsDir] when it is fully installed, else null. */
    fun dir(
        modelsDir: File,
        model: SpeechModel,
    ): File? = File(modelsDir, model.dirName).takeIf { it.isDirectory }

    /**
     * Unpacks [archiveFile] into [modelsDir]/[SpeechModel.dirName]. It is extracted to a temporary
     * sibling folder and only moved into place with a rename once it is complete, so the model's
     * folder never exists half-written: an out-of-memory error or a killed process during a
     * multi-gigabyte unpack would otherwise leave a folder that looks installed. The archive is
     * deleted either way, since it is only scratch once unpacking was tried.
     */
    fun install(
        modelsDir: File,
        model: SpeechModel,
        archiveFile: File,
    ) {
        val tempDir = File(modelsDir, ".tmp-${model.dirName}")
        try {
            tempDir.deleteRecursively()
            extractTarBz2(archiveFile, tempDir)
            val extractedDir = File(tempDir, model.dirName)
            if (!extractedDir.isDirectory) {
                throw IOException("Archive ${model.archiveName} didn't produce the expected ${model.dirName} directory")
            }
            val finalDir = File(modelsDir, model.dirName)
            finalDir.deleteRecursively()
            if (!extractedDir.renameTo(finalDir)) {
                throw IOException("Couldn't finalize the speech model install (rename failed)")
            }
        } finally {
            tempDir.deleteRecursively()
            archiveFile.delete()
        }
    }

    /** Removes the model's folder and anything a failed install left behind. */
    fun delete(
        modelsDir: File,
        model: SpeechModel,
    ) {
        File(modelsDir, model.dirName).deleteRecursively()
        File(modelsDir, ".tmp-${model.dirName}").deleteRecursively()
        File(modelsDir, model.archiveName).delete()
    }

    fun extractTarBz2(
        archive: File,
        destDir: File,
    ) {
        val root = destDir.canonicalFile
        BZip2CompressorInputStream(archive.inputStream().buffered()).use { bz2 ->
            TarArchiveInputStream(bz2).use { tar ->
                var entry = tar.nextEntry
                while (entry != null) {
                    val outFile = safeEntryFile(root, entry)
                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        outFile.parentFile?.mkdirs()
                        outFile.outputStream().use { tar.copyTo(it) }
                    }
                    entry = tar.nextEntry
                }
            }
        }
    }

    /**
     * Resolves where an archive entry may be written, refusing anything that would land outside
     * [root] (a "../" or absolute name) and any entry that isn't a plain file or folder. The
     * sherpa-onnx archives hold only files and folders, so a link or device entry means the
     * archive isn't one of them. A user-imported file or a tampered download could otherwise
     * write anywhere the app can.
     */
    fun safeEntryFile(
        root: File,
        entry: TarArchiveEntry,
    ): File {
        val special = entry.isSymbolicLink || entry.isLink || entry.isCharacterDevice || entry.isBlockDevice || entry.isFIFO
        if (special) throw IOException("Archive entry ${entry.name} isn't a plain file or folder")
        val outFile = File(root, entry.name).canonicalFile
        if ((outFile == root && !entry.isDirectory) || !outFile.toPath().startsWith(root.toPath())) {
            throw IOException("Archive entry ${entry.name} points outside the model folder")
        }
        return outFile
    }
}
