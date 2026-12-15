package com.novamonitor.util

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper

/** Activity a partir de um Context (para recreate/abrir seletores). */
tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
