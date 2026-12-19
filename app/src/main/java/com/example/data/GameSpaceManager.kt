package com.example.data

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.LruCache
import androidx.annotation.VisibleForTesting
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

data class InstalledAppItem(
    val packageName: String,
    val appName: String,
    val iconBitmap: ImageBitmap? = null,
    val isGameCategory: Boolean = false
)

object GameSpaceManager {

    internal const val MAX_CACHED_ICONS_STANDARD = 48
    internal const val MAX_CACHED_ICONS_LOW_RAM = 24
    internal const val MAX_ICON_DIMENSION_PX = 96
    internal const val MAX_ICON_DIMENSION_LOW_RAM_PX = 72
    private const val LOW_RAM_TOTAL_BYTES_THRESHOLD = 4L * 1024L * 1024L * 1024L

    @VisibleForTesting
    @Volatile
    internal var iconDecodeCountForTesting: Int = 0

    private var currentCacheCapacity: Int = MAX_CACHED_ICONS_STANDARD

    // Bounded, thread-safe in-memory icon cache scaled dynamically by device RAM tier.
    private val iconCache = object : LruCache<String, ImageBitmap>(MAX_CACHED_ICONS_STANDARD) {}

    @Volatile
    private var cachedTotalMemIsLow: Boolean? = null

    /**
     * Releases all cached app icon bitmaps (invoked on ON_STOP, memory trim, and before No-HUD launch).
     */
    fun clearIconCache() {
        cachedTotalMemIsLow = null
        synchronized(iconCache) {
            iconCache.evictAll()
        }
    }

    @VisibleForTesting
    internal fun cachedIconCount(): Int = synchronized(iconCache) { iconCache.size() }

    @VisibleForTesting
    internal fun cacheMaxSizeForTesting(): Int = synchronized(iconCache) { iconCache.maxSize() }

    internal fun resolveIconPolicy(context: Context): Pair<Int, Int> {
        val isLowRam = try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            if (am == null) {
                false
            } else if (am.isLowRamDevice) {
                true
            } else {
                cachedTotalMemIsLow ?: run {
                    val memInfo = ActivityManager.MemoryInfo()
                    am.getMemoryInfo(memInfo)
                    val totalLow = memInfo.totalMem in 1L..LOW_RAM_TOTAL_BYTES_THRESHOLD
                    if (memInfo.totalMem > 0L) {
                        cachedTotalMemIsLow = totalLow
                    }
                    totalLow
                }
            }
        } catch (_: Exception) {
            false
        }
        val maxDimensionPx = if (isLowRam) MAX_ICON_DIMENSION_LOW_RAM_PX else MAX_ICON_DIMENSION_PX
        val maxEntries = if (isLowRam) MAX_CACHED_ICONS_LOW_RAM else MAX_CACHED_ICONS_STANDARD
        return maxDimensionPx to maxEntries
    }

    private fun ensureCacheCapacity(maxEntries: Int) {
        synchronized(iconCache) {
            if (currentCacheCapacity != maxEntries) {
                iconCache.resize(maxEntries)
                currentCacheCapacity = maxEntries
            }
        }
    }

    internal fun computeBoundedDimensions(
        rawWidth: Int,
        rawHeight: Int,
        maxDimensionPx: Int
    ): Pair<Int, Int> {
        val boundedMax = maxDimensionPx.coerceAtLeast(1)
        if (rawWidth <= 0 || rawHeight <= 0) {
            return boundedMax to boundedMax
        }
        val longest = maxOf(rawWidth, rawHeight)
        if (longest <= boundedMax) {
            return rawWidth.coerceAtLeast(1) to rawHeight.coerceAtLeast(1)
        }
        val scale = boundedMax.toFloat() / longest.toFloat()
        val width = (rawWidth * scale).toInt().coerceIn(1, boundedMax)
        val height = (rawHeight * scale).toInt().coerceIn(1, boundedMax)
        return width to height
    }

    internal fun decodeBoundedDrawableBitmap(
        drawable: Drawable,
        maxDimensionPx: Int
    ): ImageBitmap? {
        return try {
            if (drawable is BitmapDrawable) {
                val srcBitmap = drawable.bitmap
                if (srcBitmap != null &&
                    !srcBitmap.isRecycled &&
                    srcBitmap.width > 0 &&
                    srcBitmap.height > 0 &&
                    maxOf(srcBitmap.width, srcBitmap.height) <= maxDimensionPx &&
                    (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || srcBitmap.config != Bitmap.Config.HARDWARE)
                ) {
                    return srcBitmap.asImageBitmap()
                }
            }
            val (width, height) = computeBoundedDimensions(
                rawWidth = drawable.intrinsicWidth,
                rawHeight = drawable.intrinsicHeight,
                maxDimensionPx = maxDimensionPx
            )
            // Always use ARGB_8888 to preserve icon transparency/alpha channels safely.
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, canvas.width, canvas.height)
            drawable.draw(canvas)
            bitmap.asImageBitmap()
        } catch (_: Throwable) {
            null
        }
    }

    fun getCachedAppIcon(packageName: String): ImageBitmap? {
        if (packageName.isBlank()) return null
        return synchronized(iconCache) { iconCache.get(packageName) }
    }

    private val KNOWN_GAME_PACKAGE_HINTS = setOf(
        "com.pubg.imobile",
        "com.tencent.ig",
        "com.dts.freefiremax",
        "com.dts.freefireth",
        "com.activision.callofduty.shooter",
        "com.miHoYo.GenshinImpact",
        "com.gameloft.android.ANGL.GloftA9",
        "com.mojang.minecraftpe",
        "com.mobile.legends",
        "com.supercell.brawlstars",
        "com.supercell.clashroyale",
        "com.roblox.client",
        "com.riotgames.league.wildrift",
        "com.ea.gp.fifamobile"
    )

    /**
     * Safely queries launchable applications from Android PackageManager without root
     * or sensitive QUERY_ALL_PACKAGES permission, prioritizing ApplicationInfo.CATEGORY_GAME.
     *
     * By default ([eagerIconDecode] = false), skips bulk icon bitmap decoding so opening the
     * app picker does not decode off-screen icons upfront; visible rows fetch icons lazily via
     * [getAppIcon].
     */
    fun getInstalledLaunchableApps(
        context: Context,
        eagerIconDecode: Boolean = false
    ): List<InstalledAppItem> {
        val pm = context.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }

        val resolveInfoList = try {
            pm.queryIntentActivities(launcherIntent, 0)
        } catch (_: Exception) {
            emptyList()
        }

        val (maxIconPx, maxCacheEntries) = resolveIconPolicy(context)
        ensureCacheCapacity(maxCacheEntries)

        val myPackage = context.packageName
        val apps = mutableListOf<InstalledAppItem>()

        for (info in resolveInfoList) {
            val pkg = info.activityInfo.packageName
            if (pkg == myPackage) continue

            val label = try {
                info.loadLabel(pm).toString()
            } catch (_: Exception) {
                pkg
            }

            val isGame = try {
                val appInfo = info.activityInfo.applicationInfo
                val categoryMatch = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    appInfo.category == ApplicationInfo.CATEGORY_GAME
                } else false
                @Suppress("DEPRECATION")
                val legacyFlag = (appInfo.flags and ApplicationInfo.FLAG_IS_GAME) != 0
                categoryMatch || legacyFlag || KNOWN_GAME_PACKAGE_HINTS.contains(pkg)
            } catch (_: Exception) {
                KNOWN_GAME_PACKAGE_HINTS.contains(pkg)
            }

            val cached = getCachedAppIcon(pkg)
            val iconBitmap = cached ?: if (eagerIconDecode) {
                try {
                    iconDecodeCountForTesting++
                    decodeBoundedDrawableBitmap(info.loadIcon(pm), maxIconPx)?.also { rendered ->
                        synchronized(iconCache) { iconCache.put(pkg, rendered) }
                    }
                } catch (_: Throwable) {
                    null
                }
            } else {
                null
            }

            apps.add(
                InstalledAppItem(
                    packageName = pkg,
                    appName = label,
                    iconBitmap = iconBitmap,
                    isGameCategory = isGame
                )
            )
        }

        return apps.distinctBy { it.packageName }
            .sortedWith(compareByDescending<InstalledAppItem> { it.isGameCategory }.thenBy { it.appName.lowercase() })
    }

    /**
     * Checks if a package is currently installed on the device (subject to Android package visibility).
     */
    fun isPackageInstalled(context: Context, packageName: String): Boolean {
        return try {
            context.packageManager.getPackageInfo(packageName, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Resolves app icon from the bounded in-memory cache or dynamically from PackageManager,
     * bounding longest bitmap dimension to <= 96px (<= 72px on low-RAM devices) with alpha intact.
     */
    fun getAppIcon(context: Context, packageName: String): ImageBitmap? {
        if (packageName.isBlank()) return null
        getCachedAppIcon(packageName)?.let { return it }
        val (maxIconPx, maxCacheEntries) = resolveIconPolicy(context)
        ensureCacheCapacity(maxCacheEntries)
        return try {
            val pm = context.packageManager
            val drawable = pm.getApplicationIcon(packageName)
            iconDecodeCountForTesting++
            decodeBoundedDrawableBitmap(drawable, maxIconPx)?.also { rendered ->
                synchronized(iconCache) { iconCache.put(packageName, rendered) }
            }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Launches the game using its standard Android launch intent.
     */
    fun launchGame(context: Context, packageName: String): Boolean {
        return try {
            val intent = context.packageManager.getLaunchIntentForPackage(packageName)
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                true
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }
    }
}
