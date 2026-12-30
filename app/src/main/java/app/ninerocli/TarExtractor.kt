package app.ninerocli

import org.tukaani.xz.XZInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.util.zip.GZIPInputStream

object TarExtractor {

    fun extractGzip(archive: File, destination: File, onProgress: (String) -> Unit = {}) {
        FileInputStream(archive).use { input ->
            extract(GZIPInputStream(BufferedInputStream(input)), destination, null, onProgress)
        }
    }

    fun extractXz(archive: File, destination: File, onProgress: (String) -> Unit = {}) {
        FileInputStream(archive).use { input ->
            extract(XZInputStream(BufferedInputStream(input)), destination, null, onProgress)
        }
    }

    fun extractDebData(deb: File, destination: File, mapping: Map<String, String>) {
        FileInputStream(deb).use { input ->
            val header = ByteArray(8)
            readFully(input, header)
            require(String(header, Charsets.US_ASCII).startsWith("!<arch>")) { "Berkas .deb tidak valid: ${deb.name}" }
            while (true) {
                val entryHeader = ByteArray(60)
                val read = readUpTo(input, entryHeader)
                if (read < 60) break
                val name = String(entryHeader, 0, 16, Charsets.US_ASCII).trim().trimEnd('/')
                val size = String(entryHeader, 48, 10, Charsets.US_ASCII).trim().toLongOrNull() ?: 0L
                if (name.startsWith("data.tar")) {
                    val limited = LimitedInputStream(input, size)
                    val stream: InputStream = when {
                        name.endsWith(".xz") -> XZInputStream(BufferedInputStream(limited))
                        name.endsWith(".gz") -> GZIPInputStream(BufferedInputStream(limited))
                        else -> BufferedInputStream(limited)
                    }
                    extract(stream, destination, mapping) {}
                    return
                }
                skipFully(input, size + (size % 2))
            }
            throw IllegalStateException("data.tar tidak ditemukan di ${deb.name}")
        }
    }

    private fun extract(
        input: InputStream,
        destination: File,
        mapping: Map<String, String>?,
        onProgress: (String) -> Unit
    ) {
        destination.mkdirs()
        val destinationPath = destination.canonicalPath
        val hardLinks = mutableListOf<Pair<File, String>>()
        var longName: String? = null
        var longLink: String? = null
        var count = 0
        val header = ByteArray(512)
        while (true) {
            val read = readUpTo(input, header)
            if (read < 512) break
            if (header.all { it == 0.toByte() }) break
            val name = longName ?: tarString(header, 0, 100)
            val prefix = tarString(header, 345, 155)
            val fullName = if (longName == null && prefix.isNotEmpty()) "$prefix/$name" else name
            val mode = tarOctal(header, 100, 8)
            val size = tarOctal(header, 124, 12)
            val type = header[156].toInt().toChar()
            val linkName = longLink ?: tarString(header, 157, 100)
            longName = null
            longLink = null
            when (type) {
                'L' -> {
                    longName = readText(input, size)
                    skipPadding(input, size)
                    continue
                }
                'K' -> {
                    longLink = readText(input, size)
                    skipPadding(input, size)
                    continue
                }
                'x', 'g' -> {
                    val pax = readText(input, size)
                    skipPadding(input, size)
                    parsePax(pax, "path")?.let { longName = it }
                    parsePax(pax, "linkpath")?.let { longLink = it }
                    continue
                }
            }
            val normalized = fullName.trimStart('.', '/').trimEnd('/')
            if (normalized.isEmpty()) {
                skipFully(input, padded(size))
                continue
            }
            val targetRelative = if (mapping == null) normalized else mapping[normalized]
            if (targetRelative == null) {
                skipFully(input, padded(size))
                continue
            }
            val target = File(destination, targetRelative)
            if (!target.canonicalPath.startsWith(destinationPath)) {
                skipFully(input, padded(size))
                continue
            }
            when (type) {
                '5' -> {
                    target.mkdirs()
                    skipFully(input, padded(size))
                }
                '2' -> {
                    target.parentFile?.mkdirs()
                    if (target.exists() || Files.isSymbolicLink(target.toPath())) target.delete()
                    try {
                        Files.createSymbolicLink(target.toPath(), File(linkName).toPath())
                    } catch (_: Exception) {
                    }
                    skipFully(input, padded(size))
                }
                '1' -> {
                    target.parentFile?.mkdirs()
                    hardLinks.add(target to linkName.trimStart('.', '/'))
                    skipFully(input, padded(size))
                }
                '3', '4', '6', '7' -> skipFully(input, padded(size))
                else -> {
                    target.parentFile?.mkdirs()
                    if (Files.isSymbolicLink(target.toPath())) target.delete()
                    target.outputStream().use { output -> copyLimited(input, output, size) }
                    skipPadding(input, size)
                    if (mode and 0b001001001L != 0L) target.setExecutable(true, false)
                    if (mode and 0b010010010L != 0L) target.setWritable(true, false)
                    target.setReadable(true, false)
                }
            }
            count++
            if (count % 500 == 0) onProgress("Mengekstrak $count berkas")
        }
        hardLinks.forEach { (target, link) ->
            val source = File(destination, link)
            try {
                if (target.exists() || Files.isSymbolicLink(target.toPath())) target.delete()
                if (source.exists()) {
                    try {
                        Files.createLink(target.toPath(), source.toPath())
                    } catch (_: Exception) {
                        source.copyTo(target, overwrite = true)
                        if (source.canExecute()) target.setExecutable(true, false)
                    }
                }
            } catch (_: Exception) {
            }
        }
        onProgress("Ekstrak selesai: $count berkas")
    }

    private fun parsePax(text: String, key: String): String? {
        var index = 0
        while (index < text.length) {
            val space = text.indexOf(' ', index)
            if (space < 0) return null
            val length = text.substring(index, space).toIntOrNull() ?: return null
            if (length <= 0 || index + length > text.length) return null
            val record = text.substring(space + 1, index + length).trimEnd('\n')
            val equals = record.indexOf('=')
            if (equals > 0 && record.substring(0, equals) == key) {
                return record.substring(equals + 1)
            }
            index += length
        }
        return null
    }

    private fun tarString(header: ByteArray, offset: Int, length: Int): String {
        var end = offset
        while (end < offset + length && header[end] != 0.toByte()) end++
        return String(header, offset, end - offset, Charsets.UTF_8).trim()
    }

    private fun tarOctal(header: ByteArray, offset: Int, length: Int): Long {
        if (header[offset].toInt() and 0x80 != 0) {
            var value = (header[offset].toInt() and 0x7F).toLong()
            for (i in offset + 1 until offset + length) {
                value = (value shl 8) or (header[i].toInt() and 0xFF).toLong()
            }
            return value
        }
        val text = tarString(header, offset, length).trim()
        return if (text.isEmpty()) 0L else text.toLongOrNull(8) ?: 0L
    }

    private fun padded(size: Long): Long {
        val remainder = size % 512
        return if (remainder == 0L) size else size + (512 - remainder)
    }

    private fun skipPadding(input: InputStream, size: Long) {
        skipFully(input, padded(size) - size)
    }

    private fun readText(input: InputStream, size: Long): String {
        val bytes = ByteArray(size.toInt())
        readFully(input, bytes)
        return String(bytes, Charsets.UTF_8).trimEnd('\u0000', '\n')
    }

    private fun copyLimited(input: InputStream, output: OutputStream, size: Long) {
        var remaining = size
        val buffer = ByteArray(64 * 1024)
        while (remaining > 0) {
            val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
            if (read < 0) break
            output.write(buffer, 0, read)
            remaining -= read
        }
    }

    private fun readFully(input: InputStream, bytes: ByteArray) {
        var offset = 0
        while (offset < bytes.size) {
            val read = input.read(bytes, offset, bytes.size - offset)
            if (read < 0) break
            offset += read
        }
    }

    private fun readUpTo(input: InputStream, bytes: ByteArray): Int {
        var offset = 0
        while (offset < bytes.size) {
            val read = input.read(bytes, offset, bytes.size - offset)
            if (read < 0) break
            offset += read
        }
        return offset
    }

    private fun skipFully(input: InputStream, count: Long) {
        var remaining = count
        val buffer = ByteArray(8192)
        while (remaining > 0) {
            val skipped = input.skip(remaining)
            if (skipped > 0) {
                remaining -= skipped
            } else {
                val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                if (read < 0) break
                remaining -= read
            }
        }
    }

    private class LimitedInputStream(
        private val input: InputStream,
        private var remaining: Long
    ) : InputStream() {
        override fun read(): Int {
            if (remaining <= 0) return -1
            val value = input.read()
            if (value >= 0) remaining--
            return value
        }

        override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
            if (remaining <= 0) return -1
            val read = input.read(bytes, offset, minOf(length.toLong(), remaining).toInt())
            if (read > 0) remaining -= read
            return read
        }
    }
}
