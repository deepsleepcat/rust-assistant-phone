package cn.deepsleepcat.workshop

import org.junit.Assert.*
import org.junit.Test

class UnitFieldsTest {

    private fun field(key: String) = UnitFields.all.first { it.key == key }

    @Test fun coversCoreGraphicsMovementWithHeaders() {
        assertEquals(83, UnitFields.all.size)
        val headers = UnitFields.all.filter { it.key.startsWith("[") }.map { it.key }
        assertEquals(listOf("[core]", "[graphics]", "[movement]"), headers)
        assertEquals(80, UnitFields.all.count { !it.key.startsWith("[") })
        UnitFields.all.forEach {
            assertTrue(it.label.isNotBlank())
            assertTrue(it.help.isNotBlank())
        }
    }

    @Test fun excludesWeaponAndTurretFields() {
        val banned = listOf("turret", "projectile", "weapon", "bullet", "nuke", "shoot", "attack")
        UnitFields.all.forEach { f ->
            banned.forEach { b -> assertFalse("${f.key} 含 $b", f.key.lowercase().contains(b)) }
        }
    }

    @Test fun forLineRecognisesKeysHeadersAndSkipsComments() {
        assertEquals("maxHp", UnitFields.forLine("maxHp=5000")?.key)
        assertEquals("maxHp", UnitFields.forLine("  MAXHP : 5000")?.key)
        assertEquals("[core]", UnitFields.forLine("[core]")?.key)
        assertEquals("[core]", UnitFields.forLine("[CORE]")?.key)
        assertNull(UnitFields.forLine("; maxHp=1"))
        assertNull(UnitFields.forLine("# maxHp=1"))
        assertNull(UnitFields.forLine("[weapon]"))
        assertNull(UnitFields.forLine("unknownKey=1"))
        assertNull(UnitFields.forLine("生命值=5000"))
        assertNull(UnitFields.forLine(""))
    }

    @Test fun searchMatchesChineseLabelsKeysAndHelp() {
        assertEquals("maxHp", UnitFields.search("生命值").first().key)
        assertEquals("maxHp", UnitFields.search("maxhp").first().key)
        assertEquals("movementType", UnitFields.search("移动类型").first().key)
        assertEquals("drawLayer", UnitFields.search("绘制图层").first().key)
        assertTrue(UnitFields.search("没有这个字段").isEmpty())
        assertEquals(UnitFields.all, UnitFields.search(""))
    }

    @Test fun searchFindsChineseSpeedFirst() {
        assertEquals("moveSpeed", UnitFields.search("移动速度").first().key)
        assertTrue(UnitFields.search("速度").any { it.key == "moveSpeed" })
        assertEquals("1.2", field("moveSpeed").example)
    }

    @Test fun coreExampleKeysArePresent() {
        listOf("name", "displayText", "price", "maxHp", "mass").forEach { k ->
            assertTrue("缺少 $k", UnitFields.all.any { it.key == k })
        }
        listOf("image", "imageScale").forEach { k ->
            assertTrue("缺少 $k", UnitFields.all.any { it.key == k })
        }
    }

    @Test fun insertMovesSpeedIntoMovementSectionOnly() {
        val src = "[core]\nname=a\n\n[movement]\nmaxTurnSpeed=3\n\n[graphics]\nimage=x.png\n"
        val out = UnitFields.insert(src, field("moveSpeed"))
        assertEquals("[core]\nname=a\n\n[movement]\nmaxTurnSpeed=3\nmoveSpeed=1.2\n\n[graphics]\nimage=x.png\n", out)
        assertEquals(out, UnitFields.insert(out, field("moveSpeed")))
    }

    @Test fun insertPlacesFieldInsideItsOwnSection() {
        val src = "[core]\nname=旧\n\n[graphics]\nrotate_with_direction=true\n"
        val out = UnitFields.insert(src, field("maxHp"))
        assertEquals("[core]\nname=旧\nmaxHp=5000\n\n[graphics]\nrotate_with_direction=true\n", out)
        assertTrue(UnitFields.contains(out, field("maxHp")))
    }

    @Test fun insertDoesNotOverwriteExistingField() {
        val src = "[core]\nmaxHp=100\n"
        assertEquals(src, UnitFields.insert(src, field("maxHp")))
        assertTrue(UnitFields.contains(src, field("maxHp")))
    }

    @Test fun containsIgnoresCommentsAndCase() {
        assertFalse(UnitFields.contains("[core]\n# maxHp=1\n", field("maxHp")))
        assertTrue(UnitFields.contains("[core]\nMAXHP : 1\n", field("maxHp")))
        assertFalse(UnitFields.contains("[graphics]\nmaxHp=1\n", field("maxHp")))
    }

    @Test fun insertAppendsMissingSectionAtEnd() {
        assertEquals(
            "x=1\n[movement]\nmoveAccelerationSpeed=\n",
            UnitFields.insert("x=1\n", field("moveAccelerationSpeed")),
        )
    }

    @Test fun insertKeepsCrlfUnknownLinesAndComments() {
        val src = "; 注释\r\n[core]\r\n自定义行\r\n\r\n[graphics]\r\nrotate_with_direction=true\r\n"
        val out = UnitFields.insert(src, field("maxHp"))
        assertEquals(
            "; 注释\r\n[core]\r\n自定义行\r\nmaxHp=5000\r\n\r\n[graphics]\r\nrotate_with_direction=true\r\n",
            out,
        )
    }

    @Test fun insertHeaderOnlyAddsMissingSection() {
        val src = "[core]\nmaxHp=1\n"
        assertEquals(src, UnitFields.insert(src, field("[core]")))
        assertEquals("[core]\nmaxHp=1\n[graphics]\n", UnitFields.insert(src, field("[graphics]")))
    }

    @Test fun insertUnknownFieldLeavesTextUnchanged() {
        val src = "[core]\nmaxHp=1\n"
        assertEquals(src, UnitFields.insert(src, ModField("nope", "无", "无", "")))
    }
}
