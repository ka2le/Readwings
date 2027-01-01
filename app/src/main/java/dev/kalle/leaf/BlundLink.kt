package dev.kalle.leaf

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.*
import android.widget.Toast

private const val BLUND = "dev.kalle.bedtime"
internal const val BLUND_LINK = "dev.kalle.bedtime.CONTROL_V1"
private val blundCertificate = "20d5a54c8c6411628f54bbf11d24bb7d2aadbb50536c6e29792fd11be89b4d2d"
    .chunked(2).map { it.toInt(16).toByte() }.toByteArray()

private fun Context.trustsBlund() = packageManager.hasSigningCertificate(
    BLUND, blundCertificate, PackageManager.CERT_INPUT_SHA256)

/** Start the owner's normal playback only once the destination is known to be available. */
internal fun Context.openBlund(start: () -> Unit) {
    val launch = Intent("dev.kalle.bedtime.OPEN_PLAYER").setClassName(BLUND, "$BLUND.MainActivity")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    if (!trustsBlund() || launch.resolveActivity(packageManager) == null) {
        Toast.makeText(this, "Install or update Blund".ui(), Toast.LENGTH_LONG).show()
        return
    }
    // Only the issuer's identity crosses the app boundary. The selection stays in this app.
    launch.putExtra("origin", PendingIntent.getActivity(this, 701, Intent(this, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE))
    start()
    try { startActivity(launch) }
    catch (_: android.content.ActivityNotFoundException) {
        Toast.makeText(this, "Install or update Blund".ui(), Toast.LENGTH_LONG).show()
    }
}

/** A bound, main-thread transport for the one current item. Check the actual Binder UID on every call. */
internal class BlundLink(private val context: Context, private val command: (String, Bundle) -> Unit) {
    private var client: Messenger? = null
    private var transportRevision = 0
    val connected get() = client != null
    val binder = Messenger(Handler(Looper.getMainLooper()) { message ->
        val reply = message.replyTo
        if (reply != null && BLUND in context.packageManager.getPackagesForUid(message.sendingUid).orEmpty()
            && context.trustsBlund()) {
            val data = message.data
            val action = data.getString("command")
            if (action == "connect") { client = reply; transportRevision = 0 }
            if (reply == client && action != null) {
                if (action == "play" || action == "pause") transportRevision = message.arg1
                if (action == "close") close() else command(action, data)
            }
        }
        true
    }).binder

    fun publish(state: Bundle) {
        try {
            client?.send(Message.obtain().apply { arg1 = transportRevision; data = state })
        } catch (_: RemoteException) { close() }
    }

    fun close() {
        if (client == null) return
        client = null
        command("close", Bundle.EMPTY)
    }
}
