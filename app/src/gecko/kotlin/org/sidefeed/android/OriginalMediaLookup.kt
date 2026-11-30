package org.sidefeed.android

import android.net.Uri
import org.json.JSONObject
import java.net.URL
import javax.net.ssl.HttpsURLConnection

internal object OriginalMediaLookup {
    fun find(id: String): String? {
        if (!Regex("[a-z0-9]{1,12}").matches(id)) return null
        val request = URL("https://arctic-shift.photon-reddit.com/api/posts/ids?ids=$id&fields=id,url")
            .openConnection() as HttpsURLConnection
        try {
            request.connectTimeout = 10000
            request.readTimeout = 12000
            request.instanceFollowRedirects = false
            request.setRequestProperty("Accept", "application/json")
            check(request.responseCode == 200)
            val body = request.inputStream.bufferedReader().use { reader ->
                val buffer = CharArray(8192)
                val text = StringBuilder()
                while (true) {
                    val count = reader.read(buffer)
                    if (count < 0) break
                    check(text.length + count <= 32768)
                    text.append(buffer, 0, count)
                }
                text.toString()
            }
            val post = JSONObject(body).getJSONArray("data").optJSONObject(0) ?: return null
            if (post.optString("id") != id) return null
            val uri = Uri.parse(post.optString("url"))
            if (uri.scheme !in setOf("http", "https") || uri.encodedUserInfo != null || uri.port != -1) return null
            val path = uri.encodedPath.orEmpty()
            return when (uri.host?.lowercase()) {
                "i.imgur.com", "imgur.com", "www.imgur.com" -> {
                    val media = Regex("/([A-Za-z0-9]+)(?:\\.(?:gifv?|mp4|webm))?").matchEntire(path)?.groupValues?.get(1)
                    media?.let { "https://imgur.com/$it" }
                }
                "streamable.com", "www.streamable.com" -> if (Regex("/[A-Za-z0-9]+").matches(path)) "https://streamable.com$path" else null
                else -> null
            }
        } finally {
            request.disconnect()
        }
    }
}
