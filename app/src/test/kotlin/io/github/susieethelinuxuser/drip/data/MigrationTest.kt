package io.github.susieethelinuxuser.drip.data

import android.content.Context
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class MigrationTest {
    @Test fun upgradeKeepsSubscriptionAndLinkedCharge() = runBlocking {
        val context: Context = RuntimeEnvironment.getApplication()
        val schema = javaClass.getResource("/${DripDatabase::class.java.name}/1.json")!!.readText()
        val tables = JSONObject(schema).getJSONObject("database").getJSONArray("entities")
        context.openOrCreateDatabase("drip.db", 0, null).use { db ->
            for (i in 0 until tables.length()) {
                val table = tables.getJSONObject(i)
                fun create(item: JSONObject) {
                    db.execSQL(item.getString("createSql").replace("\${TABLE_NAME}", table.getString("tableName")))
                }
                create(table)
                val indices = table.optJSONArray("indices") ?: continue
                for (j in 0 until indices.length()) create(indices.getJSONObject(j))
            }
            db.execSQL("INSERT INTO subscriptions VALUES (7,'Gym',NULL,'',0,4200,'PLN','MONTHLY',1,20000,4,0,'ACTIVE',0,NULL,'','','web')")
            db.execSQL("INSERT INTO transactions VALUES (1,20000,'Gym',-4200,'PLN','1234',7)")
            db.version = 1
        }
        val db = DripDatabase.open(context)
        try {
            val old = db.dao.subscription(7)!!
            assertEquals("Gym", old.name)
            assertEquals(4200L, old.minor)
            assertEquals(old.id, db.dao.transactions().single().subscriptionId)
            assertNull(old.cancelLink)
            assertNull(old.cancelNote)
            assertNull(old.priceMinor)
            assertNull(old.freeUntil)
            assertEquals(0 to false, old.freeMonths to old.gifted)
            val edited = old.copy(cancelLink = "https://example.org", cancelNote = "Ask at reception")
            db.dao.update(edited)
            assertEquals(edited, db.dao.subscription(7))
        } finally {
            db.close()
        }
    }
}
