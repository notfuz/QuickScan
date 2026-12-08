package app.quickscan

/** Version comparison and link checks for the update notice. No Android classes, so it can be tested on its own. */
object Versions {
    /** "v1.6.0" or "1.6.0-beta" becomes [1, 6, 0]. Null when the text does not look like a version. */
    fun parse(text: String): List<Int>? {
        val core = text.trim().removePrefix("v").removePrefix("V").substringBefore('-').substringBefore('+')
        val parts = core.split('.')
        if (parts.size !in 1..4) return null
        val nums = ArrayList<Int>()
        for (p in parts) {
            val n = p.toIntOrNull() ?: return null
            if (n < 0) return null
            nums.add(n)
        }
        return nums
    }

    /** True only when [latest] is a higher version than [current]. Anything unreadable counts as not newer. */
    fun isNewer(latest: String, current: String): Boolean {
        val a = parse(latest) ?: return false
        val b = parse(current) ?: return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** The release page is only ever opened when it points at QuickScan's own GitHub repository. */
    fun isTrustedLink(url: String): Boolean = url.startsWith("https://github.com/notfuz/QuickScan/")
}
