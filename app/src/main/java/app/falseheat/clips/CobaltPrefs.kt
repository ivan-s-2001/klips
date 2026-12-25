package app.falseheat.clips
import android.content.Context
/** Disabled by default, no public API or credentials. */
internal object CobaltPrefs {
    private const val ENDPOINT="cobalt_endpoint"
    private const val ENABLED="cobalt_enabled"
    private fun prefs(c:Context)=c.getSharedPreferences("preferences",Context.MODE_PRIVATE)
    fun configured(c:Context)=prefs(c).getString(ENDPOINT,null)?.let { CobaltEndpoint.parse(it) }
    fun selected(c:Context)=configured(c)?.takeIf{prefs(c).getBoolean(ENABLED,false)}
    fun save(c:Context,endpoint:CobaltEndpoint,authorized:Boolean):Boolean {
        if(!authorized)return false
        return prefs(c).edit().putString(ENDPOINT,endpoint.value).putBoolean(ENABLED,true).commit()
    }
    fun disable(c:Context){prefs(c).edit().putBoolean(ENABLED,false).apply()}
}
