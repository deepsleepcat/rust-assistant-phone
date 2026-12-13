package cn.deepsleepcat.workshop

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** 业务错误，消息直接展示给用户。 */
class ModStoreException(message: String) : Exception(message)

/** 项目列表条目。 */
data class ModInfo(
    val id: String,
    val name: String,
    val modified: Long,
)

/**
 * 模组项目存储。[rootDir] 由调用方传入（应用中为 `File(filesDir, "mods")`），
 * 每个项目是 `<rootDir>/<uuid>/mod-info.txt`。
 *
 * 项目目录名只能是 UUID，用户输入的名称不参与路径拼接，因此不存在路径穿越。
 * 同名项目各自拥有独立 UUID 目录，互不影响。
 *
 * mod-info.txt 格式（UTF-8）：
 * ```
 * [mod]
 * title=模组名称
 * description=模组说明
 * ```
 * 保存通过同目录临时文件加原子重命名完成，中途失败不会损坏已有内容。
 *
 * 本类不依赖 Android API，便于纯 JVM 单元测试。调用方需在后台线程执行 IO。
 */
class ModStore(private val rootDir: File) {

    init {
        if (!rootDir.isDirectory && !rootDir.mkdirs()) {
            throw ModStoreException("无法创建项目目录")
        }
    }

    /** 新建项目，名称会先去除首尾空白并校验。 */
    fun create(name: String): ModInfo {
        val title = validateName(name)
        val id = UUID.randomUUID().toString()
        val dir = projectDir(id)
        if (!dir.mkdirs()) throw ModStoreException("无法创建项目目录")
        val info = File(dir, MOD_INFO_NAME)
        writeAtomically(info, buildTemplate(title))
        return ModInfo(id = id, name = title, modified = info.lastModified())
    }

    /** 列出全部项目，按最近修改时间倒序。忽略目录名不是 UUID 或缺少 mod-info.txt 的目录。 */
    fun list(): List<ModInfo> {
        return rootDir.listFiles().orEmpty()
            .filter { it.isDirectory && isValidId(it.name) }
            .mapNotNull { dir ->
                val info = File(dir, MOD_INFO_NAME)
                if (!info.isFile) return@mapNotNull null
                ModInfo(
                    id = dir.name,
                    name = parseTitle(info.readText(UTF8)),
                    modified = info.lastModified(),
                )
            }
            .sortedByDescending { it.modified }
    }

    /** 读取项目 mod-info.txt 全文。 */
    fun read(id: String): String = modInfoFile(id).let { info ->
        if (!info.isFile) throw ModStoreException("项目不存在或已被删除")
        info.readText(UTF8)
    }

    /** 原子保存项目 mod-info.txt 全文。 */
    fun save(id: String, text: String) {
        val info = modInfoFile(id)
        if (!info.isFile) throw ModStoreException("项目不存在或已被删除")
        writeAtomically(info, text)
    }

    /**
     * 把已保存的项目打包为 .rwmod（ZIP），根目录只有 mod-info.txt。
     * 读取的是磁盘上的内容，调用方应先调用 [save]。写完后不关闭 [output]，由调用方（UI）负责关闭。
     */
    fun export(id: String, output: OutputStream) {
        val info = modInfoFile(id)
        if (!info.isFile) throw ModStoreException("项目不存在或已被删除")
        val bytes = info.readBytes()
        val sink = object : java.io.FilterOutputStream(output) {
            override fun close() = flush()
            override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
        }
        ZipOutputStream(sink).use { zip ->
            zip.putNextEntry(ZipEntry(MOD_INFO_NAME))
            zip.write(bytes)
            zip.closeEntry()
        }
    }

    private fun projectDir(id: String): File {
        if (!isValidId(id)) throw ModStoreException("非法的项目 ID")
        return File(rootDir, id)
    }

    private fun modInfoFile(id: String): File = File(projectDir(id), MOD_INFO_NAME)

    private fun writeAtomically(target: File, text: String) {
        val parent = target.parentFile ?: throw ModStoreException("非法的保存路径")
        val tmp = File(parent, "$MOD_INFO_NAME.tmp")
        try {
            FileOutputStream(tmp).use { fos ->
                fos.write(text.toByteArray(UTF8))
                fos.flush()
                fos.fd.sync()
            }
            try {
                Files.move(
                    tmp.toPath(),
                    target.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (e: AtomicMoveNotSupportedException) {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (e: IOException) {
            tmp.delete()
            throw ModStoreException("保存失败，请检查存储空间后重试")
        }
    }

    companion object {
        const val MOD_INFO_NAME = "mod-info.txt"
        const val MAX_NAME_LENGTH = 40
        const val DEFAULT_TITLE = "未命名模组"

        private val UTF8 = StandardCharsets.UTF_8
        private val UUID_REGEX =
            Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

        /** 校验并规范化名称，返回去除首尾空白后的结果。 */
        fun validateName(raw: String): String {
            val name = raw.trim()
            if (name.isEmpty()) throw ModStoreException("名称不能为空")
            if (name.length > MAX_NAME_LENGTH) throw ModStoreException("名称不能超过 $MAX_NAME_LENGTH 个字符")
            if (name.any { it == '\n' || it == '\r' }) throw ModStoreException("名称不能包含换行")
            return name
        }

        fun isValidId(id: String): Boolean = UUID_REGEX.matches(id)

        fun buildTemplate(title: String): String = "[mod]\ntitle=$title\ndescription=\n"

        /** 读取 [mod] 段的 title，缺失或为空时返回默认名称。 */
        fun parseTitle(text: String): String {
            var inModSection = false
            for (rawLine in text.lineSequence()) {
                val line = rawLine.trim()
                if (line.startsWith("[") && line.endsWith("]")) {
                    inModSection = line == "[mod]"
                    continue
                }
                if (inModSection && line.startsWith("title=")) {
                    val value = line.removePrefix("title=").trim()
                    if (value.isNotEmpty()) return value
                }
            }
            return DEFAULT_TITLE
        }
    }
}
