package com.nuvio.app.features.settings

import com.nuvio.app.features.player.desktop.DesktopHostOs

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

internal object MacAppIconUpdater {
    fun updateAsync(icon: AppIconOption, onComplete: () -> Unit) {
        Thread({
            try {
                update(icon)
            } finally {
                onComplete()
            }
        }, "Rooster TV macOS app icon updater").apply { isDaemon = false }.start()
    }

    private fun update(icon: AppIconOption) {
        if (DesktopHostOs.current != DesktopHostOs.MACOS) return
        runCatching {
            val appBundle = applicationBundle() ?: return@runCatching
            val destination = bundleIconFile(appBundle) ?: return@runCatching
            val resource = "icons/app-icon-${icon.key}-transparent.icns"
            Thread.currentThread().contextClassLoader.getResourceAsStream(resource)?.use { input ->
                Files.copy(input, destination, StandardCopyOption.REPLACE_EXISTING)
            }
        }
    }

    // jpackage names the bundle icon after the app, but the plist is the source of truth.
    private fun bundleIconFile(appBundle: Path): Path? {
        val resources = appBundle.resolve("Contents/Resources")
        val plist = appBundle.resolve("Contents/Info.plist")
        val declared = runCatching { Files.readString(plist) }
            .getOrNull()
            ?.let { Regex("<key>CFBundleIconFile</key>\\s*<string>([^<]+)</string>").find(it)?.groupValues?.get(1) }
            ?.trim()
            ?.takeIf(String::isNotBlank)
            ?.let { if (it.endsWith(".icns")) it else "$it.icns" }
            ?.let(resources::resolve)
            ?.takeIf(Files::exists)
        if (declared != null) return declared
        if (!Files.isDirectory(resources)) return null
        Files.list(resources).use { list ->
            return list.filter { it.fileName.toString().endsWith(".icns") }.findFirst().orElse(null)
        }
    }

    fun restartAsync() {
        Thread({
            runCatching {
                Thread.sleep(900)
                val appBundle = applicationBundle() ?: return@runCatching
                ProcessBuilder("open", appBundle.toString()).start()
                kotlin.system.exitProcess(0)
            }
        }, "Rooster TV macOS app restart").apply {
            isDaemon = false
            start()
        }
    }

    private fun applicationBundle(): Path? {
        var path = System.getProperty("compose.application.home")?.let(Path::of) ?: return null
        while (true) {
            if (path.fileName?.toString()?.endsWith(".app") == true) return path
            path = path.parent ?: return null
        }
    }
}