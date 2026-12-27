package com.movtery.zalithlauncher.game.version.saves

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.Files
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Compressed snapshots live outside saves, scoped to the actual game directory.
 * All operations are serialized, and a world's session.lock is held while reading or replacing it.
 * Failed writes never replace a snapshot or remove a live world. A restore first validates
 * its staging directory, snapshots the current world, then swaps directories on the same volume.
 */
class WorldBackups(
    private val savesDir: File,
    private val ensureGameStopped: () -> Unit = {},
    private val move: (File, File) -> Boolean = { from, to -> from.renameTo(to) }
) {
    private val root = File(savesDir.parentFile, ".astra-world-backups")

    fun backupAll(checkCancelled: () -> Unit = {}): Unit = synchronized(monitor) {
        ensureGameStopped()
        // Recover swaps interrupted by process death, even if the live world is currently missing.
        root.listFiles()?.filter { it.isDirectory }?.forEach { recover(File(savesDir, it.name)) }
        if (!savesDir.exists()) return@synchronized
        val worlds = savesDir.listFiles() ?: throw IOException("Cannot read $savesDir")
        worlds.filter { it.isDirectory && File(it, "level.dat").isFile }.forEach {
            checkCancelled()
            withWorldLock(it) { backup(it, checkCancelled) }
        }
    }

    fun archives(world: File): List<File> = synchronized(monitor) {
        validateWorld(world)
        archiveDir(world).listFiles()?.filter { it.isFile && it.name.endsWith(".zip") }
            ?.sortedByDescending { it.name } ?: emptyList()
    }

    fun restore(world: File, archive: File): Unit = synchronized(monitor) {
        ensureGameStopped()
        validateWorld(world)
        recover(world)
        require(archive.canonicalFile.parentFile == archiveDir(world).canonicalFile &&
            archive.isFile && archive.name.endsWith(".zip")) { "Unknown backup" }
        withWorldLock(world) {
            val stage = File(archiveDir(world), "restore-staged")
            val previous = File(archiveDir(world), "restore-previous")
            if (stage.exists() && !stage.deleteRecursively()) throw IOException("Cannot clear $stage")
            try {
                // Validate and extract before changing the current world or rotating archives.
                unpack(archive, stage)
                backup(world) {}
                if (!move(world, previous)) throw IOException("Cannot preserve current world at $previous")
                if (!move(stage, world)) {
                    if (!move(previous, world)) {
                        throw IOException("Restore stopped. Current world is safe at $previous")
                    }
                    throw IOException("Cannot install backup; current world was restored")
                }
                // A checked ZIP of the previous world also remains in the archive list.
                previous.deleteRecursively()
            } finally {
                stage.deleteRecursively()
            }
        }
    }

    private fun backup(world: File, checkCancelled: () -> Unit): File {
        validateWorld(world)
        recover(world)
        val dir = archiveDir(world)
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Cannot create $dir")
        val pending = File(dir, "${UUID.randomUUID()}.partial")
        // Keep ordering deterministic even for rapid restores or a backwards device clock.
        val lastTime = archives(world).firstOrNull()?.name?.substringBefore('-')?.toLongOrNull() ?: 0L
        val timestamp = maxOf(System.currentTimeMillis(), lastTime + 1)
        val archive = File(dir, "${timestamp.toString().padStart(19, '0')}-${UUID.randomUUID()}.zip")
        try {
            ZipOutputStream(pending.outputStream().buffered()).use { zip ->
                // Fast compression avoids spending battery on marginal size reductions.
                zip.setLevel(1)
                fun add(file: File) {
                    checkCancelled()
                    if (Files.isSymbolicLink(file.toPath())) throw IOException("Symbolic link: $file")
                    val name = file.relativeTo(world).invariantSeparatorsPath
                    if (name == "session.lock") return
                    if (file.isDirectory) {
                        if (name.isNotEmpty()) {
                            zip.putNextEntry(ZipEntry("$name/"))
                            zip.closeEntry()
                        }
                        (file.listFiles() ?: throw IOException("Cannot read $file")).forEach(::add)
                    } else {
                        zip.putNextEntry(ZipEntry(name))
                        file.inputStream().buffered().use { input ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                checkCancelled()
                                val count = input.read(buffer)
                                if (count < 0) break
                                zip.write(buffer, 0, count)
                            }
                        }
                        zip.closeEntry()
                    }
                }
                add(world)
            }
            RandomAccessFile(pending, "rw").use { it.fd.sync() }
            verify(pending, checkCancelled)
            checkCancelled()
            if (!move(pending, archive)) throw IOException("Cannot publish $archive")
            // Old good archives survive any failure before publication.
            archives(world).drop(3).forEach {
                if (!it.delete()) throw IOException("Cannot rotate $it")
            }
            return archive
        } finally {
            pending.delete()
        }
    }

    private fun verify(archive: File, checkCancelled: () -> Unit = {}) {
        ZipFile(archive).use { zip ->
            if (zip.getEntry("level.dat") == null) throw IOException("Missing level.dat")
            val names = hashSetOf<String>()
            zip.entries().asSequence().forEach { entry ->
                checkCancelled()
                if (!names.add(entry.name)) throw IOException("Duplicate ZIP entry")
                if (!entry.isDirectory) {
                    val crc = CRC32()
                    var size = 0L
                    zip.getInputStream(entry).use { input ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            checkCancelled()
                            val count = input.read(buffer)
                            if (count < 0) break
                            crc.update(buffer, 0, count)
                            size += count
                        }
                    }
                    if (size != entry.size || crc.value != entry.crc) throw IOException("Damaged ZIP entry")
                }
            }
        }
    }

    private fun unpack(archive: File, stage: File) {
        verify(archive)
        if (!stage.mkdirs()) throw IOException("Cannot create $stage")
        ZipFile(archive).use { zip ->
            zip.entries().asSequence().forEach { entry ->
                val target = File(stage, entry.name)
                if (!target.canonicalPath.startsWith(stage.canonicalPath + File.separator)) {
                    throw IOException("Unsafe ZIP path")
                }
                if (entry.name == "session.lock") return@forEach
                if (entry.isDirectory) {
                    if (!target.isDirectory && !target.mkdirs()) throw IOException("Cannot create $target")
                } else {
                    val parent = target.parentFile!!
                    if (!parent.isDirectory && !parent.mkdirs()) throw IOException("Cannot create $parent")
                    zip.getInputStream(entry).use { input -> target.outputStream().use { input.copyTo(it) } }
                }
            }
        }
        if (!File(stage, "level.dat").isFile) throw IOException("Missing level.dat")
    }

    private fun recover(world: File) {
        validateWorld(world)
        val previous = File(archiveDir(world), "restore-previous")
        if (!previous.exists()) return
        if (!world.exists()) {
            if (!move(previous, world)) throw IOException("Current world is safe at $previous; recovery failed")
        } else {
            // The staged tree was atomically installed; the previous world also has a checked ZIP.
            if (!File(world, "level.dat").isFile || !previous.deleteRecursively()) {
                throw IOException("Previous world is safe at $previous; recovery required")
            }
        }
    }

    private fun validateWorld(world: File) {
        require(world.canonicalFile.parentFile == savesDir.canonicalFile) { "World outside saves" }
        require(!Files.isSymbolicLink(world.toPath())) { "Symbolic world link" }
        require(!Files.isSymbolicLink(root.toPath()) &&
            !Files.isSymbolicLink(archiveDir(world).toPath())) { "Symbolic backup link" }
    }

    private fun archiveDir(world: File) = File(root, world.name)

    private fun <T> withWorldLock(world: File, action: () -> T): T {
        validateWorld(world)
        if (!world.isDirectory) throw IOException("Missing world: $world")
        val lockFile = File(world, "session.lock")
        if (Files.isSymbolicLink(lockFile.toPath())) throw IOException("Symbolic session lock")
        RandomAccessFile(lockFile, "rw").use { file ->
            val lock = file.channel.tryLock() ?: throw IOException("World is open in Minecraft")
            try {
                return action()
            } finally {
                lock.release()
            }
        }
    }

    companion object {
        private val monitor = Any()
    }
}
