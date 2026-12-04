package net.malusic.magickpvp

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import java.io.File
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID

data class StatsData(val kills: Long = 0L, val deaths: Long = 0L, val bestStreak: Long = 0L, val streak: Long = 0L)

data class TalismanProgressData(
    val effectLevel: Int = 0,
    val cooldownLevel: Int = 0,
    val durationLevel: Int = 0
)

data class DailyRewardEntry(
    val day: String,
    val position: Int,
    val uuid: UUID,
    val kills: Long,
    val xp: Long,
    val streak: Long,
    val bestStreak: Long,
    val score: Long
)

data class PlayerData(
    val kits: Set<String>,
    val xp: Long,
    val stats: StatsData,
    val advancements: Map<String, AdvancementProgress> = emptyMap(),
    val talismans: Map<String, TalismanProgressData> = emptyMap()
)

class SqlPlayerStorage private constructor(
    private val source: HikariDataSource,
    type: StorageType
) {

    private val insertKitSql = when (type) {
        StorageType.SQLITE -> "INSERT OR IGNORE INTO $KITS (uuid, kit_id) VALUES (?, ?)"
        StorageType.MYSQL -> "INSERT IGNORE INTO $KITS (uuid, kit_id) VALUES (?, ?)"
    }

    private val addXpSql = when (type) {
        StorageType.SQLITE ->
            "INSERT INTO $PLAYERS (uuid, xp) VALUES (?, ?) ON CONFLICT(uuid) DO UPDATE SET xp = xp + excluded.xp"
        StorageType.MYSQL ->
            "INSERT INTO $PLAYERS (uuid, xp) VALUES (?, ?) ON DUPLICATE KEY UPDATE xp = xp + VALUES(xp)"
    }

    private val setXpSql = when (type) {
        StorageType.SQLITE ->
            "INSERT INTO $PLAYERS (uuid, xp) VALUES (?, ?) ON CONFLICT(uuid) DO UPDATE SET xp = excluded.xp"
        StorageType.MYSQL ->
            "INSERT INTO $PLAYERS (uuid, xp) VALUES (?, ?) ON DUPLICATE KEY UPDATE xp = VALUES(xp)"
    }

    private val addKillSql = when (type) {
        StorageType.SQLITE ->
            "INSERT INTO $STATS (uuid, kills, deaths, best_streak) VALUES (?, 1, 0, 0) " +
                    "ON CONFLICT(uuid) DO UPDATE SET kills = kills + 1"
        StorageType.MYSQL ->
            "INSERT INTO $STATS (uuid, kills, deaths, best_streak) VALUES (?, 1, 0, 0) " +
                    "ON DUPLICATE KEY UPDATE kills = kills + 1"
    }

    private val addDeathSql = when (type) {
        StorageType.SQLITE ->
            "INSERT INTO $STATS (uuid, kills, deaths, best_streak) VALUES (?, 0, 1, 0) " +
                    "ON CONFLICT(uuid) DO UPDATE SET deaths = deaths + 1"
        StorageType.MYSQL ->
            "INSERT INTO $STATS (uuid, kills, deaths, best_streak) VALUES (?, 0, 1, 0) " +
                    "ON DUPLICATE KEY UPDATE deaths = deaths + 1"
    }

    private val setBestStreakSql = when (type) {
        StorageType.SQLITE ->
            "INSERT INTO $STATS (uuid, kills, deaths, best_streak) VALUES (?, 0, 0, ?) " +
                    "ON CONFLICT(uuid) DO UPDATE SET best_streak = excluded.best_streak"
        StorageType.MYSQL ->
            "INSERT INTO $STATS (uuid, kills, deaths, best_streak) VALUES (?, 0, 0, ?) " +
                    "ON DUPLICATE KEY UPDATE best_streak = VALUES(best_streak)"
    }

    private val setStreakSql = when (type) {
        StorageType.SQLITE ->
            "INSERT INTO $STATS (uuid, kills, deaths, best_streak, streak) VALUES (?, 0, 0, 0, ?) " +
                    "ON CONFLICT(uuid) DO UPDATE SET streak = excluded.streak"
        StorageType.MYSQL ->
            "INSERT INTO $STATS (uuid, kills, deaths, best_streak, streak) VALUES (?, 0, 0, 0, ?) " +
                    "ON DUPLICATE KEY UPDATE streak = VALUES(streak)"
    }

    private val addKitPurchaseSql = when (type) {
        StorageType.SQLITE ->
            "INSERT INTO $USAGE (kit_id, purchases) VALUES (?, 1) " +
                    "ON CONFLICT(kit_id) DO UPDATE SET purchases = purchases + 1"
        StorageType.MYSQL ->
            "INSERT INTO $USAGE (kit_id, purchases) VALUES (?, 1) " +
                    "ON DUPLICATE KEY UPDATE purchases = purchases + 1"
    }

    private val saveAdvancementSql = when (type) {
        StorageType.SQLITE ->
            "INSERT INTO $ADVANCEMENTS (uuid, advancement_id, progress, completed) VALUES (?, ?, ?, ?) " +
                    "ON CONFLICT(uuid, advancement_id) DO UPDATE SET progress = excluded.progress, completed = excluded.completed"
        StorageType.MYSQL ->
            "INSERT INTO $ADVANCEMENTS (uuid, advancement_id, progress, completed) VALUES (?, ?, ?, ?) " +
                    "ON DUPLICATE KEY UPDATE progress = VALUES(progress), completed = VALUES(completed)"
    }

    private val saveTalismanSql = when (type) {
        StorageType.SQLITE ->
            "INSERT INTO $TALISMANS (uuid, talisman_id, effect_level, cooldown_level, duration_level) VALUES (?, ?, ?, ?, ?) " +
                    "ON CONFLICT(uuid, talisman_id) DO UPDATE SET effect_level = excluded.effect_level, " +
                    "cooldown_level = excluded.cooldown_level, duration_level = excluded.duration_level"
        StorageType.MYSQL ->
            "INSERT INTO $TALISMANS (uuid, talisman_id, effect_level, cooldown_level, duration_level) VALUES (?, ?, ?, ?, ?) " +
                    "ON DUPLICATE KEY UPDATE effect_level = VALUES(effect_level), " +
                    "cooldown_level = VALUES(cooldown_level), duration_level = VALUES(duration_level)"
    }

    private val addDailyKillSql = when (type) {
        StorageType.SQLITE ->
            "INSERT INTO $DAILY (stat_day, uuid, kills, xp, streak, best_streak, score) VALUES (?, ?, 1, 0, 1, 1, 0) " +
                    "ON CONFLICT(stat_day, uuid) DO UPDATE SET " +
                    "best_streak = MAX(best_streak, streak + 1), streak = streak + 1, kills = kills + 1"
        StorageType.MYSQL ->
            "INSERT INTO $DAILY (stat_day, uuid, kills, xp, streak, best_streak, score) VALUES (?, ?, 1, 0, 1, 1, 0) " +
                    "ON DUPLICATE KEY UPDATE " +
                    "best_streak = GREATEST(best_streak, streak + 1), streak = streak + 1, kills = kills + 1"
    }

    private val addDailyXpSql = when (type) {
        StorageType.SQLITE ->
            "INSERT INTO $DAILY (stat_day, uuid, xp) VALUES (?, ?, ?) " +
                    "ON CONFLICT(stat_day, uuid) DO UPDATE SET xp = xp + excluded.xp"
        StorageType.MYSQL ->
            "INSERT INTO $DAILY (stat_day, uuid, xp) VALUES (?, ?, ?) " +
                    "ON DUPLICATE KEY UPDATE xp = xp + VALUES(xp)"
    }

    private val recomputeDailyScoreSql = when (type) {
        StorageType.SQLITE ->
            "UPDATE $DAILY SET score = CAST(ROUND(kills * ? + xp * ? + best_streak * ?) AS INTEGER) " +
                    "WHERE stat_day = ? AND uuid = ?"
        StorageType.MYSQL ->
            "UPDATE $DAILY SET score = CAST(ROUND(kills * ? + xp * ? + best_streak * ?) AS SIGNED) " +
                    "WHERE stat_day = ? AND uuid = ?"
    }

    private val recomputeDailyScoresSql = when (type) {
        StorageType.SQLITE ->
            "UPDATE $DAILY SET score = CAST(ROUND(kills * ? + xp * ? + best_streak * ?) AS INTEGER) " +
                    "WHERE stat_day = ?"
        StorageType.MYSQL ->
            "UPDATE $DAILY SET score = CAST(ROUND(kills * ? + xp * ? + best_streak * ?) AS SIGNED) " +
                    "WHERE stat_day = ?"
    }

    private val addMonthlyKillSql = when (type) {
        StorageType.SQLITE ->
            "INSERT INTO $MONTHLY (stat_month, uuid, kills) VALUES (?, ?, 1) " +
                    "ON CONFLICT(stat_month, uuid) DO UPDATE SET kills = kills + 1"
        StorageType.MYSQL ->
            "INSERT INTO $MONTHLY (stat_month, uuid, kills) VALUES (?, ?, 1) " +
                    "ON DUPLICATE KEY UPDATE kills = kills + 1"
    }

    private val addMonthlyXpSql = when (type) {
        StorageType.SQLITE ->
            "INSERT INTO $MONTHLY (stat_month, uuid, xp) VALUES (?, ?, ?) " +
                    "ON CONFLICT(stat_month, uuid) DO UPDATE SET xp = xp + excluded.xp"
        StorageType.MYSQL ->
            "INSERT INTO $MONTHLY (stat_month, uuid, xp) VALUES (?, ?, ?) " +
                    "ON DUPLICATE KEY UPDATE xp = xp + VALUES(xp)"
    }

    private val setMetaSql = when (type) {
        StorageType.SQLITE ->
            "INSERT INTO $META (meta_key, meta_value) VALUES (?, ?) " +
                    "ON CONFLICT(meta_key) DO UPDATE SET meta_value = excluded.meta_value"
        StorageType.MYSQL ->
            "INSERT INTO $META (meta_key, meta_value) VALUES (?, ?) " +
                    "ON DUPLICATE KEY UPDATE meta_value = VALUES(meta_value)"
    }

    private val saveDailyRewardSql = when (type) {
        StorageType.SQLITE ->
            "INSERT INTO $DAILY_REWARDS (stat_day, rank_position, uuid, kills, xp, streak, best_streak, score, claimed) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0) ON CONFLICT(stat_day, rank_position) DO NOTHING"
        StorageType.MYSQL ->
            "INSERT IGNORE INTO $DAILY_REWARDS " +
                    "(stat_day, rank_position, uuid, kills, xp, streak, best_streak, score, claimed) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0)"
    }

    private fun <T> prepared(sql: String, action: (PreparedStatement) -> T): T =
        source.connection.use { connection -> connection.prepareStatement(sql).use(action) }

    private fun <T> select(sql: String, uuid: UUID, read: (ResultSet) -> T): T =
        prepared(sql) { statement ->
            statement.setString(1, uuid.toString())
            statement.executeQuery().use(read)
        }

    private fun update(sql: String, vararg values: Any) {
        prepared(sql) { statement ->
            values.forEachIndexed { index, value -> statement.setObject(index + 1, value) }
            statement.executeUpdate()
        }
    }

    fun load(uuid: UUID): PlayerData {
        val kits = select("SELECT kit_id FROM $KITS WHERE uuid = ?", uuid) { rows ->
            val found = HashSet<String>()
            while (rows.next()) found += rows.getString(1)
            found
        }
        val xp = select("SELECT xp FROM $PLAYERS WHERE uuid = ?", uuid) { rows ->
            if (rows.next()) rows.getLong(1) else 0L
        }
        val stats = select("SELECT kills, deaths, best_streak, streak FROM $STATS WHERE uuid = ?", uuid) { rows ->
            if (rows.next()) {
                StatsData(rows.getLong(1), rows.getLong(2), rows.getLong(3), rows.getLong(4))
            } else {
                StatsData()
            }
        }
        val advancements = select("SELECT advancement_id, progress, completed FROM $ADVANCEMENTS WHERE uuid = ?", uuid) { rows ->
            val found = HashMap<String, AdvancementProgress>()
            while (rows.next()) found[rows.getString(1)] = AdvancementProgress(rows.getLong(2), rows.getInt(3) != 0)
            found
        }
        val talismans = select(
            "SELECT talisman_id, effect_level, cooldown_level, duration_level FROM $TALISMANS WHERE uuid = ?",
            uuid
        ) { rows ->
            val found = HashMap<String, TalismanProgressData>()
            while (rows.next()) {
                found[rows.getString(1)] = TalismanProgressData(
                    effectLevel = rows.getInt(2),
                    cooldownLevel = rows.getInt(3),
                    durationLevel = rows.getInt(4)
                )
            }
            found
        }
        return PlayerData(kits, xp, stats, advancements, talismans)
    }

    fun top(stat: String, limit: Int): List<Pair<UUID, Long>> {
        val today = LocalDate.now().toString()
        val month = YearMonth.now().toString()
        val table: String
        val column: String
        var filter: String? = null
        var filterValue: String? = null
        when (stat) {
            "xp" -> {
                table = PLAYERS
                column = "xp"
            }
            "kills" -> {
                table = STATS
                column = "kills"
            }
            "deaths" -> {
                table = STATS
                column = "deaths"
            }
            "streak" -> {
                table = STATS
                column = "best_streak"
            }
            "daily" -> {
                table = DAILY
                column = "score"
                filter = "stat_day"
                filterValue = today
            }
            "daily-kills" -> {
                table = DAILY
                column = "kills"
                filter = "stat_day"
                filterValue = today
            }
            "daily-xp" -> {
                table = DAILY
                column = "xp"
                filter = "stat_day"
                filterValue = today
            }
            "daily-streak" -> {
                table = DAILY
                column = "best_streak"
                filter = "stat_day"
                filterValue = today
            }
            "monthly-kills" -> {
                table = MONTHLY
                column = "kills"
                filter = "stat_month"
                filterValue = month
            }
            "monthly-xp" -> {
                table = MONTHLY
                column = "xp"
                filter = "stat_month"
                filterValue = month
            }
            else -> return emptyList()
        }
        val filterClause = if (filter == null) "" else " AND $filter = ?"
        val order = if (stat == "daily") "score DESC, kills DESC, xp DESC" else "$column DESC"
        val sql = "SELECT uuid, $column FROM $table WHERE $column > 0$filterClause ORDER BY $order LIMIT ?"
        return prepared(sql) { statement ->
            var index = 1
            if (filterValue != null) statement.setString(index++, filterValue)
            statement.setInt(index, limit)
            statement.executeQuery().use { rows ->
                val found = ArrayList<Pair<UUID, Long>>()
                while (rows.next()) {
                    val uuid = runCatching { UUID.fromString(rows.getString(1)) }.getOrNull() ?: continue
                    found += uuid to rows.getLong(2)
                }
                found
            }
        }
    }

    fun addKit(uuid: UUID, kitId: String) = update(insertKitSql, uuid.toString(), kitId)

    fun removeKit(uuid: UUID, kitId: String) =
        update("DELETE FROM $KITS WHERE uuid = ? AND kit_id = ?", uuid.toString(), kitId)

    fun addKits(entries: Map<UUID, Set<String>>) {
        if (entries.isEmpty()) return
        source.connection.use { connection ->
            val previousAutoCommit = connection.autoCommit
            connection.autoCommit = false
            try {
                connection.prepareStatement(insertKitSql).use { statement ->
                    for ((uuid, kits) in entries) {
                        for (kitId in kits) {
                            statement.setString(1, uuid.toString())
                            statement.setString(2, kitId)
                            statement.addBatch()
                        }
                    }
                    statement.executeBatch()
                }
                connection.commit()
            } catch (failure: Exception) {
                connection.rollback()
                throw failure
            } finally {
                connection.autoCommit = previousAutoCommit
            }
        }
    }

    fun addKitPurchase(kitId: String) = update(addKitPurchaseSql, kitId)

    fun kitUsage(): Map<String, Long> =
        prepared("SELECT kit_id, purchases FROM $USAGE") { statement ->
            statement.executeQuery().use { rows ->
                val found = HashMap<String, Long>()
                while (rows.next()) found[rows.getString(1)] = rows.getLong(2)
                found
            }
        }

    fun saveAdvancement(uuid: UUID, id: String, progress: Long, completed: Boolean) =
        update(saveAdvancementSql, uuid.toString(), id, progress, if (completed) 1 else 0)

    fun saveTalisman(uuid: UUID, id: String, progress: TalismanProgressData) =
        update(
            saveTalismanSql,
            uuid.toString(),
            id,
            progress.effectLevel,
            progress.cooldownLevel,
            progress.durationLevel
        )

    fun addXp(uuid: UUID, amount: Long) = update(addXpSql, uuid.toString(), amount)

    fun setXp(uuid: UUID, amount: Long) = update(setXpSql, uuid.toString(), amount)

    fun addKill(uuid: UUID) = update(addKillSql, uuid.toString())

    fun addDeath(uuid: UUID) = update(addDeathSql, uuid.toString())

    fun setBestStreak(uuid: UUID, amount: Long) = update(setBestStreakSql, uuid.toString(), amount)

    fun setStreak(uuid: UUID, amount: Long) = update(setStreakSql, uuid.toString(), amount)

    fun addDailyKill(day: String, uuid: UUID) = update(addDailyKillSql, day, uuid.toString())

    fun addDailyXp(day: String, uuid: UUID, amount: Long) =
        update(addDailyXpSql, day, uuid.toString(), amount)

    fun resetDailyStreak(day: String, uuid: UUID) =
        update("UPDATE $DAILY SET streak = 0 WHERE stat_day = ? AND uuid = ?", day, uuid.toString())

    fun recomputeDailyScore(day: String, uuid: UUID, weights: ScoreWeights) =
        update(recomputeDailyScoreSql, weights.kills, weights.xp, weights.streak, day, uuid.toString())

    fun recomputeDailyScores(day: String, weights: ScoreWeights) =
        update(recomputeDailyScoresSql, weights.kills, weights.xp, weights.streak, day)

    fun addMonthlyKill(month: String, uuid: UUID) = update(addMonthlyKillSql, month, uuid.toString())

    fun addMonthlyXp(month: String, uuid: UUID, amount: Long) =
        update(addMonthlyXpSql, month, uuid.toString(), amount)

    fun getMeta(key: String): String? =
        prepared("SELECT meta_value FROM $META WHERE meta_key = ?") { statement ->
            statement.setString(1, key)
            statement.executeQuery().use { rows -> if (rows.next()) rows.getString(1) else null }
        }

    fun setMeta(key: String, value: String) = update(setMetaSql, key, value)

    fun pendingDailyRewards(uuid: UUID): List<DailyRewardEntry> =
        prepared(
            "SELECT stat_day, rank_position, kills, xp, streak, best_streak, score FROM $DAILY_REWARDS " +
                    "WHERE uuid = ? AND claimed = 0 ORDER BY stat_day, rank_position"
        ) { statement ->
            statement.setString(1, uuid.toString())
            statement.executeQuery().use { rows ->
                val found = ArrayList<DailyRewardEntry>()
                while (rows.next()) {
                    found += DailyRewardEntry(
                        rows.getString(1),
                        rows.getInt(2),
                        uuid,
                        rows.getLong(3),
                        rows.getLong(4),
                        rows.getLong(5),
                        rows.getLong(6),
                        rows.getLong(7)
                    )
                }
                found
            }
        }

    fun claimDailyReward(day: String, position: Int): Boolean =
        prepared(
            "UPDATE $DAILY_REWARDS SET claimed = 1 " +
                    "WHERE stat_day = ? AND rank_position = ? AND claimed = 0"
        ) { statement ->
            statement.setString(1, day)
            statement.setInt(2, position)
            statement.executeUpdate() > 0
        }

    fun rolloverDaily(previousDay: String?, currentDay: String, limit: Int): List<DailyRewardEntry> {
        source.connection.use { connection ->
            val previousAutoCommit = connection.autoCommit
            connection.autoCommit = false
            try {
                val rewards = ArrayList<DailyRewardEntry>()
                if (previousDay != null) {
                    connection.prepareStatement(
                        "SELECT uuid, kills, xp, streak, best_streak, score FROM $DAILY " +
                                "WHERE stat_day = ? AND score > 0 " +
                                "ORDER BY score DESC, kills DESC, xp DESC LIMIT ?"
                    ).use { statement ->
                        statement.setString(1, previousDay)
                        statement.setInt(2, limit)
                        statement.executeQuery().use { rows ->
                            var position = 1
                            while (rows.next()) {
                                val uuid = runCatching { UUID.fromString(rows.getString(1)) }.getOrNull()
                                    ?: continue
                                rewards += DailyRewardEntry(
                                    previousDay,
                                    position++,
                                    uuid,
                                    rows.getLong(2),
                                    rows.getLong(3),
                                    rows.getLong(4),
                                    rows.getLong(5),
                                    rows.getLong(6)
                                )
                            }
                        }
                    }
                    connection.prepareStatement(saveDailyRewardSql).use { statement ->
                        for (reward in rewards) {
                            statement.setString(1, reward.day)
                            statement.setInt(2, reward.position)
                            statement.setString(3, reward.uuid.toString())
                            statement.setLong(4, reward.kills)
                            statement.setLong(5, reward.xp)
                            statement.setLong(6, reward.streak)
                            statement.setLong(7, reward.bestStreak)
                            statement.setLong(8, reward.score)
                            statement.addBatch()
                        }
                        statement.executeBatch()
                    }
                }
                connection.prepareStatement("DELETE FROM $DAILY WHERE stat_day <> ?").use { statement ->
                    statement.setString(1, currentDay)
                    statement.executeUpdate()
                }
                connection.prepareStatement(setMetaSql).use { statement ->
                    statement.setString(1, DAILY_DATE_KEY)
                    statement.setString(2, currentDay)
                    statement.executeUpdate()
                }
                connection.commit()
                return rewards
            } catch (failure: Exception) {
                connection.rollback()
                throw failure
            } finally {
                connection.autoCommit = previousAutoCommit
            }
        }
    }

    fun rolloverMonthly(currentMonth: String) {
        source.connection.use { connection ->
            val previousAutoCommit = connection.autoCommit
            connection.autoCommit = false
            try {
                connection.prepareStatement("DELETE FROM $MONTHLY WHERE stat_month <> ?").use { statement ->
                    statement.setString(1, currentMonth)
                    statement.executeUpdate()
                }
                connection.prepareStatement(setMetaSql).use { statement ->
                    statement.setString(1, MONTHLY_MONTH_KEY)
                    statement.setString(2, currentMonth)
                    statement.executeUpdate()
                }
                connection.commit()
            } catch (failure: Exception) {
                connection.rollback()
                throw failure
            } finally {
                connection.autoCommit = previousAutoCommit
            }
        }
    }

    fun reset() {
        source.connection.use { connection ->
            val previousAutoCommit = connection.autoCommit
            connection.autoCommit = false
            try {
                connection.createStatement().use { statement ->
                    for (table in listOf(
                        KITS, PLAYERS, STATS, USAGE, ADVANCEMENTS, TALISMANS,
                        DAILY, MONTHLY, DAILY_REWARDS, META
                    )) {
                        statement.executeUpdate("DELETE FROM $table")
                    }
                }
                connection.commit()
            } catch (failure: Exception) {
                connection.rollback()
                throw failure
            } finally {
                connection.autoCommit = previousAutoCommit
            }
        }
    }

    fun close() {
        source.close()
    }

    companion object {
        private const val KITS = "magickpvp_kits"
        private const val PLAYERS = "magickpvp_players"
        private const val STATS = "magickpvp_stats"
        private const val USAGE = "magickpvp_kit_usage"
        private const val ADVANCEMENTS = "magickpvp_advancements"
        private const val TALISMANS = "magickpvp_talismans"
        private const val DAILY = "magickpvp_daily_stats"
        private const val MONTHLY = "magickpvp_monthly_stats"
        private const val DAILY_REWARDS = "magickpvp_daily_rewards"
        private const val META = "magickpvp_meta"

        const val DAILY_DATE_KEY = "daily_date"
        const val MONTHLY_MONTH_KEY = "monthly_month"

        private const val CREATE_KITS = """
            CREATE TABLE IF NOT EXISTS $KITS (
                uuid VARCHAR(36) NOT NULL,
                kit_id VARCHAR(128) NOT NULL,
                PRIMARY KEY (uuid, kit_id)
            )
        """

        private const val CREATE_PLAYERS = """
            CREATE TABLE IF NOT EXISTS $PLAYERS (
                uuid VARCHAR(36) NOT NULL PRIMARY KEY,
                xp BIGINT NOT NULL DEFAULT 0
            )
        """

        private const val CREATE_STATS = """
            CREATE TABLE IF NOT EXISTS $STATS (
                uuid VARCHAR(36) NOT NULL PRIMARY KEY,
                kills BIGINT NOT NULL DEFAULT 0,
                deaths BIGINT NOT NULL DEFAULT 0,
                best_streak BIGINT NOT NULL DEFAULT 0,
                streak BIGINT NOT NULL DEFAULT 0
            )
        """

        private const val CREATE_USAGE = """
            CREATE TABLE IF NOT EXISTS $USAGE (
                kit_id VARCHAR(128) NOT NULL PRIMARY KEY,
                purchases BIGINT NOT NULL DEFAULT 0
            )
        """

        private const val CREATE_ADVANCEMENTS = """
            CREATE TABLE IF NOT EXISTS $ADVANCEMENTS (
                uuid VARCHAR(36) NOT NULL,
                advancement_id VARCHAR(128) NOT NULL,
                progress BIGINT NOT NULL DEFAULT 0,
                completed INT NOT NULL DEFAULT 0,
                PRIMARY KEY (uuid, advancement_id)
            )
        """

        private const val CREATE_TALISMANS = """
            CREATE TABLE IF NOT EXISTS $TALISMANS (
                uuid VARCHAR(36) NOT NULL,
                talisman_id VARCHAR(128) NOT NULL,
                effect_level INT NOT NULL DEFAULT 0,
                cooldown_level INT NOT NULL DEFAULT 0,
                duration_level INT NOT NULL DEFAULT 0,
                PRIMARY KEY (uuid, talisman_id)
            )
        """

        private const val CREATE_DAILY = """
            CREATE TABLE IF NOT EXISTS $DAILY (
                stat_day VARCHAR(10) NOT NULL,
                uuid VARCHAR(36) NOT NULL,
                kills BIGINT NOT NULL DEFAULT 0,
                xp BIGINT NOT NULL DEFAULT 0,
                streak BIGINT NOT NULL DEFAULT 0,
                best_streak BIGINT NOT NULL DEFAULT 0,
                score BIGINT NOT NULL DEFAULT 0,
                PRIMARY KEY (stat_day, uuid)
            )
        """

        private const val CREATE_MONTHLY = """
            CREATE TABLE IF NOT EXISTS $MONTHLY (
                stat_month VARCHAR(7) NOT NULL,
                uuid VARCHAR(36) NOT NULL,
                kills BIGINT NOT NULL DEFAULT 0,
                xp BIGINT NOT NULL DEFAULT 0,
                PRIMARY KEY (stat_month, uuid)
            )
        """

        private const val CREATE_DAILY_REWARDS = """
            CREATE TABLE IF NOT EXISTS $DAILY_REWARDS (
                stat_day VARCHAR(10) NOT NULL,
                rank_position INT NOT NULL,
                uuid VARCHAR(36) NOT NULL,
                kills BIGINT NOT NULL DEFAULT 0,
                xp BIGINT NOT NULL DEFAULT 0,
                streak BIGINT NOT NULL DEFAULT 0,
                best_streak BIGINT NOT NULL DEFAULT 0,
                score BIGINT NOT NULL DEFAULT 0,
                claimed INT NOT NULL DEFAULT 0,
                PRIMARY KEY (stat_day, rank_position)
            )
        """

        private const val CREATE_META = """
            CREATE TABLE IF NOT EXISTS $META (
                meta_key VARCHAR(64) NOT NULL PRIMARY KEY,
                meta_value VARCHAR(255) NOT NULL
            )
        """

        private const val STREAK_COLUMN = "streak"

        private fun migrateStatsStreak(connection: java.sql.Connection, type: StorageType) {
            val exists = when (type) {
                StorageType.SQLITE ->
                    connection.prepareStatement("SELECT 1 FROM pragma_table_info(?) WHERE name = ?").use { statement ->
                        statement.setString(1, STATS)
                        statement.setString(2, STREAK_COLUMN)
                        statement.executeQuery().use { it.next() }
                    }
                StorageType.MYSQL ->
                    connection.prepareStatement(
                        "SELECT COUNT(*) FROM information_schema.columns " +
                                "WHERE table_schema = DATABASE() AND table_name = ? AND column_name = ?"
                    ).use { statement ->
                        statement.setString(1, STATS)
                        statement.setString(2, STREAK_COLUMN)
                        statement.executeQuery().use { rows -> rows.next() && rows.getLong(1) > 0L }
                    }
            }
            if (!exists) {
                connection.createStatement().use {
                    it.execute("ALTER TABLE $STATS ADD COLUMN $STREAK_COLUMN BIGINT NOT NULL DEFAULT 0")
                }
            }
        }

        fun open(plugin: PluginManager, settings: StorageSettings): SqlPlayerStorage {
            val config = HikariConfig()
            config.poolName = "MagicKPvP"
            config.connectionTimeout = 10_000L

            when (settings.type) {
                StorageType.SQLITE -> {
                    plugin.dataFolder.mkdirs()
                    val database = File(plugin.dataFolder, settings.sqliteFile)
                    config.driverClassName = "org.sqlite.JDBC"
                    config.jdbcUrl = "jdbc:sqlite:${database.absolutePath}"
                    config.maximumPoolSize = 1
                }
                StorageType.MYSQL -> {
                    val sslMode = if (settings.useSsl) "REQUIRED" else "DISABLED"
                    config.driverClassName = "com.mysql.cj.jdbc.Driver"
                    config.jdbcUrl = "jdbc:mysql://${settings.host}:${settings.port}/${settings.database}" +
                            "?sslMode=$sslMode&allowPublicKeyRetrieval=true&characterEncoding=utf8"
                    config.username = settings.username
                    config.password = settings.password
                    config.maximumPoolSize = settings.poolSize
                    config.minimumIdle = 1
                }
            }

            val source = HikariDataSource(config)
            try {
                source.connection.use { connection ->
                    connection.createStatement().use {
                        it.execute(CREATE_KITS)
                        it.execute(CREATE_PLAYERS)
                        it.execute(CREATE_STATS)
                        it.execute(CREATE_USAGE)
                        it.execute(CREATE_ADVANCEMENTS)
                        it.execute(CREATE_TALISMANS)
                        it.execute(CREATE_DAILY)
                        it.execute(CREATE_MONTHLY)
                        it.execute(CREATE_DAILY_REWARDS)
                        it.execute(CREATE_META)
                    }
                    migrateStatsStreak(connection, settings.type)
                }
            } catch (failure: Exception) {
                source.close()
                throw failure
            }
            return SqlPlayerStorage(source, settings.type)
        }
    }
}