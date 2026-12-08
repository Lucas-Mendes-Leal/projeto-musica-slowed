package com.slowcore.studio

import android.content.Context

/**
 * Lista de presets salvos compartilhada entre as abas do app (Etapa 5A.3).
 *
 * O Arquivo Local e as abas YouTube / Web rodam em WebViews de origens diferentes,
 * cada uma com seu próprio localStorage. Esta lista fica nas preferências do app
 * para que a gaveta lateral mostre os mesmos "Seus salvos" em qualquer aba.
 * Só guarda nomes e ajustes de áudio — nunca arquivos ou dados pessoais.
 */
object SharedPresetStore {
    private const val PREFS_NAME = "slowcore_shared_presets"
    private const val KEY_PRESETS_JSON = "custom_presets_json"

    /** Limite generoso (~200 presets) para evitar gravações abusivas. */
    const val MAX_JSON_LENGTH = 256_000

    /** Validação simples e testável: precisa ser um array JSON de tamanho razoável. */
    fun isAcceptableJson(json: String?): Boolean {
        if (json == null) return false
        if (json.length > MAX_JSON_LENGTH) return false
        val trimmed = json.trim()
        return trimmed.startsWith("[") && trimmed.endsWith("]")
    }

    fun load(context: Context): String {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_PRESETS_JSON, "") ?: ""
    }

    fun save(context: Context, json: String): Boolean {
        if (!isAcceptableJson(json)) return false
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PRESETS_JSON, json.trim())
            .commit()
    }
}
