package com.onememu.app

import android.content.Context
import android.content.res.Configuration

fun isTvDevice(context: Context): Boolean {
    val televisionUiMode =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK) ==
            Configuration.UI_MODE_TYPE_TELEVISION
    return televisionUiMode || context.packageManager.hasSystemFeature("android.software.leanback")
}
