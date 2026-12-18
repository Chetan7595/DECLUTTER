package app.declutter

import java.io.File

/** Writes [bytes] bytes of [fill] to [path] under [root], creating folders, and sets its age. */
fun File.writeFile(path: String, bytes: Int, fill: Byte = 1, ageDays: Long = 0, now: Long = System.currentTimeMillis()): File {
    val file = File(this, path)
    file.parentFile?.mkdirs()
    file.writeBytes(ByteArray(bytes) { fill })
    if (ageDays > 0) file.setLastModified(now - ageDays * 86_400_000L)
    return file
}

const val MB = 1024 * 1024
