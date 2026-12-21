package com.oscar.endulink.tiles

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile

actual object TileDiskStorage {
    actual fun readBytes(path: String): ByteArray? {
        val file = File(path)
        return if (file.exists() && file.isFile) {
            try {
                file.readBytes()
            } catch (_: Exception) {
                null
            }
        } else {
            null
        }
    }

    actual fun writeBytes(path: String, bytes: ByteArray) {
        try {
            val file = File(path)
            file.parentFile?.mkdirs()
            file.writeBytes(bytes)
        } catch (_: Exception) {}
    }

    actual fun fileExists(path: String): Boolean {
        val file = File(path)
        return file.exists() && file.isFile
    }

    actual fun fileSize(path: String): Long {
        val file = File(path)
        return if (file.exists()) file.length() else 0L
    }

    actual fun directorySizeBytes(path: String): Long {
        return try {
            val root = File(path)
            if (!root.exists()) return 0L
            root.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        } catch (_: Exception) {
            0L
        }
    }

    actual fun deleteDirectory(path: String) {
        try {
            val dir = File(path)
            dir.deleteRecursively()
        } catch (_: Exception) {}
    }

    actual fun openRandomAccess(path: String): RandomAccessFileHandle? {
        val file = File(path)
        if (!file.exists() || !file.isFile) return null
        return try {
            val raf = RandomAccessFile(file, "r")
            val lock = Any()
            object : RandomAccessFileHandle {
                override val length: Long = raf.length()
                override fun readAt(offset: Long, length: Int): ByteArray? {
                    if (offset < 0L || length < 0 || offset + length > this.length) return null
                    if (length == 0) return ByteArray(0)
                    return synchronized(lock) {
                        try {
                            val buf = ByteArray(length)
                            raf.seek(offset)
                            raf.readFully(buf)
                            buf
                        } catch (_: Exception) {
                            null
                        }
                    }
                }
                override fun close() {
                    synchronized(lock) {
                        try {
                            raf.close()
                        } catch (_: Exception) {}
                    }
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    actual fun openStreamingWriter(path: String): StreamingFileWriter? {
        return try {
            val file = File(path)
            file.parentFile?.mkdirs()
            val out = BufferedOutputStream(FileOutputStream(file, false), 64 * 1024)
            object : StreamingFileWriter {
                override fun write(bytes: ByteArray, length: Int) {
                    if (length > 0) {
                        out.write(bytes, 0, length)
                    }
                }
                override fun close() {
                    try {
                        out.flush()
                    } catch (_: Exception) {}
                    try {
                        out.close()
                    } catch (_: Exception) {}
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    actual fun moveFile(fromPath: String, toPath: String): Boolean {
        return try {
            val src = File(fromPath)
            val dst = File(toPath)
            if (!src.exists()) return false
            dst.parentFile?.mkdirs()
            if (dst.exists()) dst.delete()
            if (src.renameTo(dst)) return true
            src.copyTo(dst, overwrite = true)
            src.delete()
            true
        } catch (_: Exception) {
            false
        }
    }

    actual fun listFileNames(dirPath: String): List<String> {
        return try {
            val dir = File(dirPath)
            if (!dir.exists() || !dir.isDirectory) return emptyList()
            dir.list()?.toList().orEmpty()
        } catch (_: Exception) {
            emptyList()
        }
    }
}

