package com.oscar.endulink.tiles

import com.oscar.endulink.platform.SynchronizedLock
import com.oscar.endulink.platform.withLock
import kotlinx.cinterop.*
import platform.Foundation.*

@OptIn(ExperimentalForeignApi::class)
actual object TileDiskStorage {
    actual fun readBytes(path: String): ByteArray? {
        val nsData = NSData.dataWithContentsOfFile(path) ?: return null
        val length = nsData.length.toInt()
        val result = ByteArray(length)
        if (length > 0) {
            result.usePinned { pinned ->
                platform.posix.memcpy(pinned.addressOf(0), nsData.bytes, nsData.length)
            }
        }
        return result
    }

    actual fun writeBytes(path: String, bytes: ByteArray) {
        val lastSlash = path.lastIndexOf('/')
        if (lastSlash > 0) {
            val parentDir = path.substring(0, lastSlash)
            NSFileManager.defaultManager.createDirectoryAtPath(parentDir, withIntermediateDirectories = true, attributes = null, error = null)
        }
        if (bytes.isNotEmpty()) {
            bytes.usePinned { pinned ->
                val nsData = NSData.dataWithBytes(pinned.addressOf(0), bytes.size.toULong())
                nsData.writeToFile(path, atomically = true)
            }
        } else {
            NSData().writeToFile(path, atomically = true)
        }
    }

    actual fun fileExists(path: String): Boolean {
        return NSFileManager.defaultManager.fileExistsAtPath(path)
    }

    actual fun fileSize(path: String): Long {
        val attrs = NSFileManager.defaultManager.attributesOfItemAtPath(path, null) ?: return 0L
        val sizeNum = attrs[NSFileSize] as? NSNumber ?: return 0L
        return sizeNum.longLongValue
    }

    actual fun directorySizeBytes(path: String): Long {
        val fm = NSFileManager.defaultManager
        if (!fm.fileExistsAtPath(path)) return 0L
        val enumerator = fm.enumeratorAtPath(path) ?: return fileSize(path)
        var total = 0L
        while (true) {
            val rel = enumerator.nextObject() as? String ?: break
            val full = "$path/$rel"
            val attrs = fm.attributesOfItemAtPath(full, null) ?: continue
            if (attrs[NSFileType] == NSFileTypeRegular) {
                total += (attrs[NSFileSize] as? NSNumber)?.longLongValue ?: 0L
            }
        }
        return total
    }

    actual fun deleteDirectory(path: String) {
        NSFileManager.defaultManager.removeItemAtPath(path, error = null)
    }

    actual fun openRandomAccess(path: String): RandomAccessFileHandle? {
        if (!fileExists(path)) return null
        val totalLen = fileSize(path)
        val handle = NSFileHandle.fileHandleForReadingAtPath(path) ?: return null
        val lock = SynchronizedLock()
        return object : RandomAccessFileHandle {
            override val length: Long = totalLen
            override fun readAt(offset: Long, length: Int): ByteArray? {
                if (offset < 0L || length < 0 || offset + length > totalLen) return null
                if (length == 0) return ByteArray(0)
                return lock.withLock {
                    try {
                        handle.seekToFileOffset(offset.toULong())
                        val nsData = handle.readDataOfLength(length.toULong())
                        val readLen = nsData.length.toInt()
                        if (readLen < length) return@withLock null
                        val out = ByteArray(readLen)
                        if (readLen > 0) {
                            out.usePinned { pinned ->
                                platform.posix.memcpy(pinned.addressOf(0), nsData.bytes, nsData.length)
                            }
                        }
                        out
                    } catch (_: Exception) {
                        null
                    }
                }
            }
            override fun close() {
                lock.withLock {
                    try {
                        handle.closeFile()
                    } catch (_: Exception) {}
                }
            }
        }
    }

    actual fun openStreamingWriter(path: String): StreamingFileWriter? {
        val fm = NSFileManager.defaultManager
        val lastSlash = path.lastIndexOf('/')
        if (lastSlash > 0) {
            val parentDir = path.substring(0, lastSlash)
            fm.createDirectoryAtPath(parentDir, withIntermediateDirectories = true, attributes = null, error = null)
        }
        if (!fm.createFileAtPath(path, contents = null, attributes = null)) {
            return null
        }
        val handle = NSFileHandle.fileHandleForWritingAtPath(path) ?: return null
        return object : StreamingFileWriter {
            override fun write(bytes: ByteArray, length: Int) {
                if (length <= 0) return
                bytes.usePinned { pinned ->
                    val nsData = NSData.dataWithBytesNoCopy(
                        bytes = pinned.addressOf(0),
                        length = length.toULong(),
                        freeWhenDone = false
                    )
                    handle.writeData(nsData)
                }
            }
            override fun close() {
                try {
                    handle.closeFile()
                } catch (_: Exception) {}
            }
        }
    }

    actual fun moveFile(fromPath: String, toPath: String): Boolean {
        val fm = NSFileManager.defaultManager
        if (!fm.fileExistsAtPath(fromPath)) return false
        val lastSlash = toPath.lastIndexOf('/')
        if (lastSlash > 0) {
            val parentDir = toPath.substring(0, lastSlash)
            fm.createDirectoryAtPath(parentDir, withIntermediateDirectories = true, attributes = null, error = null)
        }
        if (fm.fileExistsAtPath(toPath)) {
            fm.removeItemAtPath(toPath, error = null)
        }
        return fm.moveItemAtPath(fromPath, toPath = toPath, error = null)
    }

    actual fun listFileNames(dirPath: String): List<String> {
        val fm = NSFileManager.defaultManager
        if (!fm.fileExistsAtPath(dirPath)) return emptyList()
        val items = fm.contentsOfDirectoryAtPath(dirPath, error = null) ?: return emptyList()
        return items.mapNotNull { it as? String }
    }
}

