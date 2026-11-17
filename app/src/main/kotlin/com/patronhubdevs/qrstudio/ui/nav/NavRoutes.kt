package com.patronhubdevs.qrstudio.ui.nav

/** Pure route logic (no Compose), so it can be unit tested on the JVM. */
object NavRoutes {
    val TOP_LEVEL = listOf("scan", "create", "library", "settings")

    /** Maps a NavHost route such as `create?itemId={itemId}` or `create?itemId=abc` to its bottom-bar tab, or null. */
    fun topLevelRoute(route: String?): String? = route?.substringBefore('?')?.takeIf { it in TOP_LEVEL }

    fun editRoute(itemId: String): String = "create?itemId=" + java.net.URLEncoder.encode(itemId, "UTF-8")
}
