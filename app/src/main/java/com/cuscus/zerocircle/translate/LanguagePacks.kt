package com.cuscus.zerocircle.translate

import android.content.res.AssetManager
import org.json.JSONObject

/** One file with the models from and to English. */
internal data class LanguagePack(
    val language: String,
    val url: String,
    val bytes: Long,
    val sha256: String
)

/**
 * The packs published by the project, listed in a file made with them. The hashes are part
 * of the app, so a pack that was replaced on the server or by a browser is refused.
 */
internal fun readLanguagePacks(assets: AssetManager): List<LanguagePack> {
    val text = assets.open("translation_packs.json").use { it.readBytes().decodeToString() }
    val packs = JSONObject(text).getJSONArray("packs")
    return (0 until packs.length()).map { index ->
        val pack = packs.getJSONObject(index)
        LanguagePack(
            language = pack.getString("language"),
            url = pack.getString("url"),
            bytes = pack.getLong("bytes"),
            sha256 = pack.getString("sha256")
        )
    }
}
