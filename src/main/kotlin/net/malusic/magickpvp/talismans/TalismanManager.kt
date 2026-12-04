package net.malusic.magickpvp

import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.Registry
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.Action
import org.bukkit.event.entity.PlayerDeathEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import org.bukkit.potion.PotionEffect
import org.bukkit.potion.PotionEffectType
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class TalismanUpgrade(val cost: Double, val deltaTicks: Long)

data class TalismanDefinition(
    val id: String,
    val name: String,
    val material: Material,
    val nexoId: String?,
    val lore: List<String>,
    val glow: Boolean,
    val kits: Set<String>?,
    val effectType: PotionEffectType,
    val maxLevel: Int,
    val baseLevel: Int,
    val effectUpgradeCost: Double,
    val unlockCost: Double,
    val initialCooldownTicks: Long,
    val initialDurationTicks: Long,
    val cooldownUpgrades: List<TalismanUpgrade>,
    val durationUpgrades: List<TalismanUpgrade>
)

class TalismanManager(private val plugin: PluginManager) : Listener {

    private val itemKey = NamespacedKey(plugin, "talisman_id")

    private var definitions: Map<String, TalismanDefinition> = emptyMap()
    private val progressByPlayer = ConcurrentHashMap<UUID, ConcurrentHashMap<String, TalismanProgressData>>()
    private val cooldowns = ConcurrentHashMap<UUID, ConcurrentHashMap<String, Long>>()

    val all: Collection<TalismanDefinition> get() = definitions.values
    val ids: Set<String> get() = definitions.keys

    fun load() {
        val file = File(plugin.dataFolder, "talisman.yml")
        if (!file.exists()) plugin.saveResource("talisman.yml", false)
        val yaml = YamlConfiguration.loadConfiguration(file)

        val loaded = LinkedHashMap<String, TalismanDefinition>()
        for (key in yaml.getKeys(false)) {
            val section = yaml.getConfigurationSection(key) ?: continue
            val definition = parse(key, section) ?: continue
            if (loaded.keys.any { it.equals(definition.id, ignoreCase = true) }) {
                plugin.componentLogger.warn("talisman.yml defines talisman '${definition.id}' more than once, ignoring the duplicate.")
                continue
            }
            loaded[definition.id] = definition
        }
        definitions = loaded
        cooldowns.clear()
        plugin.componentLogger.info("Loaded ${loaded.size} talisman(s) from talisman.yml.")
    }

    fun get(id: String?): TalismanDefinition? {
        if (id == null) return null
        return definitions[id] ?: definitions.values.firstOrNull { it.id.equals(id, ignoreCase = true) }
    }

    fun forKit(kitId: String): TalismanDefinition? {
        val key = kitId.lowercase()
        return definitions.values.firstOrNull { it.kits?.contains(key) == true }
            ?: definitions.values.firstOrNull { it.id.equals(kitId, ignoreCase = true) }
            ?: definitions.values.firstOrNull { it.kits == null }
    }

    fun forPlayer(player: Player): TalismanDefinition? {
        plugin.kits.activeKitId(player)?.let { forKit(it) }?.let { return it }
        for (stack in sequenceOf(player.inventory.itemInMainHand, player.inventory.itemInOffHand)) {
            talismanId(stack)?.let { get(it) }?.let { return it }
        }
        return definitions.values.singleOrNull()
    }

    fun isTalisman(stack: ItemStack?): Boolean = talismanId(stack) != null

    fun talismanId(stack: ItemStack?): String? {
        if (stack == null || stack.type.isAir || !stack.hasItemMeta()) return null
        return stack.persistentDataContainer.get(itemKey, PersistentDataType.STRING)
    }

    fun cache(uuid: UUID, data: Map<String, TalismanProgressData>) {
        progressByPlayer[uuid] = ConcurrentHashMap(data)
    }

    fun uncache(uuid: UUID) {
        progressByPlayer.remove(uuid)
        cooldowns.remove(uuid)
    }

    fun progress(player: Player, id: String): TalismanProgressData =
        progressByPlayer[player.uniqueId]?.get(id) ?: TalismanProgressData()

    fun effectiveLevel(definition: TalismanDefinition, progress: TalismanProgressData): Int = when {
        progress.effectLevel > 0 -> progress.effectLevel
        definition.unlockCost <= 0.0 -> definition.baseLevel
        else -> 0
    }

    fun isUnlocked(definition: TalismanDefinition, progress: TalismanProgressData): Boolean =
        effectiveLevel(definition, progress) > 0

    fun currentCooldown(
        definition: TalismanDefinition,
        progress: TalismanProgressData,
        extraLevels: Int = 0
    ): Long {
        var total = definition.initialCooldownTicks
        val levels = (progress.cooldownLevel + extraLevels).coerceIn(0, definition.cooldownUpgrades.size)
        for (index in 0 until levels) total += definition.cooldownUpgrades[index].deltaTicks
        return total.coerceAtLeast(0L)
    }

    fun currentDuration(
        definition: TalismanDefinition,
        progress: TalismanProgressData,
        extraLevels: Int = 0
    ): Long {
        var total = definition.initialDurationTicks
        val levels = (progress.durationLevel + extraLevels).coerceIn(0, definition.durationUpgrades.size)
        for (index in 0 until levels) total += definition.durationUpgrades[index].deltaTicks
        return total.coerceAtLeast(1L)
    }

    fun give(player: Player, kitId: String) {
        if (!plugin.configuration.talismans.enabled) return
        val definition = forKit(kitId) ?: return

        remove(player)
        val stack = buildItem(player, definition)
        val slot = plugin.configuration.talismans.slot
        val current = if (slot in 0 until player.inventory.size) player.inventory.getItem(slot) else null
        if (slot >= 0 && (current == null || current.type.isAir)) {
            player.inventory.setItem(slot, stack)
        } else {
            player.inventory.addItem(stack).values.forEach { player.world.dropItemNaturally(player.location, it) }
        }
    }

    fun remove(player: Player) {
        val contents = player.inventory.contents
        for (slot in contents.indices) {
            if (isTalisman(contents[slot])) player.inventory.setItem(slot, null)
        }
    }

    fun buildItem(player: Player, definition: TalismanDefinition): ItemStack {
        val messages = plugin.messages
        val stack = plugin.itemLoader.icon(definition.material, definition.nexoId, "talisman:${definition.id}")
        val meta = stack.itemMeta
        meta.displayName(messages.parse(definition.name))

        val lore = definition.lore.map { messages.parse(it) }.toMutableList()
        val progress = progress(player, definition.id)
        val level = effectiveLevel(definition, progress)
        val unlocked = isUnlocked(definition, progress)

        lore += messages.component(
            "talisman-item-effect",
            "effect" to effectName(definition),
            "level" to level.toString(),
            "max_level" to definition.maxLevel.toString()
        )
        lore += messages.component(
            "talisman-item-cooldown",
            "cooldown" to formatTicks(currentCooldown(definition, progress))
        )
        lore += messages.component(
            "talisman-item-duration",
            "duration" to formatTicks(currentDuration(definition, progress))
        )
        if (unlocked) {
            lore += messages.component("talisman-item-hint")
        } else {
            lore += messages.component("talisman-item-locked", "cost" to money(definition.unlockCost))
        }

        meta.lore(lore)
        if (definition.glow) meta.setEnchantmentGlintOverride(true)
        meta.persistentDataContainer.set(itemKey, PersistentDataType.STRING, definition.id)
        stack.itemMeta = meta
        return stack
    }

    fun activate(player: Player, stack: ItemStack): Boolean {
        if (!plugin.configuration.talismans.enabled) {
            plugin.messages.send(player, "talisman-disabled")
            return true
        }
        val definition = get(talismanId(stack)) ?: return false

        if (!player.hasPermission("magickpvp.talisman")) {
            plugin.messages.send(player, "no-permission")
            return true
        }
        if (plugin.configuration.talismans.blockInSpawn && inSpawnRegion(player)) {
            plugin.messages.send(player, "talisman-spawn-blocked")
            return true
        }

        val progress = progress(player, definition.id)
        if (!isUnlocked(definition, progress)) {
            plugin.messages.send(
                player, "talisman-not-unlocked",
                "talisman" to plugin.messages.plain(definition.name),
                "cost" to money(definition.unlockCost)
            )
            return true
        }

        val left = cooldownLeft(player, definition)
        if (left > 0L) {
            plugin.messages.send(
                player, "talisman-cooldown",
                "talisman" to plugin.messages.plain(definition.name),
                "time" to ((left + 999L) / 1000L).toString()
            )
            return true
        }

        val duration = currentDuration(definition, progress)
        val level = effectiveLevel(definition, progress)
        player.removePotionEffect(definition.effectType)
        player.addPotionEffect(
            PotionEffect(
                definition.effectType,
                duration.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                (level - 1).coerceAtLeast(0),
                false,
                false,
                true
            )
        )

        val cooldown = currentCooldown(definition, progress)
        if (cooldown > 0L) {
            cooldowns.getOrPut(player.uniqueId) { ConcurrentHashMap() }[definition.id] =
                System.currentTimeMillis() + cooldown * 50L
        }

        plugin.messages.send(
            player, "talisman-activated",
            "talisman" to plugin.messages.plain(definition.name),
            "duration" to formatTicks(duration)
        )
        return true
    }

    fun upgradeEffect(player: Player, id: String): Boolean {
        val definition = get(id) ?: return false
        val progress = progress(player, definition.id)

        if (!isUnlocked(definition, progress)) {
            if (!pay(player, definition.unlockCost)) return false
            val next = progress.copy(effectLevel = definition.baseLevel)
            saveProgress(player, definition.id, next)
            plugin.messages.send(
                player, "talisman-unlocked",
                "talisman" to plugin.messages.plain(definition.name),
                "cost" to money(definition.unlockCost)
            )
            return true
        }

        val level = effectiveLevel(definition, progress)
        if (level >= definition.maxLevel) {
            plugin.messages.send(
                player, "talisman-max-level",
                "talisman" to plugin.messages.plain(definition.name)
            )
            return false
        }
        if (!pay(player, definition.effectUpgradeCost)) return false

        val next = progress.copy(effectLevel = level + 1)
        saveProgress(player, definition.id, next)
        plugin.messages.send(
            player, "talisman-upgraded",
            "talisman" to plugin.messages.plain(definition.name),
            "track" to plugin.messages.raw("talisman-track-effect")
        )
        return true
    }

    fun upgradeCooldown(player: Player, id: String): Boolean {
        val definition = get(id) ?: return false
        val progress = progress(player, definition.id)
        val upgrade = definition.cooldownUpgrades.getOrNull(progress.cooldownLevel)
        if (upgrade == null) {
            plugin.messages.send(
                player, "talisman-max-level",
                "talisman" to plugin.messages.plain(definition.name)
            )
            return false
        }
        if (!pay(player, upgrade.cost)) return false

        saveProgress(player, definition.id, progress.copy(cooldownLevel = progress.cooldownLevel + 1))
        plugin.messages.send(
            player, "talisman-upgraded",
            "talisman" to plugin.messages.plain(definition.name),
            "track" to plugin.messages.raw("talisman-track-cooldown")
        )
        return true
    }

    fun upgradeDuration(player: Player, id: String): Boolean {
        val definition = get(id) ?: return false
        val progress = progress(player, definition.id)
        val upgrade = definition.durationUpgrades.getOrNull(progress.durationLevel)
        if (upgrade == null) {
            plugin.messages.send(
                player, "talisman-max-level",
                "talisman" to plugin.messages.plain(definition.name)
            )
            return false
        }
        if (!pay(player, upgrade.cost)) return false

        saveProgress(player, definition.id, progress.copy(durationLevel = progress.durationLevel + 1))
        plugin.messages.send(
            player, "talisman-upgraded",
            "talisman" to plugin.messages.plain(definition.name),
            "track" to plugin.messages.raw("talisman-track-duration")
        )
        return true
    }

    fun cooldownLeft(player: Player, definition: TalismanDefinition): Long {
        val expiresAt = cooldowns[player.uniqueId]?.get(definition.id) ?: return 0L
        val left = expiresAt - System.currentTimeMillis()
        return if (left > 0L) left else 0L
    }

    fun inSpawnRegion(player: Player): Boolean {
        if (plugin.combat.zoneCheck != null) return plugin.combat.arenaAllowed(player)
        if (!plugin.spawn.isDefined) return false
        return plugin.spawn.isNear(player, plugin.configuration.talismans.spawnRadius)
    }

    fun regionKnown(): Boolean = plugin.combat.zoneCheck != null || plugin.spawn.isDefined

    fun effectName(definition: TalismanDefinition): String =
        definition.effectType.key.key.replace('_', ' ').replaceFirstChar { it.uppercase() }

    fun money(amount: Double): String = plugin.economy.format(amount)

    private fun saveProgress(player: Player, id: String, next: TalismanProgressData) {
        progressByPlayer.getOrPut(player.uniqueId) { ConcurrentHashMap() }[id] = next
        plugin.data.write { it.saveTalisman(player.uniqueId, id, next) }
    }

    private fun pay(player: Player, amount: Double): Boolean {
        if (amount <= 0.0) return true
        if (!plugin.economy.available) {
            plugin.messages.send(player, "no-economy")
            return false
        }
        if (!plugin.economy.has(player, amount) || !plugin.economy.withdraw(player, amount)) {
            plugin.messages.send(player, "insufficient-funds")
            return false
        }
        return true
    }

    @EventHandler
    fun onInteract(event: PlayerInteractEvent) {
        if (event.action == Action.PHYSICAL) return
        if (event.hand != EquipmentSlot.HAND) return
        val stack = event.item ?: return
        val definition = get(talismanId(stack)) ?: return
        val player = event.player

        if (player.isSneaking) {
            event.isCancelled = true
            if (!inSpawnRegion(player) && regionKnown()) {
                plugin.messages.send(player, "talisman-upgrade-spawn-only")
                return
            }
            plugin.talismanMenu.open(player, definition.id)
            return
        }

        if (event.action == Action.RIGHT_CLICK_AIR || event.action == Action.RIGHT_CLICK_BLOCK) {
            event.isCancelled = true
            activate(player, stack)
        }
    }

    @EventHandler
    fun onQuit(event: PlayerQuitEvent) {
        cooldowns.remove(event.player.uniqueId)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onDeath(event: PlayerDeathEvent) {
        if (plugin.configuration.cooldownResetOnDeath) cooldowns.remove(event.entity.uniqueId)
    }

    private fun parse(id: String, section: ConfigurationSection): TalismanDefinition? {
        val nexo = section.getString("nexo")?.trim()?.takeIf { it.isNotEmpty() }
        val source = plugin.itemLoader.nexoItemSource
        val material = section.getString("material")
            ?.let { Material.matchMaterial(it) }
            ?.takeIf { it.isItem && !it.isAir }

        if (nexo != null && source == null) {
            plugin.componentLogger.warn(
                "Talisman '$id' sets nexo '$nexo' but Nexo is not installed; a valid material is required."
            )
        }
        if (nexo != null && source != null && !source.exists(nexo) && material == null) {
            plugin.componentLogger.warn(
                "Talisman '$id' references Nexo item '$nexo' which does not exist and has no material fallback, skipping it."
            )
            return null
        }
        if (material == null && (nexo == null || source == null)) {
            plugin.componentLogger.warn(
                "Talisman '$id' has no valid material and no usable Nexo item, skipping it."
            )
            return null
        }

        val effectSection = section.getConfigurationSection("effect")
        if (effectSection == null) {
            plugin.componentLogger.warn("Talisman '$id' needs an effect section, skipping it.")
            return null
        }
        val effectKeys = effectSection.getKeys(false)
        if (effectKeys.isEmpty()) {
            plugin.componentLogger.warn("Talisman '$id' needs one effect, skipping it.")
            return null
        }
        if (effectKeys.size > 1) {
            plugin.componentLogger.warn(
                "Talisman '$id' has ${effectKeys.size} effects but only one is supported, using '${effectKeys.first()}'."
            )
        }
        val effectKey = effectKeys.first()
        val effectType = effectType(effectKey)
        if (effectType == null) {
            plugin.componentLogger.warn("Talisman '$id' has an unknown potion effect '$effectKey', skipping it.")
            return null
        }
        val effect = effectSection.getConfigurationSection(effectKey)
        if (effect == null) {
            plugin.componentLogger.warn("Talisman '$id' has an invalid effect '$effectKey', skipping it.")
            return null
        }

        val baseLevel = effect.getInt("base-lvl", 1).coerceAtLeast(1)
        val maxLevel = effect.getInt("max-lvl", baseLevel).coerceAtLeast(baseLevel)
        val effectUpgradeCost = effect.getDouble("effect-upgrade-cost", 0.0).coerceAtLeast(0.0)
        val unlockCost = if (effect.contains("unlock-cost")) {
            effect.getDouble("unlock-cost", 0.0).coerceAtLeast(0.0)
        } else {
            effectUpgradeCost
        }

        val kits = buildSet {
            section.getString("kit")?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it.lowercase()) }
            section.getStringList("kits")
                .map { it.trim().lowercase() }
                .filter { it.isNotEmpty() }
                .forEach { add(it) }
        }.takeIf { it.isNotEmpty() }

        return TalismanDefinition(
            id = id,
            name = section.getString("name") ?: id,
            material = material ?: Material.PAPER,
            nexoId = nexo?.takeIf { source != null },
            lore = section.getStringList("lore"),
            glow = section.getBoolean("glow", false),
            kits = kits,
            effectType = effectType,
            maxLevel = maxLevel,
            baseLevel = baseLevel,
            effectUpgradeCost = effectUpgradeCost,
            unlockCost = unlockCost,
            initialCooldownTicks = parseSignedTicks(effect.getString("initial-cooldown"), DEFAULT_COOLDOWN)
                .coerceAtLeast(0L),
            initialDurationTicks = parseSignedTicks(effect.getString("initial-duration"), DEFAULT_DURATION)
                .coerceAtLeast(1L),
            cooldownUpgrades = parseUpgrades(
                id, effect.getConfigurationSection("cooldown-cost"), listOf("cooldown", "amount", "delta")
            ),
            durationUpgrades = parseUpgrades(
                id, effect.getConfigurationSection("duration-cost"), listOf("duration", "cooldown", "amount", "delta")
            )
        )
    }

    private fun parseUpgrades(
        talismanId: String,
        section: ConfigurationSection?,
        deltaKeys: List<String>
    ): List<TalismanUpgrade> {
        if (section == null) return emptyList()
        return section.getKeys(false)
            .sortedBy { trailingNumber(it) ?: Int.MAX_VALUE }
            .mapNotNull { key ->
                val upgrade = section.getConfigurationSection(key) ?: run {
                    plugin.componentLogger.warn("Talisman '$talismanId' has an invalid upgrade '$key', skipping it.")
                    null
                } ?: return@mapNotNull null
                val cost = upgrade.getDouble("cost", 0.0).coerceAtLeast(0.0)
                val raw = deltaKeys.firstNotNullOfOrNull { path ->
                    upgrade.getString(path)?.takeIf { it.isNotBlank() }
                }
                val delta = parseSignedTicks(raw, 0L)
                TalismanUpgrade(cost, delta)
            }
    }

    private fun trailingNumber(key: String): Int? =
        Regex("(\\d+)$").find(key)?.groupValues?.getOrNull(1)?.toIntOrNull()

    private fun effectType(raw: String): PotionEffectType? =
        runCatching { NamespacedKey.minecraft(raw.trim().lowercase()) }
            .getOrNull()
            ?.let { Registry.EFFECT.get(it) }

    companion object {
        private const val DEFAULT_COOLDOWN = 1200L
        private const val DEFAULT_DURATION = 140L

        fun parseSignedTicks(raw: String?, default: Long): Long {
            if (raw.isNullOrBlank()) return default
            val text = raw.trim().lowercase()
            val sign = if (text.startsWith("-")) -1 else 1
            val body = text.removePrefix("+").removePrefix("-").trim()
            val number = body.takeWhile { it.isDigit() || it == '.' }.toDoubleOrNull() ?: return default
            val unit = body.dropWhile { it.isDigit() || it == '.' }.trim()
            val ticks = when (unit) {
                "t", "tick", "ticks" -> number
                "ms" -> number / 50.0
                "m", "min", "mins", "minute", "minutes" -> number * 1200.0
                "h", "hour", "hours" -> number * 72000.0
                else -> number * 20.0
            }
            return (ticks * sign).toLong()
        }

        fun formatTicks(ticks: Long): String {
            val totalSeconds = ticks / 20.0
            if (totalSeconds < 1.0) return "${ticks.coerceAtLeast(0L)}t"
            if (totalSeconds < 60.0) {
                return if (totalSeconds % 1.0 == 0.0) "${totalSeconds.toInt()}s"
                else String.format(java.util.Locale.US, "%.1fs", totalSeconds)
            }
            val minutes = (totalSeconds / 60.0).toInt()
            val seconds = (totalSeconds % 60.0).toInt()
            return if (seconds == 0) "${minutes}m" else "${minutes}m ${seconds}s"
        }
    }
}
