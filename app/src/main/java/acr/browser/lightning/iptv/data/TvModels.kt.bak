package acr.browser.lightning.iptv.data

enum class AspectMode(val labelAr: String, val labelOsd: String) {
    FIT("ملائم", "FIT"),
    FILL("ملء الشاشة", "FILL"),
    ZOOM("تكبير", "ZOOM"),
    RATIO_16_9("16:9", "16:9"),
    RATIO_4_3("4:3", "4:3");

    fun next(): AspectMode {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }
}

enum class PlaybackStatus {
    READY,
    LOADING,
    PLAYING,
    BUFFERING,
    ERROR,
    POWER_OFF
}

data class TvChannel(
    val id: String,
    val number: Int,
    val name: String,
    val streamUrl: String,
    val groupTitle: String = "عامة",
    val logoUrl: String? = null
)

data class SavedPlaylistSource(
    val title: String,
    val source: String,
    val isUrl: Boolean,
    val channelCount: Int
)