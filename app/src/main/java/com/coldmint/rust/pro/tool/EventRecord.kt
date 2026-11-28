package com.coldmint.rust.pro.tool

/**
 * 事件记录类
 * 原实现依赖 Firebase Analytics，本项目已移除 Firebase；
 * 保留原 API（调用点无需改动），目前埋点为空操作。
 */
object EventRecord {
    const val Event_LOGOUT = "logout"

    //打包Mod
    const val Event_PACK_MOD = "pack_mod"
    const val Event_LOGIN = "login"

    private var account: String? = null

    /**
     * 设置用户id
     */
    fun setUserId(userId: String?) {
        account = userId
    }

    /**
     * 登录
     */
    fun login() {
        //原 Firebase 埋点已移除
    }

    /**
     * 登出
     */
    fun logout() {
        //原 Firebase 埋点已移除
    }

    /**
     * 打包模组
     */
    fun packMod(targetFileName: String) {
        //原 Firebase 埋点已移除
    }
}
