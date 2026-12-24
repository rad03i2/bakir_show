package com.bakir.makhzan.core

import com.bakir.makhzan.core.cloud.Showcase
import com.bakir.makhzan.core.model.BookingRules
import com.bakir.makhzan.core.model.TransactionType
import com.bakir.makhzan.core.storage.FileDatabaseStore
import com.bakir.makhzan.presentation.AppModel
import com.bakir.makhzan.presentation.Clock
import java.time.LocalDate
import kotlin.io.path.createTempDirectory
import kotlin.test.*
import kotlinx.coroutines.runBlocking

class ShowcaseTest {
    @Test fun localDemo() = runBlocking {
        val dir = createTempDirectory().toFile()
        try {
            val clock = object : Clock {
                override fun today(): LocalDate = LocalDate.of(2026,12,2)
                override fun nowMs(): Long = 0
            }
            val store = FileDatabaseStore(dir)
            val demo = Showcase(clock.today())
            val app = AppModel.load(demo.open(store),clock,demo)
            val s = app.state.value
            assertTrue(s.access.canManageUsers && s.access.canSeeFinance)
            assertEquals(5,demo.listUsers().count { it.isManager })
            assertEquals("manager0",s.me?.userId)
            assertEquals("وليد محمود",s.me?.fullName)
            assertEquals("waleed@users.makhzan.invalid",s.me?.email)
            assertEquals("وليد محمود",demo.listUsers().first { it.id == "manager0" }.fullName)
            assertTrue(demo.activityFeed(null).any { it.actor == "وليد محمود" })
            assertEquals(76,s.db.customers.size)
            assertTrue(s.db.customers.all { it.phone.matches(Regex("0771[0-9]{7}")) })
            assertEquals("مخزن ئاڤا",s.shopName)
            assertEquals(5,s.db.customers.count { it.category == "چايخانه" && it.name.startsWith("چايخانه ") })
            assertEquals(10,s.db.trucks.size)
            assertEquals(22,s.db.products.size)
            assertEquals(53865750L,s.report.totals.stockValue.longValueExact())
            assertEquals(8503500L,s.accounts.values.sumOf { it.balance }.longValueExact())
            assertTrue(s.report.rows.all { it.available.signum() > 0 })
            assertTrue(s.db.bookings.all { BookingRules.validate(it) == null })
            assertTrue(s.followUp.any { it.bucket == 2 && it.overdue.signum() > 0 })
            assertTrue(s.followUp.any { it.bucket == 3 && it.overdue.signum() > 0 })
            assertTrue(s.db.transactions.any { it.type == TransactionType.Sell && it.date == clock.today() })
            assertNull(app.commit { it.copy(settings=it.settings.copy(sellFromTrailers=true)) })
            assertEquals(0,app.syncState.pendingCount)
            val saved = app.db
            store.save(saved.copy(
                settings = saved.settings.copy(shopName = "باكر شو"),
                customers = saved.customers.map { if (it.category == "چايخانه") it.copy(
                    category = "شيخانة", name = it.name.replace("چايخانه","شيخانة")) else it },
                transactions = saved.transactions.map { it.copy(party = it.party.replace("چايخانه","شيخانة")) }
            ))
            val next = Showcase(clock.today().plusDays(3)).open(store).load()!!
            assertTrue(next.settings.sellFromTrailers)
            assertEquals("مخزن ئاڤا",next.settings.shopName)
            assertEquals(saved.customers,next.customers)
            assertEquals(saved.transactions,next.transactions)
            assertEquals(s.db.transactions.last().date, next.transactions.last().date)
        } finally { dir.deleteRecursively() }
    }
}
