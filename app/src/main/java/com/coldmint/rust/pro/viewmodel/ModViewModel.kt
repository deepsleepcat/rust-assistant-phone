package com.coldmint.rust.pro.viewmodel

import android.os.Environment
import com.coldmint.rust.core.ModClass
import com.coldmint.rust.core.debug.LogCat
import com.coldmint.rust.pro.base.BaseViewModel
import com.coldmint.rust.pro.tool.AppSettings
import java.io.File

/**
 * 模组ViewModel
 */
class ModViewModel : BaseViewModel() {

    /**
     * 模组列表加载结果。
     *
     * 权限不足、文件夹缺失和加载失败必须与“没有模组”区分开，
     * 避免在界面上把异常状态误标成空列表。
     */
    sealed class ModLoadResult {
        class Loaded(val modList: ArrayList<ModClass>) : ModLoadResult()
        object Empty : ModLoadResult()
        object PermissionDenied : ModLoadResult()
        object FolderMissing : ModLoadResult()
        object NotDirectory : ModLoadResult()
        class Failure(val error: Throwable? = null) : ModLoadResult()
    }

    /**
     * 加载模组
     * @param hasStorageAccess 调用方是否已获得读取外部存储的权限
     * @param appSpecificPaths 本应用专属的外部目录，这些目录不需要全盘访问权限
     */
    fun loadMod(
        hasStorageAccess: Boolean = true,
        appSpecificPaths: List<String> = emptyList()
    ): ModLoadResult {
        val key = "加载模组列表"
        val folderPath = AppSettings.getValue(
            AppSettings.Setting.ModFolder,
            Environment.getExternalStorageDirectory().absolutePath + "/rustedWarfare/units/"
        ).toString()
        if (folderPath.isBlank()) {
            LogCat.e(key, "模组文件夹路径为空。")
            return ModLoadResult.FolderMissing
        }
        val modFolder = File(folderPath)
        // 只有共享外部存储目录才需要全盘访问权限；应用专属目录（如 getExternalFilesDirs）
        // 在未创建或不可访问时不能误报为权限问题。
        val requiresStoragePermission =
            isSharedExternalStorage(modFolder, appSpecificPaths)
        if (!modFolder.exists()) {
            LogCat.e(key, "模组文件夹${modFolder}不存在。")
            return if (requiresStoragePermission && !hasStorageAccess) {
                ModLoadResult.PermissionDenied
            } else {
                ModLoadResult.FolderMissing
            }
        }
        if (!modFolder.isDirectory) {
            LogCat.e(key, "模组文件夹${modFolder}，不是文件夹。")
            return ModLoadResult.NotDirectory
        }
        val fileList = try {
            modFolder.listFiles()
        } catch (e: SecurityException) {
            LogCat.e(key, "没有权限读取模组文件夹${modFolder}：${e.message}")
            return if (requiresStoragePermission && !hasStorageAccess) {
                ModLoadResult.PermissionDenied
            } else {
                ModLoadResult.Failure(e)
            }
        } catch (e: Exception) {
            LogCat.e(key, "读取模组文件夹${modFolder}失败：${e.message}")
            return ModLoadResult.Failure(e)
        }
        if (fileList == null) {
            LogCat.e(key, "无法列出模组文件夹${modFolder}。")
            return if (requiresStoragePermission && !hasStorageAccess) {
                ModLoadResult.PermissionDenied
            } else {
                ModLoadResult.Failure()
            }
        }
        if (fileList.isEmpty()) {
            // 能成功列出空数组说明目录可访问，就是没有模组，不能报权限问题。
            LogCat.e(key, "模组文件夹${modFolder}，为空。")
            return ModLoadResult.Empty
        }

        return try {
            val arrayList = ArrayList<ModClass>()
            fileList.forEach {
                val isMod = ModClass.isMod(it)
                if (isMod) {
                    arrayList.add(ModClass(it))
                    LogCat.d(key, "已添加${it.absolutePath}。")
                } else {
                    LogCat.e(key, "${it.absolutePath} 不是模组。")
                }
            }
            if (arrayList.isEmpty()) {
                ModLoadResult.Empty
            } else {
                ModLoadResult.Loaded(arrayList)
            }
        } catch (e: Exception) {
            LogCat.e(key, "解析模组时出错：${e.message}")
            ModLoadResult.Failure(e)
        }
    }

    /**
     * 判断路径是否是需要全盘访问权限的共享外部存储目录。
     * 应用专属目录（getExternalFilesDirs 等）虽然也位于外部存储，但不需要该权限。
     */
    private fun isSharedExternalStorage(file: File, appSpecificPaths: List<String>): Boolean {
        if (!isUnderExternalStorage(file)) {
            return false
        }
        val path = file.absolutePath.trimEnd(File.separatorChar)
        return appSpecificPaths.none { containsPath(it, path) }
    }

    /**
     * 判断路径是否位于共享外部存储中。
     */
    private fun isUnderExternalStorage(file: File): Boolean {
        val externalRoot = Environment.getExternalStorageDirectory().absolutePath
        val path = file.absolutePath
        return path == externalRoot || path.startsWith(externalRoot + File.separator)
    }

    /**
     * 判断[path]是否等于[root]或位于[root]之下，用于排除应用专属目录。
     */
    private fun containsPath(root: String, path: String): Boolean {
        val normalizedRoot = root.trimEnd(File.separatorChar)
        return normalizedRoot.isNotEmpty() &&
                (path == normalizedRoot || path.startsWith(normalizedRoot + File.separator))
    }
}
