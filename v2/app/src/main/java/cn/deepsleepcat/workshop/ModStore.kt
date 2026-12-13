package cn.deepsleepcat.workshop

import java.io.File
import java.io.FileOutputStream
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes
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

/** 项目内的文件或文件夹条目。[path] 为项目相对路径（`/` 分隔），目录的 [size] 为 0。 */
data class ProjectEntry(
    val path: String,
    val directory: Boolean,
    val size: Long,
)

/**
 * 模组项目存储。[rootDir] 由调用方传入（应用中为 `File(filesDir, "mods")`），
 * 每个项目是 `<rootDir>/<uuid>/`，其根目录下的 `mod-info.txt` 为受保护文件。
 *
 * 项目目录名只能是 UUID，用户输入的名称不参与路径拼接。文件操作的路径均为项目相对路径：
 * - 禁止绝对路径、`.`、`..`、空段、反斜杠与符号链接，任何一级都不能越出项目目录；
 * - 以 [TEMP_PREFIX] 开头（以及旧临时名 `mod-info.txt.tmp`）的名称为系统保留，用户无法读写、创建或导出；
 * - 根目录不能被移动、复制、删除；`mod-info.txt` 不能被移动、复制、删除、创建或导入覆盖；
 * - 创建、导入、复制、移动都不覆盖已有条目，覆盖只通过 [saveFile]（仅限已存在的文件）；
 * - 单个资源上限 32 MiB，文本上限 1 MiB，文本严格按 UTF-8 编解码；
 * - 写入先落到同目录的保留临时文件，fsync 后原子提交，失败时清理临时文件、保留原有内容；
 * - 每次文件操作都会更新项目修改时间（[list] 中的 `modified`）。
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
        replaceAtomically(info, buildTemplate(title).toByteArray(UTF8))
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
    fun read(id: String): String = readFile(id, MOD_INFO_NAME)

    /** 原子保存项目 mod-info.txt 全文。 */
    fun save(id: String, text: String) = saveFile(id, MOD_INFO_NAME, text)

    /** 列出 [folder] 下的直接子项（根目录传空串），文件夹在前、按路径排序。保留的临时文件与符号链接不显示。 */
    fun entries(id: String, folder: String): List<ProjectEntry> {
        val root = projectRoot(id)
        val segs = segments(folder)
        val dir = resolveIn(root, segs)
        if (!Files.isDirectory(dir.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            throw ModStoreException("文件夹不存在")
        }
        return dir.listFiles().orEmpty()
            .filter { !isReservedName(it.name) && !Files.isSymbolicLink(it.toPath()) }
            .map { child ->
                val directory = child.isDirectory
                ProjectEntry(
                    path = (segs + child.name).joinToString("/"),
                    directory = directory,
                    size = if (directory) 0L else child.length(),
                )
            }
            .sortedWith(compareBy<ProjectEntry>({ !it.directory }, { it.path }))
    }

    /** 读取项目内文本文件，严格 UTF-8，超过 1 MiB 或非法编码时报错。 */
    fun readFile(id: String, path: String): String {
        val root = projectRoot(id)
        val segs = segments(path)
        requireNotRoot(segs)
        val file = resolveIn(root, segs)
        if (!file.isFile) throw ModStoreException("文件不存在")
        if (file.length() > MAX_TEXT_BYTES) throw ModStoreException("文本文件不能超过 1 MiB")
        return decodeStrict(file.readBytes())
    }

    /** 覆盖保存已存在的文件，原子写入。 */
    fun saveFile(id: String, path: String, text: String) {
        val root = projectRoot(id)
        val segs = segments(path)
        requireNotRoot(segs)
        val bytes = encodeStrict(text)
        val file = resolveIn(root, segs)
        if (!file.isFile) throw ModStoreException("文件不存在")
        replaceAtomically(file, bytes)
        touch(root)
    }

    /** 在已存在的上级文件夹中新建文本文件，不覆盖已有条目。 */
    fun createFile(id: String, path: String, text: String) {
        val root = projectRoot(id)
        val segs = segments(path)
        requireCreatable(segs)
        val bytes = encodeStrict(text)
        val target = resolveIn(root, segs)
        requireParentDir(root, segs)
        if (exists(target)) throw ModStoreException("已存在同名条目")
        val tmp = stage(target.parentFile!!) { it.write(bytes) }
        commitNew(tmp, target)
        touch(root)
    }

    /** 在已存在的上级文件夹中新建文件夹，不覆盖已有条目。 */
    fun createFolder(id: String, path: String) {
        val root = projectRoot(id)
        val segs = segments(path)
        requireCreatable(segs)
        val target = resolveIn(root, segs)
        requireParentDir(root, segs)
        if (exists(target)) throw ModStoreException("已存在同名条目")
        if (!target.mkdir()) throw ModStoreException("无法创建文件夹")
        touch(root)
    }

    /** 把输入流导入为项目内的文件，不覆盖已有条目；超过 32 MiB 时报错且不留下部分文件。 */
    fun importFile(id: String, path: String, input: InputStream) {
        val root = projectRoot(id)
        val segs = segments(path)
        requireCreatable(segs)
        val target = resolveIn(root, segs)
        requireParentDir(root, segs)
        if (exists(target)) throw ModStoreException("已存在同名条目")
        val tmp = stage(target.parentFile!!) { out -> copyLimited(input, out) }
        commitNew(tmp, target)
        touch(root)
    }

    /** 移动文件或文件夹到新路径，目标不能已存在，不能移入自身之内。 */
    fun moveEntry(id: String, path: String, target: String) {
        val root = projectRoot(id)
        val src = segments(path)
        val dst = segments(target)
        requireMovable(src)
        requireMovable(dst)
        requireNotInside(src, dst)
        val srcFile = resolveIn(root, src)
        if (!exists(srcFile)) throw ModStoreException("源不存在")
        val dstFile = resolveIn(root, dst)
        requireParentDir(root, dst)
        if (exists(dstFile)) throw ModStoreException("目标已存在")
        try {
            Files.move(srcFile.toPath(), dstFile.toPath())
        } catch (e: FileAlreadyExistsException) {
            throw ModStoreException("目标已存在")
        } catch (e: IOException) {
            throw ModStoreException("移动失败，请检查存储空间后重试")
        }
        touch(root)
    }

    /** 复制文件或文件夹（递归）到新路径，目标不能已存在，不能复制到自身之内。 */
    fun copyEntry(id: String, path: String, target: String) {
        val root = projectRoot(id)
        val src = segments(path)
        val dst = segments(target)
        requireMovable(src)
        requireMovable(dst)
        requireNotInside(src, dst)
        val srcFile = resolveIn(root, src)
        if (!exists(srcFile)) throw ModStoreException("源不存在")
        val dstFile = resolveIn(root, dst)
        requireParentDir(root, dst)
        if (exists(dstFile)) throw ModStoreException("目标已存在")
        if (srcFile.isDirectory) {
            if (!dstFile.mkdir()) throw ModStoreException("无法创建文件夹")
            try {
                copyTree(srcFile.toPath(), dstFile.toPath())
            } catch (e: Throwable) {
                deleteTree(dstFile.toPath())
                throw e
            }
        } else {
            copyFileNew(srcFile, dstFile)
        }
        touch(root)
    }

    /** 递归删除文件或文件夹，不能删除根目录或 mod-info.txt。 */
    fun deleteEntry(id: String, path: String) {
        val root = projectRoot(id)
        val segs = segments(path)
        requireMovable(segs)
        val file = resolveIn(root, segs)
        if (!exists(file)) throw ModStoreException("文件不存在")
        deleteTree(file.toPath())
        touch(root)
    }

    /**
     * 把项目递归打包为 ZIP（保留二进制与相对路径，不含保留的临时文件）。
     * 写完后不关闭 [output]，由调用方（UI）负责关闭。
     */
    fun export(id: String, output: OutputStream) {
        val root = projectRoot(id).toPath()
        val sink = object : FilterOutputStream(output) {
            override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
            override fun close() = flush()
        }
        ZipOutputStream(sink).use { zip ->
            Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (dir == root) return FileVisitResult.CONTINUE
                    if (attrs.isSymbolicLink) throw ModStoreException(SYMLINK_MESSAGE)
                    if (isReservedName(dir.fileName.toString())) return FileVisitResult.SKIP_SUBTREE
                    zip.putNextEntry(ZipEntry(relativeName(root, dir) + "/"))
                    zip.closeEntry()
                    return FileVisitResult.CONTINUE
                }

                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (attrs.isSymbolicLink) throw ModStoreException(SYMLINK_MESSAGE)
                    if (isReservedName(file.fileName.toString())) return FileVisitResult.CONTINUE
                    zip.putNextEntry(ZipEntry(relativeName(root, file)))
                    Files.newInputStream(file).use { it.copyTo(zip) }
                    zip.closeEntry()
                    return FileVisitResult.CONTINUE
                }
            })
        }
    }

    // ---------- 路径与校验 ----------

    private fun projectDir(id: String): File {
        if (!isValidId(id)) throw ModStoreException("非法的项目 ID")
        return File(rootDir, id)
    }

    /** 返回已存在的项目根目录；mod-info.txt 缺失视为项目不存在。 */
    private fun projectRoot(id: String): File {
        val dir = projectDir(id)
        if (!Files.isDirectory(dir.toPath(), LinkOption.NOFOLLOW_LINKS) ||
            !File(dir, MOD_INFO_NAME).isFile
        ) {
            throw ModStoreException("项目不存在或已被删除")
        }
        return dir
    }

    /** 把相对路径拆成段，拒绝越界与保留名。空串返回空列表（表示根目录）。 */
    private fun segments(path: String): List<String> {
        if (path.isEmpty()) return emptyList()
        if (path.startsWith("/") || path.endsWith("/") || path.contains('\\') || path.contains('\u0000')) {
            throw ModStoreException("路径不合法")
        }
        val parts = path.split('/')
        for (part in parts) {
            if (part.isEmpty() || part == "." || part == "..") throw ModStoreException("路径不合法")
            if (isReservedName(part)) throw ModStoreException("该名称为系统保留")
        }
        return parts
    }

    /** 逐级解析路径，任何一级是符号链接即拒绝；规范路径必须仍在项目根之下。 */
    private fun resolveIn(root: File, segs: List<String>): File {
        var current = root
        for (seg in segs) {
            current = File(current, seg)
            if (Files.isSymbolicLink(current.toPath())) throw ModStoreException(SYMLINK_MESSAGE)
        }
        val canonicalRoot = root.canonicalFile.toPath()
        if (!current.canonicalFile.toPath().startsWith(canonicalRoot)) {
            throw ModStoreException("路径越出项目目录")
        }
        return current
    }

    private fun requireNotRoot(segs: List<String>) {
        if (segs.isEmpty()) throw ModStoreException("不能操作项目根目录")
    }

    /** 移动、复制、删除的源与目标都不能是根目录或 mod-info.txt。 */
    private fun requireMovable(segs: List<String>) {
        requireNotRoot(segs)
        if (segs == listOf(MOD_INFO_NAME)) throw ModStoreException("mod-info.txt 受保护，不能移动、复制或删除")
    }

    /** 新建、导入时的目标不能是根目录或 mod-info.txt。 */
    private fun requireCreatable(segs: List<String>) {
        requireNotRoot(segs)
        if (segs == listOf(MOD_INFO_NAME)) throw ModStoreException("mod-info.txt 受保护，不能创建或覆盖")
    }

    private fun requireNotInside(src: List<String>, dst: List<String>) {
        if (dst.size >= src.size && dst.subList(0, src.size) == src) {
            throw ModStoreException("不能移动或复制到自身之内")
        }
    }

    private fun requireParentDir(root: File, segs: List<String>) {
        val parent = resolveIn(root, segs.dropLast(1))
        if (!Files.isDirectory(parent.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            throw ModStoreException("上级文件夹不存在")
        }
    }

    private fun exists(file: File): Boolean = Files.exists(file.toPath(), LinkOption.NOFOLLOW_LINKS)

    private fun touch(root: File) {
        File(root, MOD_INFO_NAME).setLastModified(System.currentTimeMillis())
    }

    // ---------- 读写 ----------

    private fun decodeStrict(bytes: ByteArray): String = try {
        UTF8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    } catch (e: CharacterCodingException) {
        throw ModStoreException("文件不是合法的 UTF-8 文本")
    }

    private fun encodeStrict(text: String): ByteArray {
        val buffer = try {
            UTF8.newEncoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .encode(CharBuffer.wrap(text))
        } catch (e: CharacterCodingException) {
            throw ModStoreException("文本不是合法的 UTF-8")
        }
        val bytes = ByteArray(buffer.remaining())
        buffer.get(bytes)
        if (bytes.size > MAX_TEXT_BYTES) throw ModStoreException("文本不能超过 1 MiB")
        return bytes
    }

    /** 在 [parent] 下写入保留临时文件，fsync 后返回；失败时删除临时文件。 */
    private fun stage(parent: File, write: (OutputStream) -> Unit): File {
        val tmp = File(parent, TEMP_PREFIX + UUID.randomUUID().toString())
        try {
            FileOutputStream(tmp).use { fos ->
                write(fos)
                fos.flush()
                fos.fd.sync()
            }
            return tmp
        } catch (e: Throwable) {
            tmp.delete()
            if (e is IOException) throw ModStoreException("保存失败，请检查存储空间后重试")
            throw e
        }
    }

    /** 用临时文件原子替换已存在的文件（或新建文件）。 */
    private fun replaceAtomically(target: File, bytes: ByteArray) {
        val tmp = stage(target.parentFile!!) { it.write(bytes) }
        try {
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
            throw ModStoreException("保存失败，请检查存储空间后重试")
        } finally {
            tmp.delete()
        }
    }

    /** 把临时文件提交为新条目：硬链接原子且目标已存在即失败，不会覆盖已有条目。 */
    private fun commitNew(tmp: File, target: File) {
        try {
            try {
                Files.createLink(target.toPath(), tmp.toPath())
            } catch (e: UnsupportedOperationException) {
                if (exists(target)) throw ModStoreException("已存在同名条目")
                Files.move(tmp.toPath(), target.toPath())
            }
        } catch (e: FileAlreadyExistsException) {
            throw ModStoreException("已存在同名条目")
        } catch (e: IOException) {
            throw ModStoreException("保存失败，请检查存储空间后重试")
        } finally {
            tmp.delete()
        }
    }

    private fun copyLimited(input: InputStream, out: OutputStream) {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            if (total > MAX_RESOURCE_BYTES) throw ModStoreException("资源不能超过 32 MiB")
            out.write(buffer, 0, n)
        }
    }

    private fun copyFileNew(src: File, dst: File) {
        if (src.length() > MAX_RESOURCE_BYTES) throw ModStoreException("资源不能超过 32 MiB")
        val tmp = stage(dst.parentFile!!) { out -> src.inputStream().use { copyLimited(it, out) } }
        commitNew(tmp, dst)
    }

    private fun copyTree(srcRoot: Path, dstRoot: Path) {
        Files.walkFileTree(srcRoot, object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                if (attrs.isSymbolicLink) throw ModStoreException(SYMLINK_MESSAGE)
                if (dir == srcRoot) return FileVisitResult.CONTINUE
                if (isReservedName(dir.fileName.toString())) return FileVisitResult.SKIP_SUBTREE
                Files.createDirectory(dstRoot.resolve(srcRoot.relativize(dir)))
                return FileVisitResult.CONTINUE
            }

            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                if (attrs.isSymbolicLink) throw ModStoreException(SYMLINK_MESSAGE)
                if (isReservedName(file.fileName.toString())) return FileVisitResult.CONTINUE
                copyFileNew(file.toFile(), dstRoot.resolve(srcRoot.relativize(file)).toFile())
                return FileVisitResult.CONTINUE
            }
        })
    }

    private fun deleteTree(path: Path) {
        Files.walkFileTree(path, object : SimpleFileVisitor<Path>() {
            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                Files.delete(file)
                return FileVisitResult.CONTINUE
            }

            override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                if (exc != null) throw exc
                Files.delete(dir)
                return FileVisitResult.CONTINUE
            }
        })
    }

    private fun relativeName(root: Path, path: Path): String =
        root.relativize(path).joinToString("/")

    companion object {
        const val MOD_INFO_NAME = "mod-info.txt"
        const val MAX_NAME_LENGTH = 40
        const val DEFAULT_TITLE = "未命名模组"

        /** 单个资源（文件）上限。 */
        const val MAX_RESOURCE_BYTES = 32L * 1024 * 1024

        /** 文本文件上限（UTF-8 字节数）。 */
        const val MAX_TEXT_BYTES = 1L * 1024 * 1024

        /** 系统保留的临时文件前缀，用户不能使用。 */
        const val TEMP_PREFIX = ".ms-tmp-"

        private const val LEGACY_TEMP_NAME = "mod-info.txt.tmp"
        private const val SYMLINK_MESSAGE = "不允许使用符号链接"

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

        /** 是否为系统保留的临时文件名（大小写不敏感）。 */
        fun isReservedName(name: String): Boolean {
            val lower = name.lowercase()
            return lower.startsWith(TEMP_PREFIX) || lower == LEGACY_TEMP_NAME
        }

        fun buildTemplate(title: String): String = "[mod]\ntitle=$title\ndescription=\n"

        /** 读取 [mod] 段的 title，缺失或为空时返回默认名称。 */
        fun parseTitle(text: String): String =
            ModFields.value(text, "title").trim().ifBlank { DEFAULT_TITLE }
    }
}
