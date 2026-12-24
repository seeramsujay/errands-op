package io.github.seeramsujay.errands

import android.content.Context

object BuildConfigShim {
    fun versionName(context: Context): String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
}
