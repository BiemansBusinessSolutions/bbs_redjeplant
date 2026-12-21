package nl.redjeplant.core.userdb

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import nl.redjeplant.core.sql.SqlScript
import java.security.MessageDigest

/** One file from shared/user-db/migrations/. */
class Migration(val name: String, val sql: String) {
    val sha256: String = MessageDigest.getInstance("SHA-256").digest(sql.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }
}

/**
 * Runs the shared user-DB migrations (shared/user-db/README.md): files in lexical order, each exactly once,
 * each in its own transaction. Every file must match its SHA-256 in migrations.lock.json, so a changed file
 * is never run. Bookkeeping lives in this platform's own table, rjp_migrations.
 */
object Migrator {
    private val NAME = Regex("^[0-9]{4}_[a-z0-9_]+\\.sql$")

    fun migrate(connection: SQLiteConnection, migrations: List<Migration>, lock: Map<String, String>): List<String> {
        connection.execSQL("PRAGMA foreign_keys = ON")
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS rjp_migrations (name TEXT PRIMARY KEY, sha256 TEXT NOT NULL, applied_at TEXT NOT NULL) STRICT",
        )
        val applied = mutableMapOf<String, String>()
        connection.prepare("SELECT name, sha256 FROM rjp_migrations").use { st ->
            while (st.step()) applied[st.getText(0)] = st.getText(1)
        }
        val ran = mutableListOf<String>()
        for (m in migrations.sortedBy { it.name }) {
            require(NAME.matches(m.name)) { "bad migration file name: ${m.name}" }
            val locked = lock[m.name] ?: throw IllegalStateException("${m.name} is not in migrations.lock.json")
            check(locked == m.sha256) { "${m.name} does not match migrations.lock.json" }
            val done = applied[m.name]
            if (done != null) {
                check(done == m.sha256) { "${m.name} changed after it was applied" }
                continue
            }
            connection.execSQL("BEGIN IMMEDIATE")
            try {
                SqlScript.execute(connection, m.sql)
                connection.prepare("INSERT INTO rjp_migrations (name, sha256, applied_at) VALUES (?, ?, strftime('%Y-%m-%dT%H:%M:%fZ', 'now'))").use { st ->
                    st.bindText(1, m.name)
                    st.bindText(2, m.sha256)
                    st.step()
                }
                connection.execSQL("COMMIT")
            } catch (e: Throwable) {
                connection.execSQL("ROLLBACK")
                throw e
            }
            ran += m.name
        }
        return ran
    }
}
