package cn.deepsleepcat.workshop

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModStoreTest {
    @get:Rule val folder = TemporaryFolder()
    private fun store() = ModStore(File(folder.root, "mods"))

    @Test fun reopenAndExport() {
        val id = store().create("山谷").id
        val text = "[mod]\ntitle=山谷二号\ndescription=新的说明 🌿\n"
        store().save(id, text)
        val reopened = store()
        assertEquals("山谷二号", reopened.list().single().name)
        assertEquals(text, reopened.read(id))
        val output = object : ByteArrayOutputStream() {
            var closed = false
            override fun close() { closed = true }
        }
        reopened.export(id, output)
        assertFalse(output.closed)
        ZipInputStream(output.toByteArray().inputStream()).use { zip ->
            assertEquals("mod-info.txt", zip.nextEntry.name)
            assertEquals(text, zip.readBytes().decodeToString())
            assertNull(zip.nextEntry)
        }
    }

    @Test fun duplicateNamesAreIndependent() {
        val db = store()
        val a = db.create("同名")
        val b = db.create("同名")
        assertNotEquals(a.id, b.id)
        val old = db.read(a.id)
        db.save(b.id, "[mod]\ntitle=变更")
        assertEquals(old, db.read(a.id))
        assertEquals(2, db.list().size)
    }

    @Test fun invalidInputCannotEscapeWorkspace() {
        val db = store()
        for (name in listOf("  ", "a\nb", "a".repeat(41))) {
            assertThrows(ModStoreException::class.java) { db.create(name) }
        }
        val id = db.create("项目").id
        val old = db.read(id)
        assertThrows(ModStoreException::class.java) { db.save("../mods/$id", "oops") }
        assertEquals(old, db.read(id))
    }
}
