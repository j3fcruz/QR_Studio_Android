package com.patronhubdevs.qrstudio.ui.nav

/** Pure route logic (no Compose), so it can be unit tested on the JVM. */
object NavRoutes {
    val TOP_LEVEL = listOf("scan", "create", "library", "shield", "settings")
    const val ABOUT = "settings/about"

    /** Maps a NavHost route such as `create?itemId={itemId}` or `create?itemId=abc` to its bottom-bar tab, or null. */
    fun topLevelRoute(route: String?): String? = route?.substringBefore('?')?.let { r -> TOP_LEVEL.firstOrNull { r == it || r.startsWith("$it/") } }

    fun editRoute(itemId: String): String = "create?itemId=" + java.net.URLEncoder.encode(itemId, "UTF-8")
}
