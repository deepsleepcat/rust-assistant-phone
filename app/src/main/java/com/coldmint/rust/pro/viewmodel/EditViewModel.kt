package com.coldmint.rust.pro.viewmodel

import android.app.Application
import android.os.Looper
import androidx.lifecycle.MutableLiveData
import com.coldmint.rust.core.*
import com.coldmint.rust.core.database.file.FileDataBase
import com.coldmint.rust.core.database.file.FileTable
import com.coldmint.rust.core.database.file.HistoryRecord
import com.coldmint.rust.core.interfaces.EnglishMode
import com.coldmint.rust.core.tool.FileOperator
import com.coldmint.rust.pro.base.BaseAndroidViewModel
import com.coldmint.rust.pro.livedata.OpenedSourceFileListLiveData
import com.coldmint.rust.pro.tool.AppSettings
import com.coldmint.rust.pro.tool.CompletionItemConverter
import com.coldmint.rust.pro.tool.GlobalMethod
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * 编辑器视图模型
 */
class EditViewModel(application: Application) : BaseAndroidViewModel(application), EnglishMode {

    val englishModeLiveData: MutableLiveData<Boolean> by lazy {
        MutableLiveData()
    }

    /**
     * 目标文件
     * 在右侧（找不到资源）选择文件时产生的目标文件
     */
    var targetFile: File? = null

    private val codeTranslate by lazy {
        val c = CodeTranslate(getApplication())
        c
    }

    /**
     * 模组类
     */
    var modClass: ModClass? = null

    /**
     * 错误信息回调
     */
    var memberErrorInfoFun: ((String) -> Unit)? = null

    /**
     * 是否正在复制文件
     */
    var processFiles = false

    /**
     * 是否需要检查自动保存
     */
    var needCheckAutoSave = true

    /**
     * 获取当前使用的apk包存放目录
     */
    @Suppress("unused")
    val apkFolder by lazy {
        GameSynchronizer.getPackAgeFolder(
            getApplication(), AppSettings.getValue(
                AppSettings.Setting.GamePackage,
                GlobalMethod.DEFAULT_GAME_PACKAGE
            )
        )
    }

    /**
     * 现在打开的文件路径
     */
    private var nowFilePath: String? = null

    /**
     * 设置当前打开的目录
     * @param path String
     */
    fun setNowOpenFilePath(path: String) {
        nowFilePath = path
    }

    /**
     * 获取现在打开的文件路径（调用之前请先打开文件[EditViewModel.openFile]，若未打开文件抛出异常）
     * @return String?
     */
    fun getNowOpenFilePath(): String {
/*        val temPath = nowFilePath
        return if (temPath == null) {
            ""
        } else {
            temPath
        }*/
        return nowFilePath ?: ""
    }


    val executorService: ExecutorService by lazy {
        Executors.newCachedThreadPool()
    }

    /**
     * 是否需要保存
     */
    val needSaveLiveData: MutableLiveData<Boolean> by lazy {
        MutableLiveData<Boolean>(false)
    }

    /**
     * 是否正在加载
     */
    val loadingLiveData: MutableLiveData<Boolean> by lazy {
        MutableLiveData<Boolean>()
    }


    /**
     * 打开的文件列表
     */
    val openedSourceFileListLiveData: OpenedSourceFileListLiveData by lazy {
        OpenedSourceFileListLiveData()
    }


    /**
     * 当前显示的代码
     */
    val codeLiveData: MutableLiveData<String> by lazy {
        MutableLiveData<String>()
    }

    /**
     * 编译文件
     * 编译前请检查文本是否更改[OpenedSourceFile.isChanged]
     * @param openedSourceFile OpenedSourceFile 打开的文件对象
     * @param codeCompilerListener CodeCompilerListener? 代码编译监听器
     */
    fun compilerFile(
        openedSourceFile: OpenedSourceFile,
        func: (String) -> Unit,
    ) {
        //外部修改检测（手机工程移植）：保存前比对磁盘基线，冲突时交由界面层决定。
        //compilerFile 是全部菜单保存动作的漏斗，检测放在这里保证各入口全覆盖。
        if (openedSourceFile.isExternallyModified()) {
            val conflictFun = externalConflictFun
            if (conflictFun != null) {
                conflictFun.invoke(openedSourceFile, {
                    reloadOpenedFile(openedSourceFile)
                }, {
                    doTranslateAndCall(openedSourceFile, func)
                })
                return
            }
        }
        doTranslateAndCall(openedSourceFile, func)
    }

    /**
     * 词典回译编辑器内容并回调（compilerFile 的实际动作；func 决定写盘方式）
     */
    private fun doTranslateAndCall(openedSourceFile: OpenedSourceFile, func: (String) -> Unit) {
        codeTranslate.setTranslate(false)
        codeTranslate.start(openedSourceFile.getEditText()) { success, data ->
            if (success) {
                func.invoke(data)
            } else {
                memberErrorInfoFun?.invoke(data)
            }
        }
    }

    /**
     * 关闭文件
     * @param openedSourceFile OpenedSourceFile
     */
    fun closeFile(openedSourceFile: OpenedSourceFile) {
        var index =
            openedSourceFileListLiveData.indexOf(openedSourceFile)
        index -= 1
        if (index > -1) {
            codeLiveData.value =
                openedSourceFileListLiveData.getOpenedSourceFile(
                    index
                ).getEditText()
            nowFilePath = openedSourceFile.file.absolutePath
        }
        openedSourceFileListLiveData.remove(openedSourceFile)
    }


    /**
     * 重载当前打开的文件
     */
    fun reloadCode() {
        executorService.submit {
            openedSourceFileListLiveData.value.forEach {
                if (it.file.absolutePath == getNowOpenFilePath()) {
                    val code = FileOperator.readFile(File(getNowOpenFilePath())) ?: return@submit
                    it.recordRawDisk(code)
                    it.setTranslation(code)
                    codeTranslate.setTranslate(true)
                    codeTranslate.start(code) { success, data ->
                        if (success) {
                            codeLiveData.postValue(data)
                            loadingLiveData.postValue(false)
                        } else {
                            //翻译失败
                            memberErrorInfoFun?.invoke(data)
                        }
                    }
                    return@submit
                }
            }
        }
    }

    /**
     * 打开文件
     * 打开文件到编辑器内
     * @param path String
     */
    fun openFile(path: String) {
        executorService.submit {
            val code = FileOperator.readFile(File(path)) ?: return@submit
            codeTranslate.setTranslate(true)
            codeTranslate.start(code) { success, data ->
                if (success) {
                    CompletionItemConverter.setSourceFilePath(path)
                    val openedSourceFile = OpenedSourceFile(path)
                    openedSourceFile.recordRawDisk(code)
                    openedSourceFile.setTranslation(data)
                    val index = openedSourceFileListLiveData.add(openedSourceFile)
                    if (index == -1) {
                        nowFilePath = path
                        codeLiveData.postValue(data)
                        addHistoryRecord(SourceFile(File(path)))
                    } else {
                        val oldOpenedSourceFile =
                            openedSourceFileListLiveData.getOpenedSourceFile(index)
                        //如果不是当前打开的文件
                        if (nowFilePath != oldOpenedSourceFile.file.absolutePath) {
                            nowFilePath = oldOpenedSourceFile.file.absolutePath
                            codeLiveData.postValue(oldOpenedSourceFile.getEditText())
                            openedSourceFileListLiveData.refresh()
                        }
                    }
                    loadingLiveData.postValue(false)
                } else {
                    memberErrorInfoFun?.invoke(data)
                }
            }
        }
    }

    /**
     * 获取与模组关联的文件数据库对象
     * @return FileDataBase?
     */
    private fun getFileDataBase(): FileDataBase? {
        val temModClass = modClass
        return if (temModClass == null) {
            null
        } else {
            FileDataBase.getInstance(getApplication(), temModClass.modName)
        }
    }


    /**
     * 检查多文件是否需要保存
     * @param selectedIndex Int
     * @param text String
     */
    fun checkFilesIfNeedSave(selectedIndex: Int, text: String): Boolean {
        var need = false
        openedSourceFileListLiveData.value.forEachIndexed { index, openedSourceFile ->
            need = if (index == selectedIndex) {
                openedSourceFile.isChanged(text)
            } else {
                openedSourceFile.isNeedSave()
            }
            if (need) {
                return@forEachIndexed
            }
        }
        needSaveLiveData.value = need
        return need
    }


    /**
     *检查当前文件是否需要保存
     * @param selectedIndex Int
     * @param text String
     * @return Boolean
     */
    fun checkOneFileIfNeedSave(selectedIndex: Int, text: String): Boolean {
        val openedSourceFile = openedSourceFileListLiveData.value[selectedIndex]
        return openedSourceFile.isChanged(text)
    }


    /**
     * 移除文件在数据库内
     * @param file File
     */
    fun removeFileInDataBase(file: File) {
        executorService.submit {
            val fileDataBase = getFileDataBase() ?: return@submit
            fileDataBase.getFileInfoDao()
                .delete(
                    FileTable(
                        file.absolutePath,
                        FileOperator.getPrefixName(file),
                        FileOperator.getMD5(file) ?: "",
                        FileOperator.getFileType(file)
                    )
                )
        }
    }

    /**
     * 添加文件在数据库内
     * @param file File
     */
    fun addFileInDataBase(file: File) {
        executorService.submit {
            val fileDataBase = getFileDataBase() ?: return@submit
            val oldFileTable = fileDataBase.getFileInfoDao().findFileInfoByPath(file.absolutePath)
            val newFileTable = FileTable(
                file.absolutePath,
                FileOperator.getPrefixName(file),
                FileOperator.getMD5(file) ?: "",
                FileOperator.getFileType(file)
            )
            if (oldFileTable == null) {
                fileDataBase.getFileInfoDao().insert(newFileTable)
            } else {
                fileDataBase.getFileInfoDao().update(newFileTable)
            }
        }
    }

    /**
     * 外部冲突回调（保存前检测到磁盘被外部修改时触发；由界面层设置，
     * 弹「重新载入/仍然覆盖」对话框。onReload = 丢弃本地修改从磁盘重载；
     * onOverwrite = 继续保存覆盖磁盘）。
     */
    var externalConflictFun: ((openedSourceFile: OpenedSourceFile, onReload: () -> Unit, onOverwrite: () -> Unit) -> Unit)? = null

    /**
     * 保存单个文件（保存前先检测外部修改，冲突时交由界面层决定）
     * @param openedSourceFile OpenedSourceFile
     */
    fun saveOneFile(openedSourceFile: OpenedSourceFile) {
        compilerFile(openedSourceFile) { code ->
            openedSourceFile.save(code)
        }
    }

    /**
     * 丢弃本地修改并从磁盘重载（外部冲突选「重新载入」）
     */
    fun reloadOpenedFile(openedSourceFile: OpenedSourceFile) {
        executorService.submit {
            val code = FileOperator.readFile(openedSourceFile.file) ?: return@submit
            openedSourceFile.discardTemp()
            openedSourceFile.recordRawDisk(code)
            codeTranslate.setTranslate(true)
            codeTranslate.start(code) { success, data ->
                if (success) {
                    openedSourceFile.setTranslation(data)
                    if (openedSourceFile.file.absolutePath == getNowOpenFilePath()) {
                        codeLiveData.postValue(data)
                    }
                } else {
                    memberErrorInfoFun?.invoke(data)
                }
            }
        }
    }


    /**
     * 保存所有文件方法，内部会自动检查是否需要保存
     * @param selectedIndex Int 当前打开的文件位置
     * @param text String 当前编辑框内文本
     * @param funSaveOK 当需要保存，并且保存完成调用的函数
     */
    fun saveAllFile(selectedIndex: Int, text: String, funSaveOK: () -> Unit) {
        //是否需要保存
        var needSave = false
        //首个外部冲突文件（冲突时逐个弹窗处理，非冲突文件正常保存）
        var conflictFile: OpenedSourceFile? = null
        openedSourceFileListLiveData.value.forEachIndexed { index, openedSourceFile ->
            val needSaveThis =
                (index == selectedIndex && openedSourceFile.isChanged(text)) ||
                    (index != selectedIndex && openedSourceFile.isNeedSave())
            if (!needSaveThis) return@forEachIndexed
            needSave = true
            if (conflictFile == null && openedSourceFile.isExternallyModified()) {
                conflictFile = openedSourceFile
                return@forEachIndexed
            }
            doTranslateAndCall(openedSourceFile) { openedSourceFile.save(it) }
        }
        //存在外部冲突：弹窗决定重新载入或覆盖，处理完再跑一遍剩余文件的保存
        val conflicted = conflictFile
        if (conflicted != null) {
            val conflictFun = externalConflictFun
            if (conflictFun != null) {
                conflictFun.invoke(conflicted, {
                    reloadOpenedFile(conflicted)
                    saveAllFile(selectedIndex, text, funSaveOK)
                }, {
                    doTranslateAndCall(conflicted) { conflicted.save(it) }
                    saveAllFile(selectedIndex, text, funSaveOK)
                })
                return
            }
        }
        //当真正保存了调用
        if (needSave) {
            funSaveOK.invoke()
        }
    }


    /**
     * 添加或更新历史记录
     * @param file SourceFile
     */
    private fun addHistoryRecord(file: SourceFile) {
        val funData: () -> Unit = {
            val fileDataBase = getFileDataBase()
            if (fileDataBase != null) {
                val path = file.file.absolutePath
                val name = file.getName(
                    AppSettings.getValue(
                        AppSettings.Setting.AppLanguage,
                        Locale.getDefault().language
                    )
                ) + " (" + file.file.name + ")"
                val formatter = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
                val historyDao = fileDataBase.getHistoryDao()
                val newHistoryRecord = HistoryRecord(
                    path,
                    name,
                    formatter.format(System.currentTimeMillis())
                )
                if (historyDao.findHistoryByPath(path) == null) {
                    historyDao.insert(
                        newHistoryRecord
                    )
                } else {
                    historyDao.update(newHistoryRecord)
                }
            }
        }
        if (Looper.getMainLooper() == Looper.myLooper()) {
            executorService.submit {
                funData.invoke()
            }
        } else {
            funData.invoke()
        }
    }


    /**
     * 加载数据
     */
    fun loadData() {
        val english = AppSettings
            .getValue(AppSettings.Setting.EnglishEditingMode, false)
        setEnglish(english)
    }

    override fun isEnglishMode(): Boolean {
        return englishModeLiveData.value ?: false
    }

    override fun setEnglish(englishMode: Boolean) {
        codeTranslate.setEnglishMode(englishMode)
        englishModeLiveData.value = englishMode
    }

}