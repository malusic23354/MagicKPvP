package net.malusic.magickpvp

import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.ItemStack

class TalismanMenu(private val plugin: PluginManager) : Listener {

    private class MenuHolder(val talismanId: String) : MenuSupport.BackedHolder {
        override lateinit var backing: Inventory
    }

    fun open(player: Player, id: String) {
        if (!plugin.configuration.talismans.enabled) {
            plugin.messages.send(player, "talisman-disabled")
            return
        }
        val definition = plugin.talismans.get(id) ?: return
        val gui = plugin.configuration.talismans.gui
        val holder = MenuHolder(definition.id)
        val title = plugin.messages.parse(gui.title, "talisman" to plugin.messages.plain(definition.name))
        val inventory = plugin.server.createInventory(holder, gui.size, title)
        holder.backing = inventory

        gui.filler?.let { material ->
            val pane = ItemStack(material)
            val meta = pane.itemMeta
            meta.isHideTooltip = true
            pane.itemMeta = meta
            for (slot in 0 until gui.size) inventory.setItem(slot, pane)
        }

        val base = baseReplacements(player, definition)
        setButton(inventory, gui.effect.slot, gui.effect, effectReplacements(player, definition, base))
        setButton(inventory, gui.cooldown.slot, gui.cooldown, cooldownReplacements(player, definition, base))
        setButton(inventory, gui.duration.slot, gui.duration, durationReplacements(player, definition, base))
        setButton(inventory, gui.info.slot, gui.info, base)
        setButton(inventory, gui.close.slot, gui.close, emptyMap())

        player.openInventory(inventory)
    }

    private fun baseReplacements(player: Player, definition: TalismanDefinition): MutableMap<String, String> {
        val progress = plugin.talismans.progress(player, definition.id)
        val level = plugin.talismans.effectiveLevel(definition, progress)
        val unlocked = plugin.talismans.isUnlocked(definition, progress)
        return mutableMapOf(
            "talisman" to plugin.messages.plain(definition.name),
            "effect" to plugin.talismans.effectName(definition),
            "level" to level.toString(),
            "max_level" to definition.maxLevel.toString(),
            "cooldown" to TalismanManager.formatTicks(plugin.talismans.currentCooldown(definition, progress)),
            "duration" to TalismanManager.formatTicks(plugin.talismans.currentDuration(definition, progress)),
            "status" to plugin.messages.raw(if (unlocked) "talisman-gui-ready" else "talisman-gui-locked")
        )
    }

    private fun effectReplacements(
        player: Player,
        definition: TalismanDefinition,
        base: MutableMap<String, String>
    ): Map<String, String> {
        val progress = plugin.talismans.progress(player, definition.id)
        val level = plugin.talismans.effectiveLevel(definition, progress)
        val unlocked = plugin.talismans.isUnlocked(definition, progress)
        val maxed = level >= definition.maxLevel
        val cost = when {
            !unlocked -> definition.unlockCost
            !maxed -> definition.effectUpgradeCost
            else -> 0.0
        }

        val replacements = HashMap(base)
        replacements["cost"] = plugin.talismans.money(cost)
        replacements["status"] = when {
            !unlocked -> status("talisman-gui-unlock", cost)
            maxed -> plugin.messages.raw("talisman-gui-max")
            else -> status("talisman-gui-upgrade", cost)
        }
        return replacements
    }

    private fun cooldownReplacements(
        player: Player,
        definition: TalismanDefinition,
        base: MutableMap<String, String>
    ): Map<String, String> {
        val progress = plugin.talismans.progress(player, definition.id)
        val next = definition.cooldownUpgrades.getOrNull(progress.cooldownLevel)
        val replacements = HashMap(base)
        replacements["next_cooldown"] = TalismanManager.formatTicks(
            plugin.talismans.currentCooldown(definition, progress, if (next == null) 0 else 1)
        )
        replacements["cost"] = plugin.talismans.money(next?.cost ?: 0.0)
        replacements["status"] = if (next == null) {
            plugin.messages.raw("talisman-gui-max")
        } else {
            status("talisman-gui-upgrade", next.cost)
        }
        return replacements
    }

    private fun durationReplacements(
        player: Player,
        definition: TalismanDefinition,
        base: MutableMap<String, String>
    ): Map<String, String> {
        val progress = plugin.talismans.progress(player, definition.id)
        val next = definition.durationUpgrades.getOrNull(progress.durationLevel)
        val replacements = HashMap(base)
        replacements["next_duration"] = TalismanManager.formatTicks(
            plugin.talismans.currentDuration(definition, progress, if (next == null) 0 else 1)
        )
        replacements["cost"] = plugin.talismans.money(next?.cost ?: 0.0)
        replacements["status"] = if (next == null) {
            plugin.messages.raw("talisman-gui-max")
        } else {
            status("talisman-gui-upgrade", next.cost)
        }
        return replacements
    }

    private fun status(key: String, cost: Double): String =
        plugin.messages.raw(key).replace("{cost}", plugin.talismans.money(cost))

    private fun setButton(
        inventory: Inventory,
        slot: Int,
        settings: TalismanButtonSettings,
        replacements: Map<String, String>
    ) {
        if (slot !in 0 until inventory.size) return
        inventory.setItem(slot, button(settings, replacements))
    }

    private fun button(settings: TalismanButtonSettings, replacements: Map<String, String>): ItemStack {
        val stack = plugin.itemLoader.icon(settings.material, settings.nexoId, "talisman-gui")
        val meta = stack.itemMeta
        val pairs = replacements.entries.map { it.key to it.value }.toTypedArray()
        meta.displayName(plugin.messages.parse(settings.name, *pairs))
        if (settings.lore.isNotEmpty()) meta.lore(settings.lore.map { plugin.messages.parse(it, *pairs) })
        if (settings.glow) meta.setEnchantmentGlintOverride(true)
        stack.itemMeta = meta
        return stack
    }

    @EventHandler
    fun onClick(event: InventoryClickEvent) {
        val holder = event.inventory.holder as? MenuHolder ?: return
        event.isCancelled = true

        val player = event.whoClicked as? Player ?: return
        val slot = event.rawSlot
        if (slot < 0 || slot >= event.inventory.size) return
        val gui = plugin.configuration.talismans.gui

        when (slot) {
            gui.effect.slot -> MenuSupport.later(plugin) {
                plugin.talismans.upgradeEffect(player, holder.talismanId)
                open(player, holder.talismanId)
            }
            gui.cooldown.slot -> MenuSupport.later(plugin) {
                plugin.talismans.upgradeCooldown(player, holder.talismanId)
                open(player, holder.talismanId)
            }
            gui.duration.slot -> MenuSupport.later(plugin) {
                plugin.talismans.upgradeDuration(player, holder.talismanId)
                open(player, holder.talismanId)
            }
            gui.close.slot -> MenuSupport.later(plugin) { player.closeInventory() }
        }
    }

    @EventHandler
    fun onDrag(event: InventoryDragEvent) {
        if (event.inventory.holder is MenuHolder) event.isCancelled = true
    }
}
