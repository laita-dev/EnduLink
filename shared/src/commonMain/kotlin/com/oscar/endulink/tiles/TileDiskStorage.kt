package com.oscar.endulink.tiles

interface RandomAccessFileHandle {
    val length: Long
    fun readAt(offset: Long, length: Int): ByteArray?
    fun close()
}

interface StreamingFileWriter {
    fun write(bytes: ByteArray, length: Int = bytes.size)
    fun close()
}

expect object TileDiskStorage {
    fun readBytes(path: String): ByteArray?
    fun writeBytes(path: String, bytes: ByteArray)
    fun fileExists(path: String): Boolean
    fun fileSize(path: String): Long
    fun directorySizeBytes(path: String): Long
    fun deleteDirectory(path: String)
    fun openRandomAccess(path: String): RandomAccessFileHandle?
    fun openStreamingWriter(path: String): StreamingFileWriter?
    fun moveFile(fromPath: String, toPath: String): Boolean
    fun listFileNames(dirPath: String): List<String>
}

