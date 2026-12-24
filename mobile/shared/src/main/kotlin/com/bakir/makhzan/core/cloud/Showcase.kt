package com.bakir.makhzan.core.cloud

import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.storage.DatabaseStore
import com.bakir.makhzan.core.storage.MakhzanJson
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Local-only adapter. No authentication, remote client or background uploads. */
class Showcase(private val today: LocalDate = LocalDate.now(baghdad)) : ICloud, SyncStateStore {
    @Serializable
    private data class Team(val users: List<CloudUser>, val permissions: List<String>,
                            val activity: List<ActivityEntry>, val chat: List<TeamMessage>)
    private lateinit var team: Team
    private val messages = mutableListOf<Pair<String?,TeamMessage>>()

    private fun read(name: String, day: LocalDate): String {
        val input = checkNotNull(Showcase::class.java.getResourceAsStream("/$name.json")) { "Missing $name fixture" }
        val json = input.bufferedReader(Charsets.UTF_8).use { it.readText() }
        val midnight = day.atStartOfDay(baghdad)
        return token.replace(json) { match ->
            val n = match.groupValues[2].toLong()
            if (match.groupValues[1] == "d") "\""+day.plusDays(n)+"\""
            else if (name == "team") "\"" + midnight.plusMinutes(n).format(dateTime) + "\""
            else midnight.plusMinutes(n).toInstant().toEpochMilli().toString()
        }
    }

    // Load once on the IO dispatcher, before AppModel.load asks for identity.
    fun open(local: DatabaseStore): DatabaseStore {
        val loaded = local.load() ?: MakhzanJson.deserialize(read("database", today))
        val snapshot = correctNames(loaded)
        if (snapshot != loaded) local.save(snapshot)
        val day = Instant.ofEpochMilli(snapshot.settings.updatedAt).atZone(baghdad).toLocalDate()
        team = MakhzanJson.format.decodeFromString<Team>(read("team", day))
        return object : DatabaseStore {
            private var initial: Database? = snapshot
            override fun load(): Database? = initial?.also { initial = null } ?: local.load()
            override fun save(db: Database) = local.save(db)
        }
    }

    private fun correctNames(db: Database): Database {
        fun rename(name: String) = if (name.startsWith("شيخانة ")) "چايخانه " + name.removePrefix("شيخانة ") else name
        return db.copy(
            settings = if (db.settings.shopName == "باكر شو") db.settings.copy(shopName = "مخزن ئاڤا") else db.settings,
            customers = db.customers.map { c -> c.copy(name = rename(c.name),
                category = if (c.category == "شيخانة") "چايخانه" else c.category) },
            transactions = db.transactions.map { t -> t.copy(party = rename(t.party)) },
        )
    }

    private val profile: MeInfo get() = team.users.first().let { u ->
        MeInfo(userId=u.id, fullName=u.fullName, email=u.email, phone=u.phone, role="manager",
            isOwner=true, shopId="bakir-show", shopName="مخزن ئاڤا", effectivePermissions=team.permissions)
    }
    override fun load() = SyncState().also { it.me=profile; it.deviceCode="S" }
    override fun save(state: SyncState) = Unit // Receipt numbers are recovered from the ledger.
    override suspend fun me() = profile
    override suspend fun listUsers() = team.users
    override suspend fun teamMembers() = team.users.drop(1).map { TeamMember(it.id,it.fullName,it.role) }
    override suspend fun activityFeed(before: Long?) = if (before == null) team.activity else emptyList()
    override suspend fun teamMessages(peer: String?, before: String?): List<TeamMessage> = synchronized(messages) {
        if (before != null) return@synchronized emptyList()
        val seed = if (peer.isNullOrEmpty()) team.chat else emptyList()
        seed + messages.filter { it.first == peer }.map { it.second }
    }
    override suspend fun sendTeamMessage(id: String, peer: String?, body: String) {
        val now = Instant.now()
        synchronized(messages) {
            if (messages.none { it.second.id == id }) {
                messages.add(peer to TeamMessage(id,profile.userId,profile.fullName,body,now.atZone(baghdad).format(dateTime),now.toString()))
            }
        }
    }

    private fun unavailable(): Nothing = throw CloudException(CloudErrorKind.Invalid,"هذه الخدمة غير متاحة في نسخة العرض المحلية")
    override suspend fun registerDevice(deviceId: String, name: String, platform: String, appVersion: String): DeviceInfo = unavailable()
    override suspend fun pull(since: String?, limit: Int): PullPage = unavailable()
    override suspend fun push(deviceId: String, changes: Database): PushResult = unavailable()
    override suspend fun stats(): StatsInfo = unavailable()
    override suspend fun generateReminders(ignoreRepeat: Boolean): Int = unavailable()
    override suspend fun catalog(): PermissionCatalog = unavailable()
    override suspend fun createUser(user: NewUser): CloudUser = unavailable()
    override suspend fun updateUser(userId: String, patch: UserPatch): CloudUser = unavailable()
    override suspend fun setPassword(userId: String, password: String): Unit = unavailable()
    override suspend fun updateShop(patch: ShopPatch): Unit = unavailable()

    private companion object {
        val baghdad: ZoneId = ZoneId.of("Asia/Baghdad")
        val dateTime: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
        val token = Regex("\"@([dt])(-?[0-9]+)\"")
    }
}
