package cn.deepsleepcat.workshop

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import java.util.zip.ZipInputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class Alpha2IntegrationTest {
    @get:Rule val folder = TemporaryFolder()

    /** 1x1 有效 PNG 二进制。 */
    private val png: ByteArray = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg=="
    )

    private val cartIni = "[core]\n" +
        "name: cart\n" +
        "displayText: 采集车\n" +
        "\n" +
        "[graphics]\n" +
        "image: cart.png\n" +
        "\n" +
        "[movement]\n" +
        "moveSpeed: 1\n"

    @Test fun unitConfigRoundTripWithImageAndExport() {
        val root = File(folder.root, "mods")
        val store = ModStore(root)
        val id = store.create("采集车").id

        store.createFolder(id, "units")
        store.createFile(id, "units/cart.ini", cartIni)

        // 插入 maxHp 到 [core] 段
        val field = UnitFields.search("maxHp").first { it.key == "maxHp" }
        val inserted = UnitFields.insert(cartIni, field)
        val coreAt = inserted.indexOf("[core]")
        val graphicsAt = inserted.indexOf("[graphics]")
        val maxHpAt = inserted.indexOf("maxHp=")
        assertTrue("maxHp 应插入 [core] 段", maxHpAt > coreAt && maxHpAt < graphicsAt)

        // 二次插入不覆盖
        assertEquals(inserted, UnitFields.insert(inserted, field))

        store.saveFile(id, "units/cart.ini", inserted)
        assertEquals(inserted, store.readFile(id, "units/cart.ini"))

        store.importFile(id, "units/cart.png", ByteArrayInputStream(png))

        // 重新实例化后读取
        val reopened = ModStore(root)
        val reread = reopened.readFile(id, "units/cart.ini")
        assertEquals(inserted, reread)
        // 释义不得混入文件
        assertFalse(reread.contains("默认生成时即为此值"))
        assertFalse(reread.contains("生命值"))

        // 导出并逐字节比对
        val out = ByteArrayOutputStream()
        reopened.export(id, out)
        val entries = mutableMapOf<String, ByteArray>()
        ZipInputStream(out.toByteArray().inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries[entry.name] = zip.readBytes()
            }
        }
        assertArrayEquals(png, entries["units/cart.png"])
        assertEquals(inserted, entries["units/cart.ini"]?.decodeToString())
    }

    @Test fun unitTemplateValuesAndUniqueNames() {
        val name = ProjectTemplates.uniqueName("units/cart.ini")
        val text = ProjectTemplates.unitIni(name)

        // 解析 key=value，忽略注释与段头
        val values = text.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith("[") && it.contains('=') }
            .associate { line -> line.substringBefore('=') to line.substringAfter('=') }

        // mass、radius、displayRadius 必须为正整数
        for (key in listOf("mass", "radius", "displayRadius")) {
            val v = values[key]?.toIntOrNull()
            assertNotNull("$key 缺失或不是整数", v)
            assertTrue("$key 应为正整数，实际 ${values[key]}", v!! > 0)
        }

        // 文件名不同则唯一名不同
        assertNotEquals(
            ProjectTemplates.uniqueName("units/cart.ini"),
            ProjectTemplates.uniqueName("units/cart2.ini"),
        )

        // 引用的图片与三个段
        assertEquals("cart.png", values["image"])
        assertTrue(text.contains("[core]"))
        assertTrue(text.contains("[graphics]"))
        assertTrue(text.contains("[movement]"))
        assertEquals(name, values["name"])
    }
}
