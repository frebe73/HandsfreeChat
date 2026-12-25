package se.handsfree.hallo

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Meddelanden som appen själv har sett: mottagna via Signals notiser och skickade med rösten.
 * Signals egen databas är krypterad, så äldre meddelanden går inte att läsa.
 */
class History private constructor(context: Context) : SQLiteOpenHelper(context, "history.db", null, 1) {
    /** [sender] är null för dina egna meddelanden. */
    data class Message(val sender: String?, val text: String, val time: Long)

    companion object {
        private const val MAX_PER_CHAT = 200

        @SuppressLint("StaticFieldLeak") // håller bara applikationskontexten
        private var instance: History? = null

        @JvmStatic
        fun get(context: Context): History =
            instance ?: History(context.applicationContext).also { instance = it }
    }

    /** Körs på huvudtråden när historiken har ändrats. */
    var onChange: Runnable? = null

    override fun onCreate(db: SQLiteDatabase) = db.execSQL(
        // UNIQUE: Signal skickar om samma meddelanden varje gång notisen uppdateras.
        "CREATE TABLE messages(chat TEXT NOT NULL, sender TEXT NOT NULL, text TEXT NOT NULL, time INTEGER NOT NULL, " +
            "UNIQUE(chat, sender, text, time))",
    )

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) = Unit

    /** Anropas på huvudtråden. */
    fun add(chat: String, messages: List<Message>) {
        var added = false
        for (m in messages) {
            val row = ContentValues().apply {
                put("chat", chat); put("sender", m.sender.orEmpty()); put("text", m.text); put("time", m.time)
            }
            if (writableDatabase.insertWithOnConflict("messages", null, row, SQLiteDatabase.CONFLICT_IGNORE) != -1L) added = true
        }
        if (!added) return
        writableDatabase.execSQL(
            "DELETE FROM messages WHERE chat = ?1 AND rowid NOT IN " +
                "(SELECT rowid FROM messages WHERE chat = ?1 ORDER BY time DESC LIMIT $MAX_PER_CHAT)",
            arrayOf(chat),
        )
        onChange?.run()
    }

    fun addSent(chat: String, text: String) = add(chat, listOf(Message(null, text, System.currentTimeMillis())))

    /** Äldst först. */
    fun messages(chat: String): List<Message> =
        readableDatabase.rawQuery("SELECT sender, text, time FROM messages WHERE chat = ? ORDER BY time, rowid", arrayOf(chat)).use { c ->
            List(c.count) {
                c.moveToNext()
                Message(c.getString(0).ifEmpty { null }, c.getString(1), c.getLong(2))
            }
        }

    fun clear() {
        writableDatabase.delete("messages", null, null)
        onChange?.run()
    }
}
