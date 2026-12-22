package com.xjtu.toolbox.agent.rive

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import app.rive.RiveFileSource
import com.xjtu.toolbox.R
import com.xjtu.toolbox.agent.PidaiRigHost

/** 启动时按开关装上 Rive 渲染器。开关默认关，由 [PidaiRiveLabActivity] 写。 */
class PidaiRiveInstaller : ContentProvider() {
    override fun onCreate(): Boolean {
        val context = context ?: return false
        if (isEnabled(context)) PidaiRigHost.renderer = PidaiRiveRenderer(RiveFileSource.RawRes(R.raw.pidai_rig, context.resources))
        return true
    }

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?) = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0

    companion object {
        private const val PREFS = "pidai_rive"
        private const val KEY = "enabled"

        fun isEnabled(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)

        fun setEnabled(context: Context, on: Boolean) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).commit()
            PidaiRigHost.renderer = if (on) PidaiRiveRenderer(RiveFileSource.RawRes(R.raw.pidai_rig, context.resources)) else null
        }
    }
}
