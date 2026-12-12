package com.coldmint.rust.pro.viewmodel

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CountDownTimer
import android.os.Environment
import android.provider.Settings
import android.util.Log
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.MutableLiveData
import com.coldmint.rust.core.CompressionManager
import com.coldmint.rust.core.DataSet
import com.coldmint.rust.core.dataBean.LoginRequestData
import com.coldmint.rust.core.dataBean.user.ActivationInfo
import com.coldmint.rust.core.dataBean.user.SocialInfoData
import com.coldmint.rust.core.dataBean.user.UserData
import com.coldmint.rust.core.database.code.CodeDataBase
import com.coldmint.rust.core.debug.LogCat
import com.coldmint.rust.core.interfaces.ApiCallBack
import com.coldmint.rust.core.interfaces.UnzipListener
import com.coldmint.rust.core.tool.AppOperator
import com.coldmint.rust.core.tool.DebugHelper
import com.coldmint.rust.core.tool.FileOperator
import com.coldmint.rust.core.web.ServerConfiguration
import com.coldmint.rust.core.web.User
import com.coldmint.rust.pro.*
import com.coldmint.rust.pro.base.BaseAndroidViewModel
import com.coldmint.rust.pro.tool.AppSettings
import com.coldmint.rust.pro.tool.BookmarkManager
import com.coldmint.rust.pro.tool.CompletionItemConverter
import com.coldmint.rust.pro.tool.GlobalMethod
import com.google.android.material.color.DynamicColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import java.util.*
import java.util.concurrent.Executors
import java.util.zip.ZipEntry


/**
 * 启动事件初始化视图模型
 * @constructor
 */
class StartViewModel(application: Application) : BaseAndroidViewModel(application) {

    //数据集兜底加载等后台 Room 操作
    private val executorService = Executors.newSingleThreadExecutor()

    /**
     * 签名错误的LiveData
     */
    val signatureErrorLiveData by lazy {
        MutableLiveData<Boolean>(false)
    }

    /**
     * 用户数据的LiveData
     */
    val userLiveData by lazy {
        MutableLiveData<ActivationInfo>()
    }

    /**
     * 是否需要登录的LiveData
     */
    val needLoginLiveData by lazy {
        MutableLiveData<Boolean>(false)
    }

    /**
     * 表示此应用是否已激活
     */
    val isActivationLiveData by lazy {
        MutableLiveData(false)
    }


    /**
     * 用户信息验证错误LiveData
     */
    val verifyErrorMsgLiveData by lazy {
        MutableLiveData("")
    }

    /**
     * 数据集消息
     */
    val dataSetMsgLiveData by lazy {
        MutableLiveData("")
    }

    private val context: Context by lazy {
        getApplication()
    }


    /**
     * 初始化全部数据
     */
    fun initAllData() {
        //初始化语言
        initLanguage()
        //加载夜间模式设置
        loadNightMode()
        //检查签名是否错误
        if (checkSignature()) {
            return
        }
        //初始化设置
        initSetting()
        //初始化资源
        initRes()
        //初始化书签
        initBookmark()
        //验证用户信息
        verifyingUserInfo()
        CompletionItemConverter.init(getApplication())

    }


    /**
     * 验证用户信息
     */
    fun verifyingUserInfo() {
        val status = AppSettings.getValue(AppSettings.Setting.LoginStatus, false)
        if (!status) {
            needLoginLiveData.value = true
            return
        }
        //验证登录
        val token = AppSettings.getValue(AppSettings.Setting.Token, "")
        if (token.isBlank()) {
            needLoginLiveData.value = true
        } else {
            User.getUserActivationInfo(token, object : ApiCallBack<ActivationInfo> {
                override fun onFailure(e: Exception) {
                    val localTime = AppSettings.getValue(
                        AppSettings.Setting.ExpirationTime,
                        0.toLong()
                    )
                    if (localTime == (-2).toLong()) {
                        isActivationLiveData.value = true
                    } else {
                        val nowTime = System.currentTimeMillis()
                        //本地时间大于当前时间 激活
                        isActivationLiveData.value = localTime > nowTime
                    }
                }


                override fun onResponse(activationInfo: ActivationInfo) {
                    if (activationInfo.code == ServerConfiguration.Success_Code) {
                        userLiveData.value = activationInfo
                        //更新本地激活时间
                        val expirationTime = activationInfo.data.expirationTime
                        val time = ServerConfiguration.toLongTime(expirationTime)
                        AppSettings.forceSetValue(
                            AppSettings.Setting.ExpirationTime,
                            time
                        )
                        isActivationLiveData.value = activationInfo.data.activation
                    } else {
//                        用户登录失败
                        verifyErrorMsgLiveData.value = activationInfo.message
                        LogCat.d("验证失败", activationInfo.message)
                    }
                }
            })
        }
    }


    /**
     * 初始化设置
     */
    private fun initSetting() {
        AppSettings.initSetting(AppSettings.Setting.AppLanguage, Locale.getDefault().language)
        AppSettings.initSetting(AppSettings.Setting.DeveloperMode, false)
        AppSettings.initSetting(
            AppSettings.Setting.DatabaseDirectory,
            context.filesDir.absolutePath + "/databases/"
        )
        AppSettings.initSetting(
            AppSettings.Setting.TemplateDirectory,
            context.filesDir.absolutePath + "/template/"
        )
        AppSettings.initSetting(AppSettings.Setting.CustomSymbol, "[],:='*_$%@#{}()")
        AppSettings.initSetting(AppSettings.Setting.AutoCreateNomedia, true)
        AppSettings.initSetting(AppSettings.Setting.OnlyLoadConantLanguageTemple, true)
        AppSettings.initSetting(AppSettings.Setting.NightMode, isNightMode())
        AppSettings.initSetting(
            AppSettings.Setting.GamePackage,
            GlobalMethod.DEFAULT_GAME_PACKAGE
        )
        AppSettings.initSetting(AppSettings.Setting.KeepRwmodFile, true)
        AppSettings.initSetting(AppSettings.Setting.RecoveryStationFileSaveDays, 7)
        AppSettings.initSetting(AppSettings.Setting.EnableRecoveryStation, true)
        AppSettings.initSetting(AppSettings.Setting.UseMobileNetwork, false)
        AppSettings.initSetting(AppSettings.Setting.ExperiencePlan, true)
        AppSettings.initSetting(
            AppSettings.Setting.RecoveryStationFolder,
            context.filesDir.absolutePath + "/backup/"
        )
        AppSettings.initSetting(
            AppSettings.Setting.PackDirectory,
            AppSettings.dataRootDirectory + "/bin/"
        )
        AppSettings.initSetting(AppSettings.Setting.IndependentFolder, true)
        AppSettings.initSetting(AppSettings.Setting.IdentifiersPromptNumber, 40)
        AppSettings.initSetting(AppSettings.Setting.UseJetBrainsMonoFont, true)
        AppSettings.initSetting(AppSettings.Setting.AppID, UUID.randomUUID().toString())
        AppSettings.initSetting(AppSettings.Setting.CheckBetaUpdate, false)
        AppSettings.initSetting(AppSettings.Setting.SetGameStorage, false)
        AppSettings.initSetting(AppSettings.Setting.ShareTip, true)
        AppSettings.initSetting(AppSettings.Setting.EnglishEditingMode, false)
        AppSettings.initSetting(AppSettings.Setting.NightModeFollowSystem, true)
        //原作者社区服务器已关停，默认不再以社区页作为启动页（设置里可自行开启）
        AppSettings.initSetting(AppSettings.Setting.UseTheCommunityAsTheLaunchPage, false)
        AppSettings.initSetting(AppSettings.Setting.SimpleDisplayOfAutoCompleteMenu, true)
        AppSettings.initSetting(
            AppSettings.Setting.ServerAddress,
            ServerConfiguration.defaultIp
        )
        ServerConfiguration.website =
            AppSettings.getValue(
                AppSettings.Setting.ServerAddress,
                ServerConfiguration.defaultIp
            )
        AppSettings.initSetting(
            AppSettings.Setting.MapFolder,
            Environment.getExternalStorageDirectory().absolutePath + "/rustedWarfare/maps/"
        )
        AppSettings.initSetting(
            AppSettings.Setting.ModFolder,
            Environment.getExternalStorageDirectory().absolutePath + "/rustedWarfare/units/"
        )
        AppSettings.initSetting(AppSettings.Setting.AutoSave, true)
        AppSettings.initSetting(AppSettings.Setting.AgreePolicy, false)
        AppSettings.initSetting(AppSettings.Setting.LoginStatus, false)
        AppSettings.initSetting(
            AppSettings.Setting.FileSortType,
            context.getString(R.string.setting_file_list_action_sort_by_name)
        )
        //如果启用动态颜色
        AppSettings.initSetting(
            AppSettings.Setting.DynamicColor,
            DynamicColors.isDynamicColorAvailable()
        )
        //如果是安卓12或更低，那么默认启用。安卓13默认关闭
        AppSettings.initSetting(AppSettings.Setting.ClipboardCue,Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2)
        AppSettings.initSetting(AppSettings.Setting.KeywordColor, "#2196f3")
        AppSettings.initSetting(AppSettings.Setting.SectionColor, "#e91e63")
        AppSettings.initSetting(AppSettings.Setting.TextColor, "#212121")
        AppSettings.initSetting(AppSettings.Setting.AnnotationColor, "#4caf50")

        AppSettings.initSetting(AppSettings.Setting.KeywordColorDark, "#2196f3")
        AppSettings.initSetting(AppSettings.Setting.SectionColorDark, "#e91e63")
        AppSettings.initSetting(AppSettings.Setting.TextColorDark, "#eeeeee")
        AppSettings.initSetting(AppSettings.Setting.AnnotationColorDark, "#4caf50")
        AppSettings.initSetting(AppSettings.Setting.CodeEditBackGroundEnable, false)
        AppSettings.initSetting(AppSettings.Setting.BlurTransformationValue, 1)
        AppSettings.initSetting(AppSettings.Setting.CodeEditBackGroundPath, "")
        AppSettings.initSetting(AppSettings.Setting.SourceFileType, "ini,template,txt")

    }


    /**
     * 解压数据集
     * @param resFileName String
     * @param useDataSet Boolean
     * @param forceLoad Boolean 数据集目录是新建时必须加载词典库（手机工程修复：
     * 原逻辑以「DatabasePath 键是否首次设置」做门控，键残留而 Room 库为空时
     * 永远不会加载，导致词典/对照面板/语义检查全部查不到数据）
     */
    private fun unzipDataSet(resFileName: String, useDataSet: Boolean = false, forceLoad: Boolean = false) {
        val cacheFile = File(context.cacheDir.toString() + "/system/" + resFileName)
        val prefixName = FileOperator.getPrefixName(resFileName)
        val cacheFolder =
            File(context.cacheDir.toString() + "/system/" + prefixName)
        FileOperator.outputResourceFile(context, resFileName, cacheFile)
        val databaseFolder = File(
            AppSettings.getValue(
                AppSettings.Setting.DatabaseDirectory,
                context.filesDir.absolutePath + "/databases/"
            ) + prefixName
        )
        val updateDataSet: (File) -> Unit = {
            CompressionManager.instance.unzip(
                cacheFile,
                it,
                object : UnzipListener {
                    override fun whenUnzipFile(zipEntry: ZipEntry, file: File): Boolean {
                        return true
                    }

                    override fun whenUnzipFolder(zipEntry: ZipEntry, folder: File): Boolean {
                        return true
                    }

                    override fun whenUnzipComplete(result: Boolean) {
                        if (useDataSet) {
                            val init = AppSettings.initSetting(
                                AppSettings.Setting.DatabasePath,
                                databaseFolder.absolutePath
                            )
                            if (init || forceLoad) {
                                DebugHelper.printLog("加载数据集", "已初始化加载" + databaseFolder)
                                var codeDataBase = CodeDataBase.getInstance(context)
                                codeDataBase.loadDataSet(
                                    DataSet(databaseFolder),
                                    CodeDataBase.ReadMode.Copy
                                )
                            } else {
                                DebugHelper.printLog("加载数据集", "无法二次加载" + databaseFolder)
                            }
                        } else {
                            DebugHelper.printLog("加载数据集", "已解压" + databaseFolder + "但不使用。")
                        }
                    }

                })
        }

        if (databaseFolder.exists()) {
            DebugHelper.printLog("加载数据集", "目录已存在，进入更新检查分支:" + databaseFolder)
            updateDataSet.invoke(cacheFolder)
            val oldDataSet = DataSet(databaseFolder)
            val newDataSet = DataSet(cacheFolder)
            val update = oldDataSet.update(newDataSet)
            if (update) {
                dataSetMsgLiveData.value = context.getString(R.string.dataset_update_ok)
            }
            //兜底（手机工程修复）：Room 词典表为空（数据集路径曾经损坏导致灌库失败等）
            //时重新灌库，否则词典/对照面板/语义检查全部查不到数据。
            //Room 查询必须离开主线程
            if (useDataSet) {
                executorService.submit {
                    DebugHelper.printLog("加载数据集", "兜底检查开始")
                    try {
                        val tableEmpty =
                            CodeDataBase.getInstance(context).getCodeDao().getAll().isEmpty()
                        DebugHelper.printLog("加载数据集", "词典表为空:$tableEmpty")
                        if (tableEmpty) {
                            DebugHelper.printLog(
                                "加载数据集",
                                "检测到词典表为空，重新加载" + databaseFolder
                            )
                            CodeDataBase.getInstance(context).loadDataSet(
                                DataSet(databaseFolder),
                                CodeDataBase.ReadMode.Copy
                            )
                        }
                    } catch (e: Exception) {
                        DebugHelper.printLog("加载数据集", "词典表检查失败:" + e.message)
                    }
                }
            }
        } else {
            //数据集目录是新建的：无论 DatabasePath 键状态如何都必须加载词典库
            DebugHelper.printLog("加载数据集", "目录不存在，解压新数据集并强制加载")
            updateDataSet.invoke(databaseFolder)
        }
    }

    /**
     * 初始化资源
     */
    private fun initRes() {
        try {
//            val language = Locale.getDefault().language
//            DebugHelper.printLog("初始化资源", "语言" + language)
            initDataSetSync()

            val defaultValues = File(context.filesDir.absolutePath + "/values.json")
            if (!defaultValues.exists()) {
                FileOperator.outputResourceFile(
                    context,
                    "defaultValueType.json",
                    defaultValues
                )
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        importingTemplatePackage("baseTemplate_phone_v1.0.rp")
    }

    /**
     * 同步初始化词典数据集（手机工程重写，替代 unzipDataSet 的异步流程）：
     * 原「异步解压 + DatabasePath 键门控 + cacheFolder 版本对比」存在多处竞态
     * （缓存未解压完即对比、键残留而库空时永不加载），导致词典为空且无任何报错。
     * 新流程全部同步执行：
     * 1. 解压 assets 数据集到缓存（同步）；
     * 2. 缓存清单版本 > 已安装版本 → 拷贝覆盖数据集目录；
     * 3. Room 词典表为空（首装/异常/路径损坏）→ loadDataSet(Copy) 灌库。
     */
    private fun initDataSetSync() {
        executorService.submit {
            try {
                val resFileName = "dataBase_phone_v1.0.rdb"
                val prefixName = FileOperator.getPrefixName(resFileName)
                val cacheFile = File(context.cacheDir.toString() + "/system/" + resFileName)
                val cacheFolder = File(context.cacheDir.toString() + "/system/" + prefixName)
                FileOperator.outputResourceFile(context, resFileName, cacheFile)
                //同步解压到缓存（删旧避免残留）
                FileOperator.delete_files(cacheFolder)
                java.util.zip.ZipFile(cacheFile).use { zip ->
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val entry = entries.nextElement()
                        val target = File(cacheFolder, entry.name)
                        if (entry.isDirectory) {
                            target.mkdirs()
                            continue
                        }
                        target.parentFile?.mkdirs()
                        zip.getInputStream(entry).use { input ->
                            target.outputStream().use { output -> input.copyTo(output) }
                        }
                    }
                }
                val newManifest = DataSet(cacheFolder).getDataBaseManifest()
                val newVersion = newManifest?.versionNumber ?: 0

                val databaseFolder = File(
                    AppSettings.getValue(
                        AppSettings.Setting.DatabaseDirectory,
                        context.filesDir.absolutePath + "/databases/"
                    ) + prefixName
                )
                val oldManifest = DataSet(databaseFolder).getDataBaseManifest()
                val oldVersion = oldManifest?.versionNumber ?: 0

                val needCopy = !databaseFolder.exists() || newVersion > oldVersion
                if (needCopy) {
                    DebugHelper.printLog(
                        "加载数据集",
                        "同步更新数据集（新版本:$newVersion 旧版本:$oldVersion）→ " + databaseFolder
                    )
                    FileOperator.delete_files(databaseFolder)
                    databaseFolder.mkdirs()
                    FileOperator.copyFiles(cacheFolder, databaseFolder)
                }

                val tableEmpty =
                    CodeDataBase.getInstance(context).getCodeDao().getAll().isEmpty()
                if (tableEmpty) {
                    DebugHelper.printLog(
                        "加载数据集",
                        "词典表为空，灌库:" + databaseFolder
                    )
                    CodeDataBase.getInstance(context).loadDataSet(
                        DataSet(databaseFolder),
                        CodeDataBase.ReadMode.Copy
                    )
                } else {
                    DebugHelper.printLog("加载数据集", "词典已就绪，跳过灌库。")
                }
            } catch (e: Exception) {
                DebugHelper.printLog("加载数据集", "同步初始化失败:" + e.message)
            }
        }
    }


    /**
     * 导入内置的模板包文件
     * @param fileName String
     */
    private fun importingTemplatePackage(fileName: String) {
        val defaultTemplate = File(
            AppSettings.getValue(
                AppSettings.Setting.TemplateDirectory,
                context.filesDir.absolutePath + "/template/"
            ).toString() + FileOperator.getPrefixName(fileName)
        )
        if (!defaultTemplate.exists()) {
            val cacheFile = File(context.cacheDir.toString() + "/System/" + fileName)
            if (!cacheFile.exists()) {
                FileOperator.outputResourceFile(context, fileName, cacheFile)
            }
            CompressionManager.instance.unzip(
                cacheFile,
                defaultTemplate,
                object : UnzipListener {
                    override fun whenUnzipFile(zipEntry: ZipEntry, file: File): Boolean {
                        return true
                    }

                    override fun whenUnzipFolder(zipEntry: ZipEntry, folder: File): Boolean {
                        return true
                    }


                    override fun whenUnzipComplete(result: Boolean) {
                        FileOperator.delete_files(cacheFile)
                    }
                })
        }
    }

    //初始化书签
    private fun initBookmark() {
        val bookmarkManager = BookmarkManager(context)
        if (!bookmarkManager.load()) {
            bookmarkManager.addBookmark(
                Environment.getExternalStorageDirectory().absolutePath + "/rustAssistant",
                context.getString(R.string.app_name)
            )
            bookmarkManager.addBookmark(
                Environment.getExternalStorageDirectory().absolutePath + "/rustedWarfare/units",
                context.getString(R.string.unit_directory)
            )
            bookmarkManager.save()
        }
    }


    /**
     * 检查签名是否有错误
     */
    private fun checkSignature(): Boolean {
        val key = "签名检查"
        val sign = AppOperator.getSignature(context)
        if (BuildConfig.DEBUG) {
            //是测试模式
            if (GlobalMethod.DEBUG_SIGN != sign) {
                LogCat.e(key, "测试打包，签名检查错误" + sign + "不是合法的签名。")
                signatureErrorLiveData.value = true
            } else {
                LogCat.d(key, "测试打包，签名合法。")
                signatureErrorLiveData.value = false
            }
        } else {
            if (GlobalMethod.RELEASE_SIGN != sign) {
                signatureErrorLiveData.value = true
                LogCat.e(key, "正式打包，签名检查错误" + sign + "不是合法的签名。")
            } else {
                LogCat.d(key, "正式打包，签名合法。")
                signatureErrorLiveData.value = false
            }
        }
        return signatureErrorLiveData.value ?: true
    }

    /**
     * 初始化语言设置
     */
    private fun initLanguage() {
        val defaultLanguage = Locale.getDefault().language
        val language = AppSettings.getValue(AppSettings.Setting.AppLanguage, defaultLanguage)
        if (language != defaultLanguage) {
            AppSettings.setLanguage(language)
        }
    }


    /**
     * 加载夜间设置
     */
    private fun loadNightMode() {
        val followSystem = AppSettings.getValue(AppSettings.Setting.NightModeFollowSystem, true)
        if (followSystem) {
            //清除进程内可能残留的手动模式，否则“跟随系统”要等下次启动才生效
            AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
            //切回跟随后再同步本地设置，NightMode 作为实际生效值供编辑器配色使用
            AppSettings.setValue(AppSettings.Setting.NightMode, isNightMode())
        } else {
            val night = AppSettings.getValue(AppSettings.Setting.NightMode, false)
            if (night) {
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
            } else {
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO)
            }
        }
    }

    /**
     * 是否为深色模式
     * 读取 Application 配置；调用前已切回跟随系统时，此值即系统状态
     * @return Boolean
     */
    private fun isNightMode(): Boolean {
        return when (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) {
            Configuration.UI_MODE_NIGHT_YES -> true
            else -> false
        }
    }

}