package com.coldmint.rust.pro.fragments

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.os.*
import android.view.LayoutInflater
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import com.bumptech.glide.Glide
import com.coldmint.rust.core.ModClass
import com.coldmint.rust.core.dataBean.ModConfigurationData
import com.coldmint.rust.core.tool.FileOperator
import com.coldmint.rust.pro.R
import com.coldmint.rust.pro.adapters.ModActionAdapter
import com.coldmint.rust.pro.adapters.ModAdapter
import com.coldmint.rust.pro.base.BaseFragment
import com.coldmint.rust.pro.databinding.ModDialogBinding
import com.coldmint.rust.pro.databinding.FragmentModBinding
import com.coldmint.rust.pro.databinding.ModListItemBinding
import com.coldmint.rust.pro.tool.AppSettings
import com.coldmint.rust.pro.tool.GlobalMethod
import com.coldmint.rust.pro.ui.StableLinearLayoutManager
import com.coldmint.rust.pro.viewmodel.ModViewModel
import com.coldmint.rust.pro.viewmodel.ModViewModel.ModLoadResult
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import me.zhanghai.android.fastscroll.FastScrollerBuilder
import java.io.File

class ModFragment : BaseFragment<FragmentModBinding>() {
    val viewModel: ModViewModel by lazy {
        ModViewModel()
    }
    lateinit var modAdapter: ModAdapter
    private val handler = Handler(Looper.getMainLooper())
    private var loadJob: Job? = null
    private var loadGeneration = 0
    val needRecycling by lazy {
        if (GlobalMethod.isActive) {
            AppSettings.getValue(
                AppSettings.Setting.EnableRecoveryStation,
                true
            )
        } else {
            false
        }
    }

    /**
     * 删除文件
     * @param handler Handler
     * @param modClass ModClass
     */
    fun delFile(
        handler: Handler,
        modClass: ModClass,
        index: Int? = null
    ) {
        val scope = CoroutineScope(Job())
        scope.launch {
            val targetFile = modClass.modFile
            val errorFolder =
                File(AppSettings.dataRootDirectory + "/modErrorReport/" + modClass.modName)
            if (errorFolder.exists()) {
                FileOperator.delete_files(errorFolder)
            }
            val dataBasePath = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                requireActivity().applicationContext.dataDir.absolutePath + "/databases/"
            } else {
                FileOperator.getSuperDirectory(
                    requireContext().cacheDir
                ) + "/databases/"
            }
            val name = modClass.modName
            val file = File(dataBasePath + name)
            val shmFile = File(dataBasePath + name + "-shm")
            val walFile = File(dataBasePath + name + "-wal")
            file.delete()
            shmFile.delete()
            walFile.delete()
            if (needRecycling) {
                var result = false
                val removePath: String
                val removeFile: File
                if (targetFile.isDirectory) {
                    removePath = AppSettings.getValue(
                        AppSettings.Setting.RecoveryStationFolder,
                        requireContext().filesDir.absolutePath + "/backup/"
                    ).toString() + targetFile.name + "/"
                    removeFile = File(removePath)
                    if (!removeFile.exists()) {
                        removeFile.mkdirs()
                    }
                } else {
                    removePath = AppSettings.getValue(
                        AppSettings.Setting.RecoveryStationFolder,
                        requireContext().filesDir.absolutePath + "/backup/"
                    ).toString() + targetFile.name
                    removeFile = File(removePath)
                }
                if (removeFile.exists()) {
                    FileOperator.delete_files(removeFile)
                }
                handler.post {
                    Snackbar.make(
                        viewBinding.modList,
                        String.format(
                            getString(R.string.recoverying_prompt),
                            modClass.modName
                        ),
                        Snackbar.LENGTH_INDEFINITE
                    ).show()
                }
                result = FileOperator.removeFiles(targetFile, removeFile)
                if (result) {
                    handler.post {
                        Snackbar.make(
                            viewBinding.modList,
                            String.format(
                                requireContext().getString(R.string.recovery_prompt),
                                modClass.modName
                            ),
                            Snackbar.LENGTH_SHORT
                        ).show()
                        if (index != null) {
                            modAdapter.removeItem(index)
                            showEmptyStateIfNeeded()
                        }
                    }
                } else {
                    handler.post {
                        Snackbar.make(
                            viewBinding.modList,
                            getString(R.string.cut_failed),
                            Snackbar.LENGTH_SHORT
                        ).show()
                    }
                }
            } else {
                handler.post {
                    Snackbar.make(
                        viewBinding.modList,
                        String.format(
                            getString(R.string.del_moding_tip),
                            modClass.modName
                        ),
                        Snackbar.LENGTH_INDEFINITE
                    ).show()
                }
                FileOperator.delete_files(targetFile)
                handler.post {
                    Snackbar.make(
                        viewBinding.modList,
                        String.format(
                            getString(R.string.del_completed),
                            modClass.modName
                        ),
                        Snackbar.LENGTH_SHORT
                    ).show()
                    if (index != null) {
                        modAdapter.removeItem(index)
                        showEmptyStateIfNeeded()
                    }
                }
            }
        }
    }

    /**
     * 加载模组列表
     */
    fun loadModList() {
        val generation = ++loadGeneration
        val hasStorageAccess = hasStorageAccess()
        val context = requireContext()
        viewBinding.progressBar.isVisible = true
        viewBinding.workshopModState.isVisible = false
        viewBinding.swipeRefreshLayout.isVisible = false
        loadJob?.cancel()
        loadJob = CoroutineScope(Job()).launch {
            val result = viewModel.loadMod(
                hasStorageAccess,
                appSpecificExternalPaths(context)
            )
            if (!isActive) {
                return@launch
            }
            handler.post {
                if (!isAdded || generation != loadGeneration) {
                    return@post
                }
                renderLoadResult(result)
            }
        }
    }

    /**
     * 当前是否具备读取共享存储的权限。
     * Android 11 起“所有文件访问权限”才是完整访问，旧版本使用读取存储权限。
     */
    private fun hasStorageAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                requireContext(),
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    /**
     * 本应用专属的外部目录。读取这些目录不需要“所有文件访问权限”，
     * 因此不能把它们当成共享目录来引导用户授权。
     */
    private fun appSpecificExternalPaths(context: Context): List<String> {
        val externalFiles = context.getExternalFilesDirs(null)?.filterNotNull().orEmpty()
        val externalCache = context.getExternalCacheDirs()?.filterNotNull().orEmpty()
        return (externalFiles + externalCache).map { it.absolutePath }
    }

    /**
     * 引导用户授予存储权限。授权返回后重新检查一次，避免停留在旧状态；
     * 未授权时会保留“去授权”入口，不会自动再次弹窗，因此不会形成循环。
     */
    private fun requestStorageAccess() {
        if (hasStorageAccess()) {
            // 权限其实已经具备时不再重复申请，只刷新列表，避免无意义的授权循环。
            loadModList()
            return
        }
        GlobalMethod.requestStoragePermissions(requireActivity()) { _ ->
            if (isAdded) {
                loadModList()
            }
        }
    }

    /**
     * 按加载结果渲染模组列表或对应的空状态/错误状态。
     */
    private fun renderLoadResult(result: ModLoadResult) {
        when (result) {
            is ModLoadResult.Loaded -> showModList(result.modList)
            ModLoadResult.Empty -> showModState(
                R.string.workshop_mod_empty_title,
                R.string.workshop_mod_empty_hint
            )

            ModLoadResult.PermissionDenied -> showModState(
                R.string.workshop_mod_permission_title,
                R.string.workshop_mod_permission_hint,
                R.string.workshop_mod_grant_permission,
                action = { requestStorageAccess() }
            )

            ModLoadResult.FolderMissing -> showModState(
                R.string.workshop_mod_error_title,
                R.string.workshop_mod_error_missing_folder,
                R.string.workshop_mod_retry,
                action = { loadModList() }
            )

            ModLoadResult.NotDirectory -> showModState(
                R.string.workshop_mod_error_title,
                R.string.workshop_mod_error_not_folder,
                R.string.workshop_mod_retry,
                action = { loadModList() }
            )

            is ModLoadResult.Failure -> showModState(
                R.string.workshop_mod_error_title,
                R.string.workshop_mod_error_load,
                R.string.workshop_mod_retry,
                action = { loadModList() }
            )
        }
    }

    /**
     * 显示状态提示。
     * [actionTextRes] 为空时不显示按钮，例如真正的空列表只提示使用右下角的新建按钮。
     */
    private fun showModState(
        titleRes: Int,
        hintRes: Int,
        actionTextRes: Int? = null,
        action: (() -> Unit)? = null
    ) {
        viewBinding.progressBar.isVisible = false
        viewBinding.swipeRefreshLayout.isVisible = false
        viewBinding.modList.isVisible = false
        viewBinding.workshopModState.isVisible = true
        viewBinding.modError.setText(titleRes)
        viewBinding.workshopModStateHint.setText(hintRes)
        val onAction = action
        val actionText = actionTextRes
        if (actionText != null && onAction != null) {
            viewBinding.workshopModStateAction.setText(actionText)
            viewBinding.workshopModStateAction.setOnClickListener {
                onAction.invoke()
            }
            viewBinding.workshopModStateAction.isVisible = true
        } else {
            viewBinding.workshopModStateAction.setOnClickListener(null)
            viewBinding.workshopModStateAction.isVisible = false
        }
    }

    /**
     * 显示模组列表。
     */
    private fun showModList(dataList: ArrayList<ModClass>) {
        viewBinding.progressBar.isVisible = false
        viewBinding.workshopModState.isVisible = false
        viewBinding.swipeRefreshLayout.isVisible = true
        viewBinding.modList.isVisible = true
        modAdapter = ModAdapter(requireContext(), dataList)
        FastScrollerBuilder(viewBinding.modList).useMd2Style()
            .setPopupTextProvider(modAdapter).build()
        modAdapter.setItemEvent { i, modListItemBinding, viewHolder, modClass ->

            modListItemBinding.root.setOnClickListener {
                onClickItemWork(modListItemBinding, modClass)
            }

            modListItemBinding.root.setOnLongClickListener {
                modAdapter.showDeleteItemDialog(
                    modClass.modName,
                    viewHolder.adapterPosition,
                    onClickPositiveButton = { d, b ->
                        delFile(handler, modClass, viewHolder.adapterPosition)
                        false
                    })
                false
            }
        }
        viewBinding.modList.adapter = modAdapter
    }

    /**
     * 删除最后一项后立即回到空状态，避免停留在空白列表。
     */
    private fun showEmptyStateIfNeeded() {
        if (::modAdapter.isInitialized && modAdapter.itemCount == 0) {
            showModState(
                R.string.workshop_mod_empty_title,
                R.string.workshop_mod_empty_hint
            )
        }
    }

    override fun onResume() {
        super.onResume()
        loadModList()
    }

    @SuppressLint("RestrictedApi")
    fun onClickItemWork(viewBinding: ModListItemBinding, modClass: ModClass) {
        val context = requireContext()
        val modDialogBinding =
            ModDialogBinding.inflate(LayoutInflater.from(context))
        val bottomSheetDialog =
            BottomSheetDialog(context)


        modDialogBinding.modNameView.text = viewBinding.modNameView.text
        modDialogBinding.modNameDescription.text = viewBinding.modIntroductionView.text
        val configurationManager = modClass.modConfigurationManager
        val configurationData: ModConfigurationData? =
            configurationManager?.readData()
        val works: MutableList<String> = ArrayList()
        if (modClass.modFile.isDirectory) {
//            val developerMode = AppSettings.getValue(AppSettings.Setting.DeveloperMode, false)
//            if (developerMode) {
//                works.add(getString(R.string.generate_error_report))
//            }
            if (GlobalMethod.isActive) {
                works.add(getString(R.string.mod_action1))
                if (modClass.hasInfo()) {
                    works.add(getString(R.string.mod_action2))
                } else {
                    works.add(getString(R.string.mod_action10))
                }
                works.add(getString(R.string.global_operations))
                works.add(getString(R.string.manages_files))
                works.add(getString(R.string.optimization))
                works.add(getString(R.string.relation_graph))
                works.add(getString(R.string.packmod))
            }
            works.add(getString(R.string.release))
            if (configurationData != null) {
                val title = configurationData.updateTitle
                if (!title.isEmpty()) {
                    works.add(title)
                }

                val modId = configurationData.modId
                if (modId != null) {
                    works.add(0, getString(R.string.work_of_home_page))
                }

            }
        } else {
            works.add(getString(R.string.rename))
            works.add(getString(R.string.mod_action8))
        }
        works.add(getString(R.string.share_mod))
        val modActionAdapter = ModActionAdapter(
            context,
            works,
            modClass.modFile.path,
            this@ModFragment,
            bottomSheetDialog
        )
        if (configurationData != null) {
            modActionAdapter.setModConfigurationData(configurationData)
        }
        modDialogBinding.modActionList.adapter = modActionAdapter
        if (modClass.modFile.isDirectory) {
            if (modClass.modIcon == null) {
                val drawable = context.getDrawable(R.drawable.image)
                modDialogBinding.modIcon.setImageDrawable(
                    GlobalMethod.tintDrawable(
                        drawable, ColorStateList.valueOf(
                            GlobalMethod.getColorPrimary(
                                requireContext()
                            )
                        )
                    )
                )
            } else {
                Glide.with(requireContext()).load(modClass.modIcon).into(modDialogBinding.modIcon)
            }
        } else {
            val drawable = context.getDrawable(R.drawable.file)
            modDialogBinding.modIcon.setImageDrawable(
                GlobalMethod.tintDrawable(
                    drawable, ColorStateList.valueOf(
                        GlobalMethod.getColorPrimary(
                            requireContext()
                        )
                    )
                )
            )
        }
        bottomSheetDialog.setContentView(modDialogBinding.root)
        bottomSheetDialog.show()
    }

//    /**
//     * 显示没有找到模组
//     */
//    fun showNotFindMod() {
//        viewBinding.modError.setText(R.string.not_find_mod)
//        viewBinding.modError.isVisible = true
//        viewBinding.modErrorIcon.isVisible = true
//        viewBinding.modList.isVisible = false
//        viewBinding.progressBar.isVisible = false
//    }

    override fun getViewBindingObject(layoutInflater: LayoutInflater): FragmentModBinding {
        return FragmentModBinding.inflate(layoutInflater)
    }

    override fun whenViewCreated(inflater: LayoutInflater, savedInstanceState: Bundle?) {
        viewBinding.modList.layoutManager = StableLinearLayoutManager(requireContext())
        viewBinding.swipeRefreshLayout.setOnRefreshListener {
            loadModList()
            viewBinding.swipeRefreshLayout.isRefreshing = false
        }
    }
}