package dev.vibetools

import android.content.Context
import android.content.SharedPreferences

/** Настройки приложения. Ключи API лежат в SharedPreferences самого приложения (как и в YouCode). */
class Prefs(context: Context) {
    private val sp: SharedPreferences = context.getSharedPreferences("vibetools", Context.MODE_PRIVATE)

    fun str(k: String, d: String = "") = sp.getString(k, d) ?: d
    fun put(k: String, v: String) = sp.edit().putString(k, v).apply()
    fun bool(k: String, d: Boolean) = sp.getBoolean(k, d)
    fun put(k: String, v: Boolean) = sp.edit().putBoolean(k, v).apply()

    // внешний вид
    var theme: String get() = str("theme", "system"); set(v) = put("theme", v)          // system | light | dark
    var dynamicColor: Boolean get() = bool("dynamic", true); set(v) = put("dynamic", v)
    var mascot: Boolean get() = bool("mascot", true); set(v) = put("mascot", v)

    // OpenCode Server
    var ocUrl: String get() = str("oc_url"); set(v) = put("oc_url", v.trim())
    var ocPassword: String get() = str("oc_pw"); set(v) = put("oc_pw", v.trim())
    var ocModel: String get() = str("oc_model"); set(v) = put("oc_model", v)             // "провайдер/модель"

    /** Кто отвечает на запросы: "opencode" или id прямого провайдера (claude, openai, …). */
    var active: String get() = str("active", "opencode"); set(v) = put("active", v)

    // прямые провайдеры
    fun key(id: String) = str("key_$id")
    fun base(id: String) = str("base_$id")
    fun model(id: String) = str("model_$id")
    fun setDirect(id: String, key: String, base: String, model: String) {
        sp.edit().putString("key_$id", key.trim()).putString("base_$id", base.trim()).putString("model_$id", model.trim()).apply()
    }

    // черновик редактора
    var draft: String get() = str("draft"); set(v) = put("draft", v)
    var draftName: String get() = str("draft_name", "без имени"); set(v) = put("draft_name", v)
}
