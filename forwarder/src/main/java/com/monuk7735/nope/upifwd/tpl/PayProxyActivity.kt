package com.monuk7735.nope.upifwd.tpl

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log

/**
 * Exported proxy activity that intercepts upi:// intents, logs incoming query
 * parameters to Logcat, forwards the exact URI and action via a system chooser,
 * and returns the target activity's result back to the caller.
 */
class PayProxyActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIncomingIntent(intent)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(incomingIntent: Intent?) {
        val uri = incomingIntent?.data
        val action = incomingIntent?.action

        if (uri == null || action == null) {
            Log.w(TAG, "Missing URI or action in incoming intent: action=$action, data=$uri")
            setResult(RESULT_CANCELED)
            finish()
            return
        }

        logQueryParameters(action, uri)

        val forwardIntent = Intent(action, uri)
        val chooser = Intent.createChooser(forwardIntent, "Forward payment").apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(componentName))
            }
        }

        try {
            @Suppress("DEPRECATION")
            startActivityForResult(chooser, REQUEST_CODE_FORWARD)
        } catch (e: ActivityNotFoundException) {
            Log.e(TAG, "No activity found to handle forwarded intent: $uri", e)
            setResult(RESULT_CANCELED)
            finish()
        }
    }

    private fun logQueryParameters(action: String, uri: Uri) {
        Log.i(TAG, "Incoming intent action=$action, uri=$uri")
        val paramNames = uri.queryParameterNames
        if (paramNames.isEmpty()) {
            Log.i(TAG, "No query parameters found in URI")
            return
        }

        for (name in paramNames) {
            val values = uri.getQueryParameters(name)
            Log.i(TAG, "Query param: $name = ${values.joinToString(", ")}")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)

        if (requestCode == REQUEST_CODE_FORWARD) {
            Log.i(TAG, "Forwarding result back to caller: resultCode=$resultCode, data=$data")
            setResult(resultCode, data)
            finish()
        }
    }

    companion object {
        private const val TAG = "NopeUPI"
        private const val REQUEST_CODE_FORWARD = 1001
    }
}
