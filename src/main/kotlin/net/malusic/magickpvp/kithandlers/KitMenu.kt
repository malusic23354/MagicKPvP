package net.malusic.magickpvp

import net.kyori.adventure.text.format.TextDecoration
import net.kyori.adventure.text.Component
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack

internal object MenuSupport {

    fun isEdge(slot: Int, size: Int): Boolean {
        val rows = size / 9
        val row = slot / 9
        val column = slot % 9
        return row == 0 || row == rows - 1 || column == 0 || column == 8
    }

    fun contentSlots(size: Int): List<Int> =
        (0 until size).filter { !isEdge(it, size) }.ifEmpty { (0 until size).toList() }

    fun previousSlot(size: Int) = size - 9 + 3

    fun nextSlot(size: Int) = size - 9 + 5

    fun decorate(plugin: PluginManager, inventory: Inventory, size: Int) {
        val material = plugin.configuration.decoration ?: return
        val pane = ItemStack(material)
        val meta = pane.itemMeta
        meta.isHideTooltip = true
        pane.itemMeta = meta
        for (slot in 0 until size) {
            if (isEdge(slot, size)) inventory.setItem(slot, pane)
        }
    }

    fun navItem(plugin: PluginManager, messageKey: String): ItemStack {
        val stack = ItemStack(Material.ARROW)
        val meta = stack.itemMeta
        meta.displayName(plugin.messages.component(messageKey))
        stack.itemMeta = meta
        return stack
    }

    interface BackedHolder : InventoryHolder {
        var backing: Inventory

        override fun getInventory(): Inventory = backing
    }

    fun createPage(
        plugin: PluginManager,
        holder: BackedHolder,
        size: Int,
        title: Component,
        current: Int,
        pageCount: Int
    ): Inventory {
        val inventory = plugin.server.createInventory(holder, size, title)
        holder.backing = inventory
        decorate(plugin, inventory, size)
        if (pageCount > 1) {
            if (current > 1) inventory.setItem(previousSlot(size), navItem(plugin, "previous-page"))
            if (current < pageCount) inventory.setItem(nextSlot(size), navItem(plugin, "next-page"))
        }
        return inventory
    }

    fun handleNavClick(
        plugin: PluginManager,
        slot: Int,
        size: Int,
        current: Int,
        pageCount: Int,
        open: (Int) -> Unit
    ) {
        if (pageCount <= 1) return
        if (slot == previousSlot(size) && current > 1) {
            later(plugin) { open(current - 1) }
        } else if (slot == nextSlot(size) && current < pageCount) {
            later(plugin) { open(current + 1) }
        }
    }

    fun later(plugin: PluginManager, action: () -> Unit) {
        plugin.server.globalRegionScheduler.run(plugin) { action() }
    }
}

class KitMenu(private val plugin: PluginManager) : Listener {

    private class MenuHolder(val page: Int, val preview: Boolean = false) : MenuSupport.BackedHolder {
        override lateinit var backing: Inventory
    }

    private class Placement(val kitId: String, val lore: List<String>, val displayItem: String? = null, val name: String? = null)

    private var pages: List<Map<Int, Placement>> = listOf(emptyMap())

    val pageCount: Int get() = pages.size

    fun rebuild() {
        val config = plugin.configuration
        val size = config.menuSize
        val built = ArrayList<MutableMap<Int, Placement>>()

        fun page(number: Int): MutableMap<Int, Placement> {
            while (built.size < number) built.add(HashMap())
            return built[number - 1]
        }
        repeat(config.menuPages) { page(it + 1) }

        val placed = HashSet<String>()
        val queue = LinkedHashMap<String, List<String>>()

        for (entry in config.kits) {
            val custom = plugin.itemLoader.get(entry.id) ?: continue
            if (custom.id in placed || custom.id in queue) continue

            val slot = entry.slot
            if (slot != null) {
                val target = page(entry.page)
                if (slot !in target) {
                    target[slot] = Placement(custom.id, entry.lore, entry.displayItem, entry.name)
                    placed += custom.id
                    continue
                }
                plugin.componentLogger.warn("Kit '${custom.id}' wanted slot $slot on page ${entry.page} which is taken, placing it automatically.")
            }
            queue[custom.id] = entry.lore
        }

        if (config.autoFill) {
            for (custom in plugin.itemLoader.all()) {
                if (custom.id !in placed && custom.id !in queue) queue[custom.id] = emptyList()
            }
        }

        val autoSlots = MenuSupport.contentSlots(size)
        var pageNumber = 1
        var cursor = 0
        for ((kitId, lore) in queue) {
            while (true) {
                val current = page(pageNumber)
                while (cursor < autoSlots.size && autoSlots[cursor] in current) cursor++
                if (cursor < autoSlots.size) {
                    current[autoSlots[cursor]] = Placement(kitId, lore, queueDisplayItem(kitId), queueName(kitId))
                    cursor++
                    break
                }
                pageNumber++
                cursor = 0
            }
        }

        pages = built
    }

    private fun queueDisplayItem(id: String): String? = plugin.configuration.kits.firstOrNull { it.id.equals(id, true) }?.displayItem

    private fun queueName(id: String): String? = plugin.configuration.kits.firstOrNull { it.id.equals(id, true) }?.name

    fun open(player: Player, page: Int = 1) {
        val config = plugin.configuration
        val currentPage = page.coerceIn(1, pageCount)
        val size = config.menuSize

        val holder = MenuHolder(currentPage)
        val title = plugin.messages.component(
            "menu-title",
            "page" to currentPage.toString(),
            "pages" to pageCount.toString()
        )
        val inventory = MenuSupport.createPage(plugin, holder, size, title, currentPage, pageCount)

        for ((slot, placement) in pages[currentPage - 1]) {
            kitIcon(player, placement)?.let { inventory.setItem(slot, it) }
        }

        player.openInventory(inventory)
    }

    @EventHandler
    fun onClick(event: InventoryClickEvent) {
        val holder = event.inventory.holder as? MenuHolder ?: return
        event.isCancelled = true
        if (holder.preview) return

        val player = event.whoClicked as? Player ?: return
        val slot = event.rawSlot
        val size = plugin.configuration.menuSize
        if (slot < 0 || slot >= event.inventory.size) return

        val placement = pages.getOrNull(holder.page - 1)?.get(slot)
        if (placement == null) {
            MenuSupport.handleNavClick(plugin, slot, size, holder.page, pageCount) { open(player, it) }
            return
        }

        if (event.isLeftClick) {
            leftClick(player, placement.kitId, holder.page)
        } else if (event.isRightClick) {
            rightClick(player, placement.kitId, holder.page)
        }
    }

    @EventHandler
    fun onDrag(event: InventoryDragEvent) {
        if (event.inventory.holder is MenuHolder) event.isCancelled = true
    }

    private fun leftClick(player: Player, kitId: String, page: Int) {
        if (plugin.kits.owns(player, kitId)) {
            MenuSupport.later(plugin) {
                if (plugin.kits.select(player, kitId) == KitResult.SUCCESS) player.closeInventory()
            }
            return
        }
        MenuSupport.later(plugin) {
            when (plugin.kits.buy(player, kitId)) {
                KitResult.SUCCESS -> open(player, page)
                KitResult.INSUFFICIENT_FUNDS -> player.closeInventory()
                else -> {}
            }
        }
    }

    private fun rightClick(player: Player, kitId: String, page: Int) {
        if (!plugin.kits.owns(player, kitId)) {
            MenuSupport.later(plugin) { openPreview(player, kitId) }
            return
        }
        MenuSupport.later(plugin) {
            if (plugin.sellConfirm.enabled) {
                plugin.sellConfirm.open(player, kitId, page)
            } else if (plugin.kits.sell(player, kitId) == KitResult.SUCCESS) {
                open(player, page)
            }
        }
    }

    private fun kitIcon(player: Player, placement: Placement): ItemStack? {
        val custom = plugin.itemLoader.get(placement.kitId) ?: return null
        val piece = custom.displayPiece(placement.displayItem) ?: return null
        val config = plugin.configuration
        val owned = plugin.kits.owns(player, custom.id)

        val stack = plugin.itemLoader.plainIcon(piece, if (owned) null else config.materialNotOwned)

        val meta = stack.itemMeta
        placement.name?.let {
            meta.displayName(plugin.messages.parse(it).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE))
        }
        val lore = (meta.lore() ?: emptyList()).toMutableList()
        placement.lore.forEach { lore += plugin.messages.parse(it) }

        val locked = !owned && !plugin.kits.requirementMet(player, custom)
        val status = when {
            owned -> config.loreBought
            locked -> config.loreLocked
            else -> config.loreNotOwned
        }
        val price = if (owned) custom.sellPrice else custom.buyPrice
        lore += plugin.messages.parse(
            status,
            "price" to plugin.economy.format(price),
            "requirement" to plugin.kits.requirementText(custom)
        )

        meta.lore(lore)
        stack.itemMeta = meta
        return stack
    }

    private fun openPreview(player: Player, kitId: String) {
        val kit = plugin.itemLoader.get(kitId) ?: return
        val size = plugin.configuration.menuSize
        val holder = MenuHolder(1, preview = true)
        val title = plugin.messages.component("menu-title", "page" to "1", "pages" to "1")
        val inventory = MenuSupport.createPage(plugin, holder, size, title, 1, 1)
        val slots = MenuSupport.contentSlots(size)
        kit.pieces.values.forEachIndexed { index, piece ->
            if (index < slots.size) inventory.setItem(slots[index], plugin.itemLoader.build(piece, tagged = false))
        }
        player.openInventory(inventory)
    }
}