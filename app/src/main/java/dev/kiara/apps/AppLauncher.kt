package dev.kiara.apps

import android.content.Context
import dev.kiara.KiaraLog

object AppLauncher {
    fun open(context: Context, appRef: String): String {
        val exactPackage = AppAliasDirectory.resolveAlias(context, appRef)
        if (exactPackage != null) {
            return openPackage(context, exactPackage, appRef)
        }
        val closestPackage = AppInventory.resolvePackage(context, appRef)
            ?: return "No launcher app found for $appRef.\nInstalled apps:\n${AppInventory.toPrompt(context)}"
        
        val result = openPackage(context, closestPackage, appRef)
        return "$result\nNote: Exact match not found. Opened closest match. If wrong, select correct package from:\n${AppInventory.toPrompt(context)}"
    }

    fun openShortcut(context: Context, action: String): String {
        val exactPackage = AppAliasDirectory.resolveActionExact(context, action)
        if (exactPackage != null) {
            return openPackage(context, exactPackage, action)
        }
        
        val aliases = AppAliasDirectory.getAliasesForAction(context, action)
        for (alias in aliases) {
            val closestPackage = AppInventory.resolvePackage(context, alias)
            if (closestPackage != null) {
                val result = openPackage(context, closestPackage, action)
                return "$result\nNote: Exact match not found. Opened closest match. If wrong, select correct package from:\n${AppInventory.toPrompt(context)}"
            }
        }
        
        return "No known installed app matched $action. Try open_app with a specific package.\nInstalled apps:\n${AppInventory.toPrompt(context)}"
    }

    private fun openPackage(context: Context, packageName: String, appRef: String): String {
        KiaraLog.d("app.open", "appRef=$appRef package=$packageName")
        val intent = context.packageManager.getLaunchIntentForPackage(packageName)
            ?: return "No launch intent for package $packageName."
        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            "Opened app $packageName."
        }.getOrElse {
            KiaraLog.e("app.open", it.message ?: "failed", it)
            "Failed to open $packageName: ${it.message}"
        }
    }
}
