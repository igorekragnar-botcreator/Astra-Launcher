package com.movtery.zalithlauncher.game.version.saves

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class WorldBackupsTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun world(name: String = "My world"): File {
        val world = File(temporary.root, "saves/$name")
        world.mkdirs()
        File(world, "level.dat").writeText("original")
        File(world, "region").mkdirs()
        File(world, "region/r.0.0.mca").writeText("chunks")
        File(world, "empty").mkdirs()
        return world
    }

    private fun content(world: File) = File(world, "level.dat").readText()
    private fun failure(block: () -> Unit) {
        try {
            block()
            fail("Expected failure")
        } catch (_: IOException) {
        }
    }

    @Test fun `archives all worlds outside saves and retains three per world`() {
        val a = world("Мой мир")
        val b = world("Other")
        val backups = WorldBackups(a.parentFile)
        repeat(5) {
            File(a, "level.dat").writeText("revision $it")
            backups.backupAll()
            Thread.sleep(2)
        }
        assertEquals(3, backups.archives(a).size)
        assertEquals(3, backups.archives(b).size)
        assertEquals(setOf(a.name, b.name), a.parentFile.list()!!.toSet())
        ZipFile(backups.archives(a).first()).use {
            assertEquals("revision 4", it.getInputStream(it.getEntry("level.dat")).reader().readText())
            assertNotNull(it.getEntry("empty/"))
            assertNull(it.getEntry("session.lock"))
            assertNotNull(it.getEntry("region/r.0.0.mca"))
        }
    }

    @Test fun `restore replaces whole tree and snapshots current world`() {
        val a = world()
        val backups = WorldBackups(a.parentFile)
        backups.backupAll()
        val snapshot = backups.archives(a).single()
        File(a, "level.dat").writeText("new progress")
        File(a, "extra.dat").writeText("new only")
        backups.restore(a, snapshot)
        assertEquals("original", content(a))
        assertFalse(File(a, "extra.dat").exists())
        assertTrue(File(a, "empty").isDirectory)
        assertEquals("chunks", File(a, "region/r.0.0.mca").readText())
        val preserved = backups.archives(a).first { it != snapshot }
        backups.restore(a, preserved)
        assertEquals("new progress", content(a))
        assertEquals("new only", File(a, "extra.dat").readText())
    }

    @Test fun `failed publication keeps current world and all previous archives`() {
        val a = world()
        val good = WorldBackups(a.parentFile)
        repeat(3) { good.backupAll(); Thread.sleep(2) }
        val before = good.archives(a)
        val failing = WorldBackups(a.parentFile) { from, to ->
            if (from.extension == "partial") false else from.renameTo(to)
        }
        failure { failing.backupAll() }
        assertEquals(before, good.archives(a))
        assertEquals("original", content(a))
        assertFalse(before.first().parentFile.listFiles()!!.any { it.extension == "partial" })
    }

    @Test fun `failed safety backup does not replace current world`() {
        val a = world()
        val good = WorldBackups(a.parentFile)
        good.backupAll()
        File(a, "level.dat").writeText("keep me")
        val failing = WorldBackups(a.parentFile) { from, to ->
            if (from.extension == "partial") false else from.renameTo(to)
        }
        failure { failing.restore(a, good.archives(a).first()) }
        assertEquals("keep me", content(a))
    }

    @Test fun `failed install rolls current world back`() {
        val a = world()
        val good = WorldBackups(a.parentFile)
        good.backupAll()
        File(a, "level.dat").writeText("keep me")
        val failing = WorldBackups(a.parentFile) { from, to ->
            if (from.name == "restore-staged") false else from.renameTo(to)
        }
        failure { failing.restore(a, good.archives(a).first()) }
        assertEquals("keep me", content(a))
    }

    @Test fun `failed rollback preserves current world and next launch recovers it`() {
        val a = world()
        val good = WorldBackups(a.parentFile)
        good.backupAll()
        val archive = good.archives(a).first()
        File(a, "level.dat").writeText("keep me")
        val failing = WorldBackups(a.parentFile) { from, to ->
            if (from.name.startsWith("restore-")) false else from.renameTo(to)
        }
        failure { failing.restore(a, archive) }
        assertEquals("keep me", File(archive.parentFile, "restore-previous/level.dat").readText())
        good.backupAll()
        assertEquals("keep me", content(a))
    }

    @Test fun `corrupt and traversal archives do not touch current world`() {
        val a = world()
        val backups = WorldBackups(a.parentFile)
        backups.backupAll()
        val archive = backups.archives(a).first()
        archive.writeText("broken")
        failure { backups.restore(a, archive) }
        assertEquals("original", content(a))
        ZipOutputStream(archive.outputStream()).use {
            it.putNextEntry(ZipEntry("level.dat")); it.write("older".toByteArray()); it.closeEntry()
            it.putNextEntry(ZipEntry("../../escape")); it.write(1); it.closeEntry()
        }
        failure { backups.restore(a, archive) }
        assertEquals("original", content(a))
        assertFalse(File(temporary.root, ".astra-world-backups/escape").exists())
    }

    @Test fun `interrupted backup keeps existing archives and current world`() {
        val a = world()
        val backups = WorldBackups(a.parentFile)
        backups.backupAll()
        val before = backups.archives(a)
        var calls = 0
        failure { backups.backupAll { if (++calls > 3) throw IOException("Cancelled") } }
        assertEquals(before, backups.archives(a))
        assertEquals("original", content(a))
    }

    @Test fun `locked world is never backed up or restored`() {
        val a = world()
        val backups = WorldBackups(a.parentFile)
        backups.backupAll()
        RandomAccessFile(File(a, "session.lock"), "rw").use { file ->
            file.channel.lock().use {
                // The JVM throws OverlappingFileLockException for same-process locks.
                for (operation in listOf<() -> Unit>(
                    { backups.backupAll() }, { backups.restore(a, backups.archives(a).first()) }
                )) {
                    try {
                        operation()
                        fail("Expected locked world failure")
                    } catch (_: java.nio.channels.OverlappingFileLockException) {
                    }
                }
            }
        }
        assertEquals("original", content(a))
        assertEquals(1, backups.archives(a).size)
    }

    @Test fun `no saves yet is a no-op`() {
        WorldBackups(File(temporary.root, "missing/saves")).backupAll()
        assertFalse(File(temporary.root, "missing").exists())
    }

    @Test fun `active game guard prevents backup and restore before any writes`() {
        val a = world()
        val good = WorldBackups(a.parentFile)
        good.backupAll()
        val before = good.archives(a)
        val guarded = WorldBackups(a.parentFile, ensureGameStopped = { throw IOException("Game running") })
        failure { guarded.backupAll() }
        failure { guarded.restore(a, before.first()) }
        assertEquals(before, good.archives(a))
        assertEquals("original", content(a))
    }

    @Test fun `oldest of three can be restored while safety snapshot rotates it`() {
        val a = world()
        val backups = WorldBackups(a.parentFile)
        backups.backupAll()
        val oldest = backups.archives(a).single()
        repeat(2) {
            File(a, "level.dat").writeText("revision $it")
            backups.backupAll()
        }
        File(a, "level.dat").writeText("latest progress")
        backups.restore(a, oldest)
        assertEquals("original", content(a))
        assertEquals(3, backups.archives(a).size)
        assertFalse(oldest.exists())
        backups.restore(a, backups.archives(a).first())
        assertEquals("latest progress", content(a))
    }

    @Test fun `failed first rename and unwritable backup root preserve current world`() {
        val a = world()
        val good = WorldBackups(a.parentFile)
        good.backupAll()
        val failing = WorldBackups(a.parentFile) { from, to ->
            if (from == a) false else from.renameTo(to)
        }
        failure { failing.restore(a, good.archives(a).first()) }
        assertEquals("original", content(a))
        File(temporary.root, ".astra-world-backups").deleteRecursively()
        File(temporary.root, ".astra-world-backups").writeText("not a directory")
        failure { good.backupAll() }
        assertEquals("original", content(a))
    }

    @Test fun `symlink inside world is rejected without replacing archives`() {
        val a = world()
        val backups = WorldBackups(a.parentFile)
        backups.backupAll()
        val before = backups.archives(a)
        java.nio.file.Files.createSymbolicLink(File(a, "outside").toPath(), temporary.root.toPath())
        failure { backups.backupAll() }
        assertEquals(before, backups.archives(a))
        assertEquals("original", content(a))
    }
}
