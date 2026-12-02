package com.hondadash.app.carlife

/** CarOne link port: minimal log shim (Android Log). */
internal object AppLog {
    @JvmStatic fun i(tag: String, msg: String) { android.util.Log.i("Carlife/$tag", msg) }
    @JvmStatic fun w(tag: String, msg: String) { android.util.Log.w("Carlife/$tag", msg) }
    @JvmStatic fun e(tag: String, msg: String, t: Throwable? = null) { android.util.Log.e("Carlife/$tag", msg, t) }
}
