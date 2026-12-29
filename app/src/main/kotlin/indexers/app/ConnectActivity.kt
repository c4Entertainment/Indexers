package indexers.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import kotlin.concurrent.thread

/**
 * Another app asks to search this one (`torznab.action.CONNECT`): it is given the feed's address and key once the owner
 * allows it, and only as the answer to its own question.
 */
class ConnectActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val name =
            callingPackage?.let { asking ->
                runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(asking, 0)).toString() }.getOrDefault(asking)
            } ?: return finish()
        thread {
            val servable = (application as IndexersApp).servable
            val address = servable?.reachedAt(IndexersApp.PORT)
            runOnUiThread { if (!isFinishing) ask(name, address, servable?.key) }
        }
    }

    private fun ask(
        name: String,
        address: String?,
        key: String?,
    ) {
        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setOnCancelListener { finish() }
        if (address == null || key == null) {
            dialog
                .setMessage(getString(R.string.connect_off))
                .setPositiveButton(R.string.connect_open) { _, _ ->
                    packageManager.getLaunchIntentForPackage(packageName)?.let(::startActivity)
                    finish()
                }.setNegativeButton(R.string.connect_not_now) { _, _ -> finish() }
        } else {
            dialog
                .setMessage(getString(R.string.connect_ask, name))
                .setPositiveButton(R.string.connect_allow) { _, _ ->
                    setResult(RESULT_OK, Intent().putExtra("torznab.extra.ADDRESS", address).putExtra("torznab.extra.API_KEY", key))
                    finish()
                }.setNegativeButton(R.string.connect_not_now) { _, _ -> finish() }
        }
        dialog.show()
    }
}
