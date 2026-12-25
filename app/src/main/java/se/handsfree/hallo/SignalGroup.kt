package se.handsfree.hallo

import android.content.Context
import android.content.pm.LauncherApps
import android.os.Process
import android.util.Log

/** En Signal-chatt. [id] är Signals genvägs-id, som gäller bara för den här Signal-installationen. */
data class SignalGroup(val id: String, val name: String) {
    companion object {
        private const val KEY_ID = "id"
        private const val KEY_NAME = "name"

        private fun selected(c: Context) = c.getSharedPreferences("group", Context.MODE_PRIVATE)
        /** Grupper som setts i notiser: id → namn. */
        private fun seen(c: Context) = c.getSharedPreferences("seen_groups", Context.MODE_PRIVATE)

        /** Chatten som meddelanden skickas till, eller null om ingen har valts. */
        @JvmStatic
        fun current(c: Context): SignalGroup? = selected(c).let {
            SignalGroup(it.getString(KEY_ID, null) ?: return null, it.getString(KEY_NAME, null) ?: return null)
        }

        @JvmStatic
        fun select(c: Context, group: SignalGroup) =
            selected(c).edit().putString(KEY_ID, group.id).putString(KEY_NAME, group.name).apply()

        fun remember(c: Context, group: SignalGroup) = seen(c).edit().putString(group.id, group.name).apply()

        /** Android visar bara andra appars genvägar för startskärmen och den digitala assistenten. */
        @JvmStatic
        fun canListChats(c: Context) = c.getSystemService(LauncherApps::class.java).hasShortcutHostPermission()

        /** Valbara chattar, med den valda först. Uppdaterar namnet om den valda gruppen har bytt namn. */
        @JvmStatic
        fun available(c: Context): List<SignalGroup> {
            val fromSignal = shortcuts(c)
            fromSignal.find { it.id == current(c)?.id }?.let { select(c, it) }
            val fromNotifications = seen(c).all.map { (id, name) -> SignalGroup(id, name.toString()) }
            val chosen = current(c)
            return (listOfNotNull(chosen) + (fromSignal + fromNotifications).sortedBy { it.name.lowercase() }).distinctBy { it.id }
        }

        private fun shortcuts(c: Context): List<SignalGroup> {
            if (!canListChats(c)) return emptyList()
            val query = LauncherApps.ShortcutQuery()
                .setPackage(HalloActivity.SIGNAL_PACKAGE)
                .setQueryFlags(
                    LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                        LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED or
                        LauncherApps.ShortcutQuery.FLAG_MATCH_CACHED,
                )
            return try {
                c.getSystemService(LauncherApps::class.java).getShortcuts(query, Process.myUserHandle()).orEmpty()
                    .mapNotNull { s -> (s.longLabel ?: s.shortLabel)?.let { SignalGroup(s.id, it.toString()) } }
            } catch (e: RuntimeException) { // SecurityException eller IllegalStateException
                Log.w("SignalGroup", "Kunde inte läsa Signals chattar", e)
                emptyList()
            }
        }
    }
}
