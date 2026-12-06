package app.quickscan

import android.content.SharedPreferences
import android.util.Size

/** What happens once a scan has been saved. */
enum class Post { NONE, TEXT, WORD, SIGN }

enum class Mode(
    val label: String,
    val fixedBatch: Boolean?,
    val post: Post = Post.NONE,
    val timestamp: Boolean = false,
) {
    SINGLE("Single", false),
    BATCH("Batch", true),
    ID("ID Cards", false),
    TEXT("Extract Text", null, Post.TEXT),
    WORD("To Word", null, Post.WORD),
    SIGN("Sign", null, Post.SIGN),
    TIMESTAMP("Timestamp", null, timestamp = true),
    CODE("Scan Code", false);

    /** Modes that let you choose between one page and several. */
    val pill get() = fixedBatch == null
}

enum class Quality(val label: String, val size: Size?) {
    MAX("Max", null),
    M12("12M", Size(4000, 3000)),
    M8("8M", Size(3264, 2448)),
    M5("5M", Size(2592, 1944)),
    M3("3M", Size(2048, 1536)),
    M2("2M", Size(1600, 1200)),
}

enum class Torch(val label: String) { OFF("Off"), ON("On"), AUTO("Auto"), STAY("Stay on") }

data class CamPrefs(
    val auto: Boolean = false,
    val grid: Boolean = false,
    val sound: Boolean = true,
    val spirit: Boolean = false,
    val quality: Quality = Quality.M8,
    val torch: Torch = Torch.OFF,
)

fun loadCam(p: SharedPreferences) = CamPrefs(
    auto = p.getBoolean("auto", false),
    grid = p.getBoolean("grid", false),
    sound = p.getBoolean("sound", true),
    spirit = p.getBoolean("spirit", false),
    quality = runCatching { Quality.valueOf(p.getString("quality", "")!!) }.getOrDefault(Quality.M8),
    torch = runCatching { Torch.valueOf(p.getString("torch", "")!!) }.getOrDefault(Torch.OFF),
)

fun saveCam(p: SharedPreferences, c: CamPrefs) {
    p.edit().putBoolean("auto", c.auto).putBoolean("grid", c.grid).putBoolean("sound", c.sound)
        .putBoolean("spirit", c.spirit).putString("quality", c.quality.name).putString("torch", c.torch.name).apply()
}
