package app.axg.test.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper

/** Context 链上找宿主 Activity（Compose 的 LocalContext 可能是 ContextWrapper）。 */
tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}