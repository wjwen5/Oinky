package com.oinky.app

import android.content.Context
import android.content.Intent
import kotlin.system.exitProcess

/** Relaunches Oinky in a fresh process, e.g. after a restore swapped the database underneath it. */
fun restartApp(context: Context) {
    val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
    context.startActivity(Intent.makeRestartActivityTask(launch.component))
    exitProcess(0)
}
