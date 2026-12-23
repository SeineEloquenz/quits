package nz.eloque.quits.data.db

import android.content.Context
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import nz.eloque.quits.data.repository.toDomain
import nz.eloque.quits.domain.MemberId
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MigrationTest {
    @Test
    fun migrating_9_to_10_adds_the_default_split_and_resets_sync_positions() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val path = context.getDatabasePath("migration-test.db").apply { parentFile?.mkdirs() }.path
            AndroidSQLiteDriver().open(path).use { connection ->
                createSchema(connection::execSQL, 9)
                connection.execSQL("INSERT INTO group_sync VALUES ('g1', 'r1', 'code', 'tok', 7, 0)")
                connection.execSQL("PRAGMA user_version = 9")
            }

            val db =
                Room
                    .databaseBuilder<QuitsDatabase>(context, path)
                    .setDriver(AndroidSQLiteDriver())
                    .setQueryCoroutineContext(Dispatchers.IO)
                    .addMigrations(MIGRATION_9_10, MIGRATION_10_11)
                    .build()
            try {
                assertEquals(0, db.groupSyncDao().byGroup("g1")?.lastSeq)
                assertEquals(null, db.defaultSplitDao().byGroup("g1"))
            } finally {
                db.close()
                context.deleteDatabase("migration-test.db")
            }
        }

    @Test
    fun migrating_10_to_11_keeps_items_equal() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val path = context.getDatabasePath("migration-test.db").apply { parentFile?.mkdirs() }.path
            AndroidSQLiteDriver().open(path).use { connection ->
                createSchema(connection::execSQL, 10)
                connection.execSQL("INSERT INTO groups VALUES ('g1', 'Trip', 'EUR', 0, 'd', 0, 0)")
                connection.execSQL(
                    "INSERT INTO entry VALUES ('e1', 'g1', 'Dinner', 100, 'EUR', 1.0, NULL, 0, 0, NULL, 'ITEMIZED', 'EXPENSE', 0, 'd', 0, 0)",
                )
                connection.execSQL("INSERT INTO entry_item VALUES ('e1:item:0', 'e1', 'Pasta', 100, 0)")
                connection.execSQL("PRAGMA user_version = 10")
            }

            val db =
                Room
                    .databaseBuilder<QuitsDatabase>(context, path)
                    .setDriver(AndroidSQLiteDriver())
                    .setQueryCoroutineContext(Dispatchers.IO)
                    .addMigrations(MIGRATION_10_11)
                    .build()
            try {
                assertEquals(false, db.entryDao().byId("e1")?.items?.single()?.item?.proportional)
            } finally {
                db.close()
                context.deleteDatabase("migration-test.db")
            }
        }

    @Test
    fun migrating_10_to_11_keeps_the_shares_of_proportional_entries_until_they_are_pulled_again() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val path = context.getDatabasePath("migration-test.db").apply { parentFile?.mkdirs() }.path
            AndroidSQLiteDriver().open(path).use { connection ->
                createSchema(connection::execSQL, 10)
                connection.execSQL("INSERT INTO groups VALUES ('g1', 'Trip', 'EUR', 0, 'd', 0, 0)")
                connection.execSQL("INSERT INTO group_sync VALUES ('g1', 'r1', 'code', 'tok', 7, 0)")
                connection.execSQL(
                    "INSERT INTO entry VALUES ('e1', 'g1', 'Dinner', 3300, 'EUR', 1.0, NULL, 0, 0, NULL, " +
                        "'ITEMIZED_PROPORTIONAL', 'EXPENSE', 50, 'd', 0, 0)",
                )
                connection.execSQL("INSERT INTO entry_payer VALUES ('p1', 'e1', 'a', 3300)")
                connection.execSQL("INSERT INTO entry_split VALUES ('s1', 'e1', 'a', 2200, NULL), ('s2', 'e1', 'b', 1100, NULL)")
                connection.execSQL(
                    "INSERT INTO entry_item VALUES ('i0', 'e1', 'Pasta', 2000, 0), ('i1', 'e1', 'Steak', 1000, 1), ('i2', 'e1', 'Tax', 300, 2)",
                )
                connection.execSQL("INSERT INTO entry_item_participant VALUES ('i0', 'a'), ('i1', 'b'), ('i2', 'a'), ('i2', 'b')")
                connection.execSQL("PRAGMA user_version = 10")
            }

            val db =
                Room
                    .databaseBuilder<QuitsDatabase>(context, path)
                    .setDriver(AndroidSQLiteDriver())
                    .setQueryCoroutineContext(Dispatchers.IO)
                    .addMigrations(MIGRATION_10_11)
                    .build()
            try {
                val stored = db.entryDao().byId("e1")!!
                val entry = stored.toDomain()
                assertEquals(listOf(2200L, 1100L), listOf("a", "b").map { entry.shares.getValue(MemberId(it)).minorUnits })
                assertEquals(false, entry.splitSupported)
                assertEquals(49, stored.entry.sync.updatedAt)
                assertEquals(0, db.groupSyncDao().byGroup("g1")?.lastSeq)
            } finally {
                db.close()
                context.deleteDatabase("migration-test.db")
            }
        }

    private fun createSchema(
        exec: (String) -> Unit,
        version: Int,
    ) {
        val schema =
            Json.parseToJsonElement(File("schemas/nz.eloque.quits.data.db.QuitsDatabase/$version.json").readText())
                .jsonObject["database"]!!
                .jsonObject
        schema["entities"]!!.jsonArray.forEach { entity ->
            val table = entity.jsonObject["tableName"]!!.jsonPrimitive.content
            exec(entity.jsonObject["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", table))
            (entity.jsonObject["indices"]?.jsonArray ?: emptyList()).forEach {
                exec((it as JsonObject)["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", table))
            }
        }
        schema["setupQueries"]!!.jsonArray.forEach { exec(it.jsonPrimitive.content) }
    }
}
