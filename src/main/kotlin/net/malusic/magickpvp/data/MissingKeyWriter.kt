package net.malusic.magickpvp

import org.bukkit.plugin.java.JavaPlugin
import java.io.File

object MissingKeyWriter {

    private val topLevelKey = Regex("^([^\\s#:][^:]*):")

    fun sync(plugin: JavaPlugin, fileName: String) {
        val file = File(plugin.dataFolder, fileName)
        if (!file.exists()) {
            plugin.saveResource(fileName, false)
            return
        }
        val rawDefaults = plugin.getResource(fileName)?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: return
        val text = file.readText(Charsets.UTF_8)
        val existing = text.lineSequence()
            .mapNotNull { topLevelKey.find(it)?.groupValues?.get(1)?.trim() }
            .toSet()

        val blocks = LinkedHashMap<String, StringBuilder>()
        var block: StringBuilder? = null
        for (line in rawDefaults.lineSequence()) {
            val key = topLevelKey.find(line)?.groupValues?.get(1)?.trim()
            if (key != null) {
                val created = StringBuilder()
                block = created
                blocks[key] = created
            }
            val current = block
            current?.append(line)?.append('\n')
        }

        val out = StringBuilder()
        for ((key, value) in blocks) {
            if (key in existing) continue
            out.append(value)
        }
        if (out.isEmpty()) return
        val prefix = if (text.isNotEmpty() && !text.endsWith("\n")) "\n" else ""
        file.appendText(prefix + out, Charsets.UTF_8)
    }
}
