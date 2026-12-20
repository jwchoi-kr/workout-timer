package kr.tempo.workout

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import org.json.JSONArray
import java.util.Locale

fun clockText(seconds: Long): String {
    val s = seconds.coerceAtLeast(0)
    return if (s >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", s/3600, s/60%60, s%60)
    else String.format(Locale.ROOT, "%02d:%02d", s/60, s%60)
}

data class Entry(val start: Long, val end: Long, val duration: Long)

class Session(context: Context) {
    private val prefs = context.getSharedPreferences("tempo", Context.MODE_PRIVATE)
    private val boot = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)
    init {
        if (prefs.contains("start") && prefs.getInt("boot", boot) != boot) {
            // A reboot ends lock tracking. Keep only time observed before shutdown.
            finish(prefs.getLong("last", start))
        }
    }
    val active get() = prefs.contains("start")
    val start get() = prefs.getLong("start", 0)
    val locked get() = prefs.getLong("lock", -1)
    val deadline get() = prefs.getLong("endRest", 0)
    // Older versions recorded vibration when the first frame was presented.
    val popupPending get() = prefs.getBoolean("popupPending", false) &&
        !prefs.getBoolean("restVibrated", false)
    fun markPopupPresented(): Boolean {
        if (!popupPending) return false
        prefs.edit().remove("popupPending").apply()
        return true
    }
    val restLength get() = prefs.getInt("length", 90)
    var setting: Int
        get() = prefs.getInt("setting", 90)
        set(value) { prefs.edit().putInt("setting", value.coerceIn(1, 3599)).apply() }
    fun elapsed(now: Long) = if (active) (now-start).coerceAtLeast(0) else 0L
    fun remaining(now: Long) = ((deadline-now+999)/1000).coerceAtLeast(0)
    fun skipRest(expectedEnd: Long, now: Long) {
        if (!active || deadline != expectedEnd || now >= expectedEnd) return
        prefs.edit().putLong("endRest", now).putBoolean("alerted", true)
            .remove("popupPending").apply()
    }

    fun begin() {
        if (active) return
        prefs.edit().putLong("start", SystemClock.elapsedRealtime()).putInt("boot",boot)
            .putLong("wall",System.currentTimeMillis()).apply()
    }
    fun lock(now: Long) {
        if (active && locked < 0) prefs.edit().putLong("lock", now).apply()
    }
    fun unlock(now: Long) {
        if (!active || locked < 0) return
        val edit = prefs.edit().remove("lock")
        if (locked >= deadline && now-locked >= 10000) edit.putLong("endRest",now+setting*1000L)
            .putInt("length",setting).remove("alerted")
        edit.apply()
    }
    fun tick(now: Long): Boolean {
        if (!active) return false
        val edit = prefs.edit()
        if (now-prefs.getLong("last",start)>=30000) edit.putLong("last",now)
        if (locked>=0 && locked>=deadline && now-locked>=10000 && prefs.getBoolean("alerted",false)) edit.remove("endRest")
        else if (deadline>0 && now>=deadline && !prefs.getBoolean("alerted",false)) {
            edit.putBoolean("alerted",true).putBoolean("popupPending",true).remove("restVibrated").apply()
            return true
        }
        edit.apply()
        return false
    }
    fun finish(now: Long = SystemClock.elapsedRealtime()) {
        if (!active) return
        val wall = prefs.getLong("wall",System.currentTimeMillis())
        val ms = elapsed(now)
        val rows = JSONArray(prefs.getString("history","[]"))
        rows.put(JSONArray().put(wall).put(wall+ms).put(ms))
        prefs.edit().remove("start").remove("lock").remove("endRest").remove("alerted")
            .remove("popupPending").remove("restVibrated").remove("last").putString("history",rows.toString()).apply()
    }
    fun history(): List<Entry> {
        val rows = JSONArray(prefs.getString("history","[]"))
        return (rows.length()-1 downTo 0).map { val r=rows.getJSONArray(it); Entry(r.getLong(0),r.getLong(1),r.getLong(2)) }
    }
}
