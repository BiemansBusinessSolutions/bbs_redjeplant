package nl.redjeplant.core.userdb

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.execSQL

// The few things the user DB does with SQLite, for UserRepo and SyncStore.

internal fun SQLiteConnection.exec(sql: String, vararg args: Any?) {
    prepare(sql).use { st ->
        st.bind(args)
        st.step()
    }
}

internal fun <T> SQLiteConnection.query(sql: String, vararg args: Any?, row: (SQLiteStatement) -> T): List<T> =
    prepare(sql).use { st ->
        st.bind(args)
        buildList { while (st.step()) add(row(st)) }
    }

internal fun <T> SQLiteConnection.transaction(block: () -> T): T {
    execSQL("BEGIN IMMEDIATE")
    try {
        return block().also { execSQL("COMMIT") }
    } catch (e: Throwable) {
        execSQL("ROLLBACK")
        throw e
    }
}

private fun SQLiteStatement.bind(args: Array<out Any?>) {
    args.forEachIndexed { i, a ->
        when (a) {
            null -> bindNull(i + 1)
            is String -> bindText(i + 1, a)
            is Int -> bindLong(i + 1, a.toLong())
            is Long -> bindLong(i + 1, a)
            is ByteArray -> bindBlob(i + 1, a)
            else -> error("cannot bind ${a::class}")
        }
    }
}
