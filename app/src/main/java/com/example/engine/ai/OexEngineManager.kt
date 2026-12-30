package com.example.engine.ai

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.FileOutputStream

data class DiscoveredEngine(
    val id: String,
    val name: String,
    val fileName: String,
    val packageName: String,
    val authority: String? = null,
    val targetAbi: String? = null,
    val license: String? = null,
    val nativeLibPath: String? = null,
    val isBuiltIn: Boolean = false,
) {
    val contentUriString: String?
        get() = if (!authority.isNullOrBlank() && fileName.isNotBlank()) {
            "content://$authority/$fileName"
        } else {
            null
        }

    val badgeText: String
        get() = if (isBuiltIn) "Built-in Engine" else "$name (OEX)"

    companion object {
        const val BUILTIN_ID = "builtin"

        val BUILT_IN = DiscoveredEngine(
            id = BUILTIN_ID,
            name = "Built-in Kotlin Engine",
            fileName = "",
            packageName = "Built into app",
            isBuiltIn = true,
        )
    }
}

data class OexScanResult(
    val engines: List<DiscoveredEngine>,
    val matchedPackageCount: Int,
    val matchedPackages: List<String> = emptyList(),
    val errors: List<String> = emptyList(),
) {
    val debugSummary: String
        get() = buildString {
            append("OEX scan: ")
            append(matchedPackageCount)
            append(if (matchedPackageCount == 1) " pkg matched" else " pkgs matched")
            if (matchedPackages.isNotEmpty()) {
                append(" (")
                append(matchedPackages.joinToString(", "))
                append(')')
            }
            if (errors.isNotEmpty()) {
                append(" · ")
                append(errors.joinToString(" | "))
            }
        }
}

/**
 * Dependency-free Open Exchange (OEX) chess engine discovery and binary resolver.
 * Uses Android's PackageManager and ContentResolver directly with zero external libraries.
 */
class OexEngineManager(
    private val context: Context?,
) {
    private val prefs = context?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadSelectedEngineId(): String =
        prefs?.getString(KEY_SELECTED_ENGINE_ID, DiscoveredEngine.BUILTIN_ID)
            ?: DiscoveredEngine.BUILTIN_ID

    fun saveSelectedEngineId(engineId: String) {
        prefs?.edit()?.putString(KEY_SELECTED_ENGINE_ID, engineId)?.apply()
    }

    /**
     * Scans installed apps implementing `intent.chess.provider.ENGINE` across
     * activities, services, and content providers with `GET_META_DATA`.
     * Captures raw match counts and parse errors instead of swallowing exceptions.
     */
    suspend fun discoverEnginesWithDebug(): OexScanResult = withContext(Dispatchers.IO) {
        val ctx = context ?: return@withContext OexScanResult(
            engines = listOf(DiscoveredEngine.BUILT_IN),
            matchedPackageCount = 0,
        )
        val pm = ctx.packageManager
        val intent = Intent(OEX_ACTION)
        val supportedAbis = Build.SUPPORTED_ABIS?.toList().orEmpty()
        val errors = mutableListOf<String>()

        val resolveInfos = mutableListOf<ResolveInfo>()

        // 1. Activities
        try {
            val activities = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(
                    intent,
                    PackageManager.ResolveInfoFlags.of(PackageManager.GET_META_DATA.toLong()),
                )
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(intent, PackageManager.GET_META_DATA)
            }
            resolveInfos.addAll(activities)
        } catch (e: Exception) {
            errors.add("Activities query: ${e.javaClass.simpleName}: ${e.message}")
        }

        // 2. Services
        try {
            val services = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentServices(
                    intent,
                    PackageManager.ResolveInfoFlags.of(PackageManager.GET_META_DATA.toLong()),
                )
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentServices(intent, PackageManager.GET_META_DATA)
            }
            resolveInfos.addAll(services)
        } catch (e: Exception) {
            errors.add("Services query: ${e.javaClass.simpleName}: ${e.message}")
        }

        // 3. Content Providers
        try {
            val providers = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentContentProviders(
                    intent,
                    PackageManager.ResolveInfoFlags.of(PackageManager.GET_META_DATA.toLong()),
                )
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentContentProviders(intent, PackageManager.GET_META_DATA)
            }
            resolveInfos.addAll(providers)
        } catch (e: Exception) {
            errors.add("Providers query: ${e.javaClass.simpleName}: ${e.message}")
        }

        val matchedPackages = linkedSetOf<String>()
        val discovered = linkedMapOf<String, DiscoveredEngine>()
        discovered[DiscoveredEngine.BUILTIN_ID] = DiscoveredEngine.BUILT_IN

        val packageAuthorities = mutableMapOf<String, String>()
        for (info in resolveInfos) {
            val providerPkg = info.providerInfo?.packageName
            val authority = info.providerInfo?.authority
            if (!providerPkg.isNullOrBlank() && !authority.isNullOrBlank()) {
                packageAuthorities.putIfAbsent(providerPkg, authority)
            }
        }

        val packagesWithEngines = mutableSetOf<String>()
        val packageErrors = linkedMapOf<String, MutableList<String>>()

        for (info in resolveInfos) {
            val componentPkg = info.activityInfo?.packageName
                ?: info.serviceInfo?.packageName
                ?: info.providerInfo?.packageName
                ?: continue
            matchedPackages.add(componentPkg)

            val defaultAuthority = info.providerInfo?.authority ?: packageAuthorities[componentPkg]
            val componentMeta = info.activityInfo?.metaData
                ?: info.serviceInfo?.metaData
                ?: info.providerInfo?.metaData

            try {
                val resources = pm.getResourcesForApplication(componentPkg)
                val appInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getApplicationInfo(
                        componentPkg,
                        PackageManager.ApplicationInfoFlags.of(PackageManager.GET_META_DATA.toLong()),
                    )
                } else {
                    @Suppress("DEPRECATION")
                    pm.getApplicationInfo(componentPkg, PackageManager.GET_META_DATA)
                }
                val sourceNativeLibDir = appInfo.nativeLibraryDir
                val xmlResId = resolveEngineListResId(
                    componentMeta = componentMeta,
                    applicationMeta = appInfo.metaData,
                    resources = resources,
                    packageName = componentPkg,
                )

                if (xmlResId == 0) {
                    packageErrors.getOrPut(componentPkg) { mutableListOf() }
                        .add("$componentPkg: enginelist.xml metadata missing")
                    continue
                }

                resources.getXml(xmlResId).use { parser ->
                    val parsed = parseEngineListXml(
                        parser = parser,
                        packageName = componentPkg,
                        defaultAuthority = defaultAuthority,
                        supportedAbis = supportedAbis,
                        sourceNativeLibDir = sourceNativeLibDir,
                    )
                    if (parsed.isEmpty()) {
                        packageErrors.getOrPut(componentPkg) { mutableListOf() }
                            .add("$componentPkg: no compatible <engine> entries found")
                    } else {
                        packagesWithEngines.add(componentPkg)
                    }
                    for (engine in parsed) {
                        val existing = discovered[engine.id]
                        val shouldReplace = when {
                            existing == null -> true
                            abiRank(engine.targetAbi, supportedAbis) < abiRank(existing.targetAbi, supportedAbis) -> true
                            abiRank(engine.targetAbi, supportedAbis) == abiRank(existing.targetAbi, supportedAbis) &&
                                existing.authority.isNullOrBlank() && !engine.authority.isNullOrBlank() -> true
                            else -> false
                        }
                        if (shouldReplace) {
                            discovered[engine.id] = engine
                        }
                    }
                }
            } catch (e: Exception) {
                packageErrors.getOrPut(componentPkg) { mutableListOf() }
                    .add("$componentPkg: ${e.javaClass.simpleName}: ${e.message ?: "parse failed"}")
            }
        }

        for ((pkg, pkgErrs) in packageErrors) {
            if (pkg !in packagesWithEngines) {
                errors.addAll(pkgErrs.distinct())
            }
        }

        OexScanResult(
            engines = discovered.values.toList(),
            matchedPackageCount = matchedPackages.size,
            matchedPackages = matchedPackages.toList(),
            errors = errors,
        )
    }

    suspend fun discoverEngines(): List<DiscoveredEngine> = discoverEnginesWithDebug().engines

    private fun resolveEngineListResId(
        componentMeta: Bundle?,
        applicationMeta: Bundle?,
        resources: android.content.res.Resources,
        packageName: String,
    ): Int {
        // Primary: exact OEX metadata key on component
        val fromComponent = componentMeta?.let { extractEngineListResId(it, resources, packageName) } ?: 0
        if (fromComponent != 0) return fromComponent

        // Secondary: exact OEX metadata key on <application>
        val fromApp = applicationMeta?.let { extractEngineListResId(it, resources, packageName) } ?: 0
        if (fromApp != 0) return fromApp

        // Fallback: look up res/xml/enginelist.xml directly in the external package
        return resources.getIdentifier("enginelist", "xml", packageName)
    }

    private fun extractEngineListResId(
        meta: Bundle,
        resources: android.content.res.Resources,
        packageName: String,
    ): Int {
        val byKey = meta.getInt(OEX_ACTION, 0)
        if (byKey != 0) return byKey

        // Some OEX apps declare a string reference or alternate key pointing to enginelist
        for (key in meta.keySet()) {
            if (key.contains("ENGINE", ignoreCase = true) || key.contains("enginelist", ignoreCase = true)) {
                val resId = meta.getInt(key, 0)
                if (resId != 0) return resId
                val strVal = meta.getString(key)?.trim()
                if (!strVal.isNullOrEmpty()) {
                    val cleanName = strVal.removePrefix("@xml/").removeSuffix(".xml")
                    val resolved = resources.getIdentifier(cleanName, "xml", packageName)
                    if (resolved != 0) return resolved
                }
            }
        }
        return 0
    }

    /**
     * Resolves a runnable binary file for the selected OEX engine.
     *
     * Prefers the source app's read-only `nativeLibraryDir` first (avoids Android 10+ W^X blocks),
     * then copies via `ContentResolver` into private `noBackupFilesDir` if needed.
     */
    suspend fun resolveExecutable(engine: DiscoveredEngine): Result<File> = withContext(Dispatchers.IO) {
        if (engine.isBuiltIn) {
            return@withContext Result.failure(IllegalArgumentException("Built-in engine has no external binary"))
        }

        // 1. Direct native library path (exec-safe on Android 10+)
        engine.nativeLibPath?.let { path ->
            val direct = File(path)
            if (direct.isFile && direct.canExecute()) {
                return@withContext Result.success(direct)
            }
        }

        val ctx = context ?: return@withContext Result.failure(
            IllegalStateException("Android context unavailable for OEX resolution")
        )

        // 2. Copy via ContentResolver into app's private directory if needed
        val uriString = engine.contentUriString
            ?: return@withContext Result.failure(
                IllegalStateException("${engine.name} did not expose a readable content URI")
            )

        val safeName = "${engine.packageName}_${engine.fileName}"
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val cacheDir = File(ctx.noBackupFilesDir, "oex_engines").apply { mkdirs() }
        val targetFile = File(cacheDir, safeName)

        if (targetFile.isFile && targetFile.length() > 0L && targetFile.canExecute()) {
            return@withContext Result.success(targetFile)
        }

        return@withContext runCatching {
            val uri = Uri.parse(uriString)
            val tempFile = File(cacheDir, "$safeName.tmp")
            val input = ctx.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("Could not open ${engine.name} binary stream")

            input.use { src ->
                FileOutputStream(tempFile).use { dst ->
                    src.copyTo(dst)
                }
            }

            if (tempFile.length() == 0L) {
                tempFile.delete()
                throw IllegalStateException("${engine.name} returned an empty binary file")
            }

            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }

            targetFile.setExecutable(true, true)
            targetFile.setReadable(true, true)
            if (!targetFile.canExecute()) {
                throw SecurityException("Android blocked executing copied binary for ${engine.name}")
            }
            targetFile
        }
    }

    companion object {
        const val OEX_ACTION = "intent.chess.provider.ENGINE"
        private const val PREFS_NAME = "chess_prefs"
        private const val KEY_SELECTED_ENGINE_ID = "selected_engine_id"

        internal fun parseEngineListXml(
            parser: XmlPullParser,
            packageName: String,
            defaultAuthority: String?,
            supportedAbis: List<String>,
            sourceNativeLibDir: String?,
        ): List<DiscoveredEngine> {
            val results = mutableListOf<DiscoveredEngine>()
            var rootAuthority = defaultAuthority
            var eventType = parser.eventType

            while (eventType != XmlPullParser.END_DOCUMENT) {
                if (eventType == XmlPullParser.START_TAG) {
                    if (parser.name == "enginelist") {
                        parser.getAttributeValue(null, "authority")?.trim()
                            ?.takeIf { it.isNotEmpty() }
                            ?.let { rootAuthority = it }
                    } else if (parser.name == "engine") {
                        val name = parser.getAttributeValue(null, "name")?.trim().orEmpty()
                        val fileName = (parser.getAttributeValue(null, "filename")
                            ?: parser.getAttributeValue(null, "file"))
                            ?.trim().orEmpty()
                        val target = parser.getAttributeValue(null, "target")?.trim()?.takeIf { it.isNotEmpty() }
                        val authority = parser.getAttributeValue(null, "authority")?.trim()
                            ?.takeIf { it.isNotEmpty() } ?: rootAuthority
                        val license = parser.getAttributeValue(null, "license")?.trim()?.takeIf { it.isNotEmpty() }

                        if (name.isNotEmpty() && fileName.isNotEmpty() && isAbiCompatible(target, supportedAbis)) {
                            val nativeLibCandidate = sourceNativeLibDir?.let { dir ->
                                val direct = File(dir, fileName)
                                when {
                                    direct.isFile -> direct.absolutePath
                                    !fileName.startsWith("lib") -> {
                                        val libWrapped = File(dir, "lib$fileName.so")
                                        if (libWrapped.isFile) libWrapped.absolutePath else null
                                    }
                                    else -> null
                                }
                            }

                            results.add(
                                DiscoveredEngine(
                                    id = "$packageName:$fileName",
                                    name = name,
                                    fileName = fileName,
                                    packageName = packageName,
                                    authority = authority,
                                    targetAbi = target,
                                    license = license,
                                    nativeLibPath = nativeLibCandidate,
                                    isBuiltIn = false,
                                )
                            )
                        }
                    }
                }
                eventType = parser.next()
            }
            return results
        }

        internal fun isAbiCompatible(targetAbi: String?, supportedAbis: List<String>): Boolean {
            if (targetAbi.isNullOrBlank() || supportedAbis.isEmpty()) return true
            val normalized = targetAbi.lowercase()
            if (normalized == "all" || normalized == "any" || normalized == "universal") return true

            val targets = normalized.split('|', ',', ';', ' ').map { it.trim() }.filter { it.isNotEmpty() }
            return targets.any { t ->
                supportedAbis.any { abi ->
                    val a = abi.lowercase()
                    a == t ||
                        (t == "arm64" && a.contains("arm64")) ||
                        (t == "armv7" && a.contains("armeabi-v7a")) ||
                        (t == "arm" && a.contains("arm")) ||
                        (t == "x86_64" && a.contains("x86_64")) ||
                        (t == "x86" && a == "x86")
                }
            }
        }

        private fun abiRank(targetAbi: String?, supportedAbis: List<String>): Int {
            if (targetAbi.isNullOrBlank()) return 99
            val normalized = targetAbi.lowercase()
            val idx = supportedAbis.indexOfFirst {
                it.lowercase().contains(normalized) || normalized.contains(it.lowercase())
            }
            return if (idx >= 0) idx else 50
        }
    }
}
