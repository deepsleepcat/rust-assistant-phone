package cn.deepsleepcat.workshop

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProjectFilesTest {
    @get:Rule val folder = TemporaryFolder()

    private val rootDir get() = File(folder.root, "mods")
    private fun store() = ModStore(rootDir)

    private fun newProject(db: ModStore = store()): String = db.create("项目").id

    private fun exportNames(db: ModStore, id: String): Map<String, ByteArray> {
        val out = ByteArrayOutputStream()
        db.export(id, out)
        val map = linkedMapOf<String, ByteArray>()
        ZipInputStream(out.toByteArray().inputStream()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                map[entry.name] = zip.readBytes()
                entry = zip.nextEntry
            }
        }
        return map
    }

    @Test fun createFileFolderAndListUnderNestedPaths() {
        val db = store()
        val id = newProject(db)
        db.createFolder(id, "assets")
        db.createFolder(id, "assets/textures")
        db.createFile(id, "assets/readme.txt", "你好，世界 🌿")
        db.createFile(id, "a.txt", "root")

        assertEquals("你好，世界 🌿", db.readFile(id, "assets/readme.txt"))
        val root = db.entries(id, "")
        assertEquals(
            listOf("assets", "a.txt", "mod-info.txt"),
            root.map { it.path },
        )
        assertTrue(root[0].directory)
        assertEquals(
            listOf("assets/textures", "assets/readme.txt"),
            db.entries(id, "assets").map { it.path },
        )
        val readme = db.entries(id, "assets").single { it.path == "assets/readme.txt" }
        assertFalse(readme.directory)
        assertEquals("你好，世界 🌿".toByteArray(Charsets.UTF_8).size.toLong(), readme.size)
    }

    @Test fun createNeverOverwritesAndNeedsExistingParent() {
        val db = store()
        val id = newProject(db)
        db.createFile(id, "x.txt", "first")
        assertThrows(ModStoreException::class.java) { db.createFile(id, "x.txt", "second") }
        assertThrows(ModStoreException::class.java) { db.createFolder(id, "x.txt") }
        assertThrows(ModStoreException::class.java) { db.createFile(id, "missing/y.txt", "z") }
        assertEquals("first", db.readFile(id, "x.txt"))
    }

    @Test fun saveOverwritesExistingFileOnly() {
        val db = store()
        val id = newProject(db)
        db.createFile(id, "notes.txt", "v1")
        db.saveFile(id, "notes.txt", "v2 中文")
        assertEquals("v2 中文", db.readFile(id, "notes.txt"))
        assertThrows(ModStoreException::class.java) { db.saveFile(id, "nope.txt", "x") }
        assertFalse(File(rootDir, "$id/nope.txt").exists())
    }

    @Test fun moveAndCopyFilesAndFoldersRecursively() {
        val db = store()
        val id = newProject(db)
        db.createFolder(id, "src")
        db.createFolder(id, "src/sub")
        db.createFile(id, "src/sub/deep.txt", "deep")
        db.createFile(id, "src/top.txt", "top")
        db.createFolder(id, "dst")

        db.copyEntry(id, "src", "dst/copied")
        assertEquals("deep", db.readFile(id, "dst/copied/sub/deep.txt"))
        assertEquals("deep", db.readFile(id, "src/sub/deep.txt"))

        db.moveEntry(id, "dst/copied", "moved")
        assertEquals("top", db.readFile(id, "moved/top.txt"))
        assertFalse(File(rootDir, "$id/dst/copied").exists())

        assertThrows(ModStoreException::class.java) { db.moveEntry(id, "moved", "src") }
        assertThrows(ModStoreException::class.java) { db.copyEntry(id, "src", "src/sub/inside") }
        db.moveEntry(id, "moved", "final")
        assertEquals("top", db.readFile(id, "final/top.txt"))
    }

    @Test fun deleteRemovesTreeAndProtectsRootAndModInfo() {
        val db = store()
        val id = newProject(db)
        db.createFolder(id, "dir")
        db.createFile(id, "dir/a.txt", "a")
        db.deleteEntry(id, "dir")
        assertEquals(listOf("mod-info.txt"), db.entries(id, "").map { it.path })
        assertThrows(ModStoreException::class.java) { db.deleteEntry(id, "") }
        assertThrows(ModStoreException::class.java) { db.deleteEntry(id, "mod-info.txt") }
        assertTrue(File(rootDir, "$id/mod-info.txt").isFile)
    }

    @Test fun modInfoIsProtectedFromMoveCopyCreateAndImport() {
        val db = store()
        val id = newProject(db)
        val before = db.read(id)
        assertThrows(ModStoreException::class.java) { db.moveEntry(id, "mod-info.txt", "other.txt") }
        assertThrows(ModStoreException::class.java) { db.copyEntry(id, "mod-info.txt", "other.txt") }
        assertThrows(ModStoreException::class.java) { db.moveEntry(id, "", "x") }
        assertThrows(ModStoreException::class.java) { db.copyEntry(id, "", "x") }
        assertThrows(ModStoreException::class.java) { db.createFile(id, "mod-info.txt", "hack") }
        assertThrows(ModStoreException::class.java) {
            db.importFile(id, "mod-info.txt", ByteArrayInputStream(byteArrayOf(1)))
        }
        assertThrows(ModStoreException::class.java) { db.moveEntry(id, "a.txt", "mod-info.txt") }
        assertEquals(before, db.read(id))
    }

    @Test fun pathTraversalAndAbsolutePathsAreRejected() {
        val db = store()
        val id = newProject(db)
        val bad = listOf("../x", "a/../../x", "/etc/passwd", "a//b", "./a", "a/", "a\\b", "a/.", "..")
        for (p in bad) {
            assertThrows(p, ModStoreException::class.java) { db.createFile(id, p, "x") }
            assertThrows(p, ModStoreException::class.java) { db.readFile(id, p) }
            assertThrows(p, ModStoreException::class.java) { db.entries(id, p) }
        }
        assertThrows(ModStoreException::class.java) { db.moveEntry(id, "../x", "y") }
        assertThrows(ModStoreException::class.java) { db.copyEntry(id, "x", "../y") }
        assertThrows(ModStoreException::class.java) { db.read("../$id") }
        assertThrows(ModStoreException::class.java) { db.entries("../$id", "") }
    }

    @Test fun symbolicLinksAreRejectedAndHidden() {
        val db = store()
        val id = newProject(db)
        val outside = folder.newFolder("outside")
        File(outside, "secret.txt").writeText("secret")
        val link = File(rootDir, "$id/link")
        java.nio.file.Files.createSymbolicLink(link.toPath(), outside.toPath())
        val fileLink = File(rootDir, "$id/flink.txt")
        java.nio.file.Files.createSymbolicLink(fileLink.toPath(), File(outside, "secret.txt").toPath())

        assertFalse(db.entries(id, "").any { it.path == "link" || it.path == "flink.txt" })
        assertThrows(ModStoreException::class.java) { db.readFile(id, "link/secret.txt") }
        assertThrows(ModStoreException::class.java) { db.readFile(id, "flink.txt") }
        assertThrows(ModStoreException::class.java) { db.createFile(id, "link/new.txt", "x") }
        assertThrows(ModStoreException::class.java) { db.saveFile(id, "flink.txt", "x") }
        assertThrows(ModStoreException::class.java) { db.deleteEntry(id, "link") }
        assertEquals("secret", outside.resolve("secret.txt").readText())
    }

    @Test fun reservedTempNamesAreProtected() {
        val db = store()
        val id = newProject(db)
        db.createFile(id, "ok.txt", "x")
        assertThrows(ModStoreException::class.java) { db.createFile(id, ".ms-tmp-abc", "x") }
        assertThrows(ModStoreException::class.java) { db.readFile(id, ".ms-tmp-abc") }
        assertThrows(ModStoreException::class.java) { db.createFile(id, "mod-info.txt.tmp", "x") }
        assertThrows(ModStoreException::class.java) { db.moveEntry(id, "ok.txt", ".MS-TMP-x") }
        File(rootDir, "$id/.ms-tmp-leftover").writeText("junk")
        assertFalse(db.entries(id, "").any { it.path.startsWith(".ms-tmp-") })
        val names = exportNames(db, id).keys
        assertFalse(names.any { it.contains(".ms-tmp-") })
    }

    @Test fun textLimitsAndStrictUtf8() {
        val db = store()
        val id = newProject(db)
        db.createFile(id, "exact.txt", "a".repeat(1024 * 1024))
        assertEquals(1024 * 1024, db.readFile(id, "exact.txt").length)
        assertThrows(ModStoreException::class.java) { db.saveFile(id, "exact.txt", "a".repeat(1024 * 1024 + 1)) }
        assertThrows(ModStoreException::class.java) { db.createFile(id, "big.txt", "中".repeat(400_000)) }
        assertThrows(ModStoreException::class.java) { db.createFile(id, "lone.txt", "\uD800") }

        File(rootDir, "$id/bad.txt").writeBytes(byteArrayOf(0xC3.toByte(), 0x28))
        assertThrows(ModStoreException::class.java) { db.readFile(id, "bad.txt") }
        File(rootDir, "$id/huge.txt").writeBytes(ByteArray(1024 * 1024 + 1) { 'a'.code.toByte() })
        assertThrows(ModStoreException::class.java) { db.readFile(id, "huge.txt") }
    }

    @Test fun resourceLimitIs32MiBAndFailedImportLeavesNothing() {
        val db = store()
        val id = newProject(db)
        val max = ModStore.MAX_RESOURCE_BYTES.toInt()
        db.importFile(id, "exact.bin", ByteArrayInputStream(ByteArray(max)))
        assertEquals(max.toLong(), db.entries(id, "").single { it.path == "exact.bin" }.size)
        assertThrows(ModStoreException::class.java) {
            db.importFile(id, "over.bin", ByteArrayInputStream(ByteArray(max + 1)))
        }
        assertFalse(db.entries(id, "").any { it.path == "over.bin" })
        assertFalse(db.entries(id, "").any { it.path.startsWith(".ms-tmp-") })
        db.copyEntry(id, "exact.bin", "copy.bin")
        assertEquals(max.toLong(), db.entries(id, "").single { it.path == "copy.bin" }.size)
    }

    @Test fun binaryAndChineseSurviveReopenAndZipExport() {
        val bytes = ByteArray(4096) { (it * 31 + 7).toByte() }
        val id: String
        run {
            val db = store()
            id = newProject(db)
            db.createFolder(id, "图片")
            db.importFile(id, "图片/icon.png", ByteArrayInputStream(bytes))
            db.createFile(id, "说明.txt", "中文 ✓ 内容")
            db.saveFile(id, "mod-info.txt", "[mod]\ntitle=山谷二号\ndescription=新的说明 🌿\n")
        }
        val reopened = store()
        assertEquals("山谷二号", reopened.list().single().name)
        assertEquals("中文 ✓ 内容", reopened.readFile(id, "说明.txt"))
        assertArrayEquals(bytes, File(rootDir, "$id/图片/icon.png").readBytes())

        val entries = exportNames(reopened, id)
        assertEquals(setOf("图片/", "图片/icon.png", "说明.txt", "mod-info.txt"), entries.keys)
        assertArrayEquals(bytes, entries["图片/icon.png"])
        assertEquals("中文 ✓ 内容", entries["说明.txt"]!!.decodeToString())
    }

    @Test fun exportExcludesTempFilesAndDoesNotCloseOutput() {
        val db = store()
        val id = newProject(db)
        File(rootDir, "$id/.ms-tmp-stale").writeText("x")
        val out = object : ByteArrayOutputStream() {
            var closed = false
            override fun close() { closed = true }
        }
        db.export(id, out)
        assertFalse(out.closed)
        assertEquals(setOf("mod-info.txt"), exportNames(db, id).keys)
    }

    @Test fun modifiedTimeUpdatesOnFileOperations() {
        val db = store()
        val id = newProject(db)
        val info = File(rootDir, "$id/mod-info.txt")
        info.setLastModified(1_000_000L)
        db.createFile(id, "t.txt", "x")
        assertTrue(info.lastModified() > 1_000_000L)
        info.setLastModified(1_000_000L)
        db.saveFile(id, "t.txt", "y")
        assertTrue(info.lastModified() > 1_000_000L)
        info.setLastModified(1_000_000L)
        db.moveEntry(id, "t.txt", "u.txt")
        assertTrue(info.lastModified() > 1_000_000L)
        assertEquals(id, db.list().single().id)
    }

    @Test fun reopenAfterFileOperationsKeepsStateAndNoTempFiles() {
        val id: String
        run {
            val db = store()
            id = newProject(db)
            db.createFolder(id, "d")
            db.createFile(id, "d/a.txt", "持久化 ✓")
            db.copyEntry(id, "d", "e")
            db.moveEntry(id, "e/a.txt", "f.txt")
            db.deleteEntry(id, "d")
        }
        val db = store()
        assertEquals(listOf("e", "mod-info.txt", "f.txt").sorted(), db.entries(id, "").map { it.path }.sorted())
        assertEquals("持久化 ✓", db.readFile(id, "f.txt"))
        assertEquals(emptyList<String>(), db.entries(id, "e").map { it.path })
        assertTrue(File(rootDir, id).walkTopDown().none { it.name.startsWith(".ms-tmp-") })
    }

    @Test fun originalApiStillWorks() {
        val db = store()
        val info = db.create("  山谷  ")
        assertEquals("山谷", info.name)
        db.save(info.id, "[mod]\ntitle=新名\n")
        assertEquals("新名", db.list().single().name)
        assertNotEquals("", db.read(info.id))
        assertNull(db.list().firstOrNull { it.id == "not-a-uuid" })
    }
}
