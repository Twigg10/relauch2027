package dev.tablauncher

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * Runs shell commands inside Termux through its official RUN_COMMAND intent.
 * Needs: Termux installed, allow-external-apps=true in ~/.termux/termux.properties,
 * and the com.termux.permission.RUN_COMMAND permission granted to this app.
 */
object Termux {
    const val PKG = "com.termux"
    const val PERMISSION = "com.termux.permission.RUN_COMMAND"
    const val ACTION_RESULT = "dev.tablauncher.TERMUX_RESULT"
    const val HOME = "/data/data/com.termux/files/home"
    private const val BASH = "/data/data/com.termux/files/usr/bin/bash"

    // Result bundle keys used by Termux
    const val RESULT_BUNDLE = "result"
    const val STDOUT = "stdout"
    const val STDERR = "stderr"
    const val EXIT_CODE = "exitCode"
    const val ERR = "err"
    const val ERRMSG = "errmsg"

    fun isInstalled(ctx: Context): Boolean = try {
        ctx.packageManager.getPackageInfo(PKG, 0)
        true
    } catch (e: Exception) {
        false
    }

    /** Runs [script] with bash -lc in the background; the result comes back as an ACTION_RESULT broadcast. */
    fun run(ctx: Context, script: String, id: Int) {
        val resultIntent = Intent(ACTION_RESULT).setPackage(ctx.packageName).putExtra("id", id)
        var flags = PendingIntent.FLAG_ONE_SHOT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) flags = flags or PendingIntent.FLAG_MUTABLE
        val pending = PendingIntent.getBroadcast(ctx, id, resultIntent, flags)

        val intent = Intent("com.termux.RUN_COMMAND")
            .setClassName(PKG, "com.termux.app.RunCommandService")
            .putExtra("com.termux.RUN_COMMAND_PATH", BASH)
            .putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-lc", script))
            .putExtra("com.termux.RUN_COMMAND_WORKDIR", HOME)
            .putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
            .putExtra("com.termux.RUN_COMMAND_PENDING_INTENT", pending)
        ctx.startService(intent)
    }

    /** Single-quote a string for bash. */
    fun quote(s: String): String = "'" + s.replace("'", "'\\''") + "'"

    fun prettyPath(path: String): String =
        if (path.startsWith(HOME)) "~" + path.removePrefix(HOME) else path
}
