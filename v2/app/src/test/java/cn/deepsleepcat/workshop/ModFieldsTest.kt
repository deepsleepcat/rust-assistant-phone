package cn.deepsleepcat.workshop

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModFieldsTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun fieldsAreFixedInOrderWithHelpAndExample() {
        assertEquals(
            listOf("mod", "title", "description", "author", "version", "minVersion"),
            ModFields.all.map { it.key },
        )
        ModFields.all.forEach {
            assertTrue(it.label.isNotBlank())
            assertTrue(it.help.isNotBlank())
            assertTrue(it.example.isNotBlank())
        }
        assertEquals(
            listOf("模组信息", "模组名称", "模组说明", "作者", "模组版本", "最低游戏版本"),
            ModFields.all.map { it.label },
        )
        assertEquals("1.15", ModFields.all.first { it.key == "minVersion" }.example)
    }

    @Test fun forLineRecognisesCanonicalKeysAndSkipsComments() {
        assertEquals("title", ModFields.forLine("title=山谷")?.key)
        assertEquals("title", ModFields.forLine("  TITLE : 山谷")?.key)
        assertEquals("minVersion", ModFields.forLine("minversion＝2.0")?.key)
        assertEquals("mod", ModFields.forLine("[mod]")?.key)
        assertEquals("mod", ModFields.forLine("[MOD]")?.key)
        assertNull(ModFields.forLine("; title=旧"))
        assertNull(ModFields.forLine("# title=旧"))
        assertNull(ModFields.forLine("[other]"))
        assertNull(ModFields.forLine("title"))
        assertNull(ModFields.forLine(""))
    }

    @Test fun forLineIgnoresDisplayAliasesAndUnknownKeys() {
        assertNull(ModFields.forLine("标题=山谷"))
        assertNull(ModFields.forLine("最低版本=2.0"))
        assertNull(ModFields.forLine("name=旧"))
        assertNull(ModFields.forLine("by=旧"))
        assertNull(ModFields.forLine("ver=1"))
        assertNull(ModFields.forLine("desc=旧"))
        assertNull(ModFields.forLine("unknown=1"))
    }

    @Test fun searchIsFuzzyAcrossChineseAndEnglish() {
        assertEquals("author", ModFields.search("作者").first().key)
        assertEquals("author", ModFields.search("author").first().key)
        assertEquals("title", ModFields.search("模组名称").first().key)
        assertEquals("title", ModFields.search("标题").first().key)
        assertEquals("title", ModFields.search("name").first().key)
        assertEquals("minVersion", ModFields.search("最低版本").first().key)
        assertEquals("minVersion", ModFields.search("minversion").first().key)
        assertEquals("minVersion", ModFields.search("min ver").first().key)
        assertEquals(listOf("version", "minVersion"), ModFields.search("ver").take(2).map { it.key })
        assertTrue(ModFields.search("最版").any { it.key == "minVersion" })
        assertTrue(ModFields.search("没有这个字段").isEmpty())
    }

    @Test fun valueReadsOnlyModSectionAndTrims() {
        val text = "[mod]\ntitle = 山谷  \n[other]\nversion=9\n"
        assertEquals("山谷", ModFields.value(text, "title"))
        assertEquals("", ModFields.value(text, "version"))
        assertEquals("", ModFields.value(text, "author"))
        assertEquals("", ModFields.value("title=x\n", "title"))
    }

    @Test fun valueAndSetUseCanonicalKeysOnly() {
        assertEquals("山谷", ModFields.value("[mod]\nTitle=山谷\n", " TITLE "))
        assertThrows(IllegalArgumentException::class.java) { ModFields.value("", "标题") }
        assertThrows(IllegalArgumentException::class.java) { ModFields.set("", "name", "a") }
    }

    @Test fun setChangesOnlyTargetValueAndKeepsEverythingElse() {
        val src = "; 注释\r\n[mod]\r\n\r\nTitle : 旧  \r\nfoo=bar\r\n# c\r\n[other]\r\nversion=9\r\n"
        val out = ModFields.set(src, "title", "新")
        assertEquals("; 注释\r\n[mod]\r\n\r\nTitle : 新\r\nfoo=bar\r\n# c\r\n[other]\r\nversion=9\r\n", out)
        assertEquals("新", ModFields.value(out, "title"))
        assertEquals("", ModFields.value(out, "version"))
    }

    @Test fun setKeepsTrailingSpacesButRejectsLineBreaks() {
        assertEquals("[mod]\ntitle=新 \n", ModFields.set("[mod]\n", "title", "新 "))
        assertEquals("新", ModFields.value("[mod]\ntitle=新 \n", "title"))
        assertThrows(IllegalArgumentException::class.java) { ModFields.set("", "title", "a\rb") }
        assertThrows(IllegalArgumentException::class.java) { ModFields.set("", "title", "a\nb") }
        assertThrows(IllegalArgumentException::class.java) { ModFields.set("", "title", "a\r\nb") }
    }

    @Test fun setInsertsMissingFieldAfterModBodyNotAfterOtherSection() {
        val src = "[mod]\ntitle=a\n\n[other]\nx=1\n"
        assertEquals(
            "[mod]\ntitle=a\nminVersion=2.0\n\n[other]\nx=1\n",
            ModFields.set(src, "minVersion", "2.0"),
        )
    }

    @Test fun setInsertsMissingFieldWithCrlfAfterModBody() {
        val src = "[mod]\r\ntitle=a\r\n\r\n[other]\r\nx=1\r\n"
        assertEquals(
            "[mod]\r\ntitle=a\r\nminVersion=2.0\r\n\r\n[other]\r\nx=1\r\n",
            ModFields.set(src, "minVersion", "2.0"),
        )
    }

    @Test fun setOnBareModHeaderWithCrlfUsesCrlfAndEmptyRange() {
        assertEquals("[mod]\r\ntitle=a\r\n", ModFields.set("[mod]\r\n", "title", "a"))
        assertEquals("[mod]\r\ndescription=x\r\n\r\n[other]\r\n", ModFields.set("[mod]\r\n\r\n[other]\r\n", "description", "x"))
        assertEquals("[mod]\r\nx=1\r\ntitle=a\r\n", ModFields.set("[mod]\r\nx=1\r\n", "title", "a"))
    }

    @Test fun setOnModHeaderWithoutNewlineAndEmptySectionBody() {
        assertEquals("[mod]\ntitle=a\n", ModFields.set("[mod]", "title", "a"))
        assertEquals("[mod]\ntitle=a\n\n[other]\n", ModFields.set("[mod]\n\n[other]\n", "title", "a"))
    }

    @Test fun setCompletesMissingSectionAndEmptyText() {
        assertEquals("x=1\n[mod]\ntitle=t\n", ModFields.set("x=1\n", "title", "t"))
        assertEquals("[mod]\ntitle=a\n", ModFields.set("[mod]", "title", "a"))
        assertEquals("[mod]\ndescription=x\n", ModFields.set("", "description", "x"))
        assertEquals("[mod]\n", ModFields.set("", "mod", "ignored"))
    }

    @Test fun setDoesNotTouchCommentedKeys() {
        assertEquals(
            "[mod]\n# title=old\ntitle=new\n",
            ModFields.set("[mod]\n# title=old\n", "title", "new"),
        )
    }

    @Test fun setRejectsNewlinesAndUnknownKeys() {
        assertThrows(IllegalArgumentException::class.java) { ModFields.set("", "title", "a\nb") }
        assertThrows(IllegalArgumentException::class.java) { ModFields.set("", "nope", "a") }
        assertThrows(IllegalArgumentException::class.java) { ModFields.value("", "nope") }
    }

    @Test fun editsSurviveStoreReopenAndExportWithoutHelpText() {
        val root = File(folder.root, "mods")
        val store = ModStore(root)
        val info = store.create("山谷")

        var text = store.read(info.id)
        text = ModFields.set(text, "description", "新的说明 🌿")
        text = ModFields.set(text, "author", "山谷工坊")
        text = ModFields.set(text, "minVersion", "2.0")
        store.save(info.id, text)

        val reopened = ModStore(root)
        val saved = reopened.read(info.id)
        assertEquals("山谷", ModFields.value(saved, "title"))
        assertEquals("新的说明 🌿", ModFields.value(saved, "description"))
        assertEquals("山谷工坊", ModFields.value(saved, "author"))
        assertEquals("2.0", ModFields.value(saved, "minVersion"))
        ModFields.all.forEach { assertFalse(saved.contains(it.help)) }

        val output = ByteArrayOutputStream()
        reopened.export(info.id, output)
        ZipInputStream(output.toByteArray().inputStream()).use { zip ->
            assertEquals("mod-info.txt", zip.nextEntry.name)
            val exported = zip.readBytes().decodeToString()
            assertEquals(saved, exported)
            ModFields.all.forEach { assertFalse(exported.contains(it.help)) }
            assertNull(zip.nextEntry)
        }
    }

    @Test fun parseTitleIsCaseInsensitiveAndAcceptsColonAndSpacedEquals() {
        assertEquals("山谷", ModStore.parseTitle("[mod]\nTITLE=山谷\n"))
        assertEquals("山谷", ModStore.parseTitle("[MOD]\ntitle:  山谷 \n"))
        assertEquals("山谷", ModStore.parseTitle("[mod]\ntitle = 山谷 \n"))
        assertEquals("山谷", ModStore.parseTitle("[mod]\r\ntitle=山谷\r\n"))
    }

    @Test fun parseTitleFallsBackToDefaultWhenMissingOrBlank() {
        assertEquals(ModStore.DEFAULT_TITLE, ModStore.parseTitle("[mod]\ntitle=  \n"))
        assertEquals(ModStore.DEFAULT_TITLE, ModStore.parseTitle("[mod]\ntitle=\n"))
        assertEquals(ModStore.DEFAULT_TITLE, ModStore.parseTitle("title=x\n"))
        assertEquals(ModStore.DEFAULT_TITLE, ModStore.parseTitle("[mod]\n"))
        assertEquals(ModStore.DEFAULT_TITLE, ModStore.parseTitle(""))
    }

    @Test fun homeListShowsParsedTitles() {
        val store = ModStore(File(folder.root, "mods"))
        val info = store.create("山谷")
        assertEquals("山谷", store.list().single { it.id == info.id }.name)

        store.save(info.id, "[MOD]\nTitle : 首页名 \r\ndescription=\r\n")
        assertEquals("首页名", store.list().single { it.id == info.id }.name)

        store.save(info.id, "[mod]\ntitle = \n")
        assertEquals(ModStore.DEFAULT_TITLE, store.list().single { it.id == info.id }.name)
    }
}
