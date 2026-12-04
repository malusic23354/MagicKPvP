package net.malusic.magickpvp

import io.papermc.paper.threadedregions.scheduler.ScheduledTask
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID
import java.util.concurrent.TimeUnit

class PeriodicStatsManager(private val plugin: PluginManager) : Listener {

    private var task: ScheduledTask? = null

    @Volatile
    private var currentDay: LocalDate? = null

    @Volatile
    private var currentMonth: YearMonth? = null

    fun start() {
        stop()
        if (!plugin.data.isOpen) return
        try {
            initialize()
        } catch (failure: Exception) {
            plugin.componentLogger.warn("Could not initialize daily/monthly stats: ${failure.message}", failure)
        }
        schedule()
    }

    fun reload() {
        stop()
        if (!plugin.data.isOpen) return
        try {
            initialize()
            if (plugin.configuration.dailyStats.enabled) {
                val day = LocalDate.now().toString()
                plugin.data.write { storage ->
                    storage.recomputeDailyScores(day, plugin.configuration.dailyStats.weights)
                }
            }
        } catch (failure: Exception) {
            plugin.componentLogger.warn("Could not reload daily/monthly stats: ${failure.message}", failure)
        }
        schedule()
    }

    fun stop() {
        task?.cancel()
        task = null
    }

    fun onKill(uuid: UUID) {
        val daily = plugin.configuration.dailyStats
        if (daily.enabled) {
            val day = LocalDate.now().toString()
            plugin.data.write { storage ->
                storage.addDailyKill(day, uuid)
                storage.recomputeDailyScore(day, uuid, daily.weights)
            }
        }

        val monthly = plugin.configuration.monthlyStats
        if (monthly.enabled) {
            val month = YearMonth.now().toString()
            plugin.data.write { storage -> storage.addMonthlyKill(month, uuid) }
        }
    }

    fun onDeath(uuid: UUID) {
        if (!plugin.configuration.dailyStats.enabled) return
        val day = LocalDate.now().toString()
        plugin.data.write { storage -> storage.resetDailyStreak(day, uuid) }
    }

    fun onXp(uuid: UUID, amount: Long) {
        if (amount <= 0L) return

        val daily = plugin.configuration.dailyStats
        if (daily.enabled) {
            val day = LocalDate.now().toString()
            plugin.data.write { storage ->
                storage.addDailyXp(day, uuid, amount)
                storage.recomputeDailyScore(day, uuid, daily.weights)
            }
        }

        val monthly = plugin.configuration.monthlyStats
        if (monthly.enabled) {
            val month = YearMonth.now().toString()
            plugin.data.write { storage -> storage.addMonthlyXp(month, uuid, amount) }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onJoin(event: PlayerJoinEvent) {
        if (!plugin.configuration.dailyStats.enabled) return
        val player = event.player
        plugin.data.write { storage ->
            val pending = storage.pendingDailyRewards(player.uniqueId)
            if (pending.isEmpty()) return@write
            val claimed = pending.filter { storage.claimDailyReward(it.day, it.position) }
            if (claimed.isEmpty()) return@write
            plugin.server.globalRegionScheduler.run(plugin) {
                if (!player.isOnline) return@run
                for (reward in claimed) deliver(player, reward)
            }
        }
    }

    private fun initialize() {
        val today = LocalDate.now()
        val month = YearMonth.from(today)

        if (plugin.configuration.dailyStats.enabled) {
            val stored = plugin.data.read { storage -> storage.getMeta(SqlPlayerStorage.DAILY_DATE_KEY) }
            if (stored == null) {
                plugin.data.read { storage ->
                    storage.setMeta(SqlPlayerStorage.DAILY_DATE_KEY, today.toString())
                }
            } else if (stored != today.toString()) {
                val rewards = plugin.data.read { storage ->
                    storage.rolloverDaily(stored, today.toString(), REWARD_POSITIONS)
                }
                deliverToOnline(rewards)
            }
        }
        currentDay = today

        if (plugin.configuration.monthlyStats.enabled) {
            val stored = plugin.data.read { storage -> storage.getMeta(SqlPlayerStorage.MONTHLY_MONTH_KEY) }
            if (stored == null) {
                plugin.data.read { storage ->
                    storage.setMeta(SqlPlayerStorage.MONTHLY_MONTH_KEY, month.toString())
                }
            } else if (stored != month.toString()) {
                plugin.data.read { storage -> storage.rolloverMonthly(month.toString()) }
            }
        }
        currentMonth = month
    }

    private fun schedule() {
        val daily = plugin.configuration.dailyStats
        val monthly = plugin.configuration.monthlyStats
        val intervals = ArrayList<Int>()
        if (daily.enabled) intervals += daily.checkSeconds
        if (monthly.enabled) intervals += monthly.checkSeconds
        val seconds = intervals.minOrNull()?.coerceAtLeast(5) ?: return

        task = plugin.server.asyncScheduler.runAtFixedRate(
            plugin,
            { checkRollover() },
            1L,
            seconds.toLong(),
            TimeUnit.SECONDS
        )
    }

    private fun checkRollover() {
        try {
            val today = LocalDate.now()
            val month = YearMonth.from(today)

            if (plugin.configuration.dailyStats.enabled && today != currentDay) {
                val previous = currentDay?.toString()
                val rewards = plugin.data.read { storage ->
                    storage.rolloverDaily(previous, today.toString(), REWARD_POSITIONS)
                }
                currentDay = today
                deliverToOnline(rewards)
            }

            if (plugin.configuration.monthlyStats.enabled && month != currentMonth) {
                plugin.data.read { storage -> storage.rolloverMonthly(month.toString()) }
                currentMonth = month
            }
        } catch (failure: Exception) {
            plugin.componentLogger.warn("Could not roll over daily/monthly stats: ${failure.message}", failure)
        }
    }

    private fun deliverToOnline(rewards: List<DailyRewardEntry>) {
        if (rewards.isEmpty()) return
        val online = rewards.filter { plugin.server.getPlayer(it.uuid) != null }
        if (online.isEmpty()) return

        plugin.data.write { storage ->
            val claimed = online.filter { storage.claimDailyReward(it.day, it.position) }
            if (claimed.isEmpty()) return@write
            plugin.server.globalRegionScheduler.run(plugin) {
                for (reward in claimed) {
                    val player = plugin.server.getPlayer(reward.uuid) ?: continue
                    deliver(player, reward)
                }
            }
        }
    }

    private fun deliver(player: Player, reward: DailyRewardEntry) {
        val settings = plugin.configuration.dailyStats.rewards[reward.position] ?: return
        val replacements = arrayOf(
            "player" to player.name,
            "position" to reward.position.toString(),
            "kills" to reward.kills.toString(),
            "xp" to reward.xp.toString(),
            "streak" to reward.bestStreak.toString(),
            "best_streak" to reward.bestStreak.toString(),
            "score" to reward.score.toString(),
            "date" to reward.day,
            "day" to reward.day
        )

        for (command in settings.commands) {
            plugin.server.dispatchCommand(plugin.server.consoleSender, replace(command, replacements))
        }
        if (settings.broadcast.isNotBlank()) {
            plugin.server.broadcast(plugin.messages.parse(settings.broadcast, *replacements))
        }
    }

    private fun replace(text: String, replacements: Array<Pair<String, String>>): String {
        var result = text
        for ((name, value) in replacements) result = result.replace("{$name}", value)
        return result
    }

    private companion object {
        const val REWARD_POSITIONS = 3
    }
}
