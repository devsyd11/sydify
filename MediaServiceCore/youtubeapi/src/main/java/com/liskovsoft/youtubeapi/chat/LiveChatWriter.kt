package com.liskovsoft.youtubeapi.chat

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.liskovsoft.googlecommon.common.converters.gson.WithGson
import com.liskovsoft.googlecommon.common.helpers.RetrofitHelper
import com.liskovsoft.youtubeapi.common.helpers.PostDataHelper
import okio.Buffer
import retrofit2.Call
import com.liskovsoft.youtubeapi.common.helpers.AppClient
import retrofit2.http.Body
import retrofit2.http.Header
import retrofit2.http.Headers
import retrofit2.http.POST
import java.net.URLEncoder
import java.util.UUID

@WithGson
internal interface LiveChatWriteApi {
    @Headers("Content-Type: application/json")
    @POST("https://www.youtube.com/youtubei/v1/live_chat/get_live_chat")
    fun getLiveChatJson(@Body chatQuery: String, @Header("User-Agent") userAgent: String): Call<JsonObject?>

    @Headers("Content-Type: application/json")
    @POST("https://www.youtube.com/youtubei/v1/live_chat/send_message")
    fun sendMessage(@Body sendQuery: String, @Header("User-Agent") userAgent: String): Call<JsonObject?>
}

/**
 * Phone: writing in a stream's live chat, as the signed-in user. YouTube's chat gives the params to send with
 * (sendLiveChatMessageEndpoint) to those who may chat, or says why they can't (e.g. Subscribers-only mode); when it
 * gives neither, they're built the way YouTube's web client does ({1: {5: {1: channelId, 2: videoId}}, 2: 1, 3: 4}).
 */
object LiveChatWriter {
    private val mApi = RetrofitHelper.create(LiveChatWriteApi::class.java)
    private val mParams = HashMap<String, String>()

    class CantChatException(message: String) : Exception(message)

    /**
     * The YouTube website login (its cookies), from the app's chat sign-in. YouTube only takes chat messages from
     * a website session: with it, the chat is read and written as the website (SAPISIDHASH), as YouTube.js does.
     */
    @JvmStatic
    @Volatile
    var webCookie: String? = null
        set(value) {
            field = value
            synchronized(mParams) { mParams.clear() }
        }

    /** The sign-in was refused (expired, signed out elsewhere): the app asks to sign in again */
    class SignInNeededException(message: String) : Exception(message)

    @JvmStatic
    fun hasWebLogin(): Boolean = !webCookie.isNullOrEmpty()

    /**
     * Which of the login's channels writes (a Google account can have several): its page id, or null for the
     * account's main channel. Sent as the website does (X-Goog-PageId, context.user.onBehalfOfUser).
     */
    @JvmStatic
    @Volatile
    var webPageId: String? = null
        set(value) {
            field = value
            synchronized(mParams) { mParams.clear() }
        }

    /** One of the login's channels */
    class WebChannel(@JvmField val name: String, @JvmField val handle: String?, @JvmField val photo: String?,
                     @JvmField val pageId: String?, @JvmField val selected: Boolean)

    /** The login's channels (account/accounts_list, the website's channel switcher) */
    @JvmStatic
    fun channels(): List<WebChannel> {
        val body = JsonObject().apply {
            add("context", JsonObject().apply { add("client", webClient()) }) // (the account itself, not a channel)
            addProperty("requestType", "ACCOUNTS_LIST_REQUEST_TYPE_CHANNEL_SWITCHER")
            addProperty("callCircumstance", "SWITCHING_USERS_FULL")
        }
        var raw = ""
        val answer = webCall("account/accounts_list", body, false).use { response ->
            val text = response.body()?.string() ?: ""
            raw = text
            com.liskovsoft.sharedutils.mylogger.Log.d("LiveChatWriter", "accounts_list: " + response.code() + " " + text.take(2000))
            if (!response.isSuccessful) {
                val json = try { com.google.gson.JsonParser().parse(text).asJsonObject } catch (e: Exception) { JsonObject() }
                throw CantChatException("YouTube's channel list: " + apiError(json, response.code()))
            }
            com.google.gson.JsonParser().parse(text).asJsonObject
        }
        val result = ArrayList<WebChannel>()
        // (the channel switcher's items: accountItemRenderer now, accountItem before)
        val onItem: (JsonObject) -> Unit = { item ->
            val name = text(item.get("accountName"))
            val handle = text(item.get("channelHandle")) ?: text(item.get("accountByline"))
            val photo = item.getAsJsonObject("accountPhoto")?.getAsJsonArray("thumbnails")?.lastOrNull()
                ?.asJsonObject?.get("url")?.asString
            val pageId = find(item, "pageId")?.asString
            val selected = item.get("isSelected")?.asBoolean ?: false
            if (name != null && result.none { it.name == name && it.pageId == pageId }) {
                result.add(WebChannel(name, handle, photo, pageId, selected))
            }
        }
        collect(answer, "accountItemRenderer", onItem)
        collect(answer, "accountItem", onItem)
        if (result.isEmpty()) {
            throw CantChatException("YouTube's channel list had no channels: " + raw.take(300))
        }
        return result
    }

    // region Deleting one's own messages

    /** Messages sent from here: their id, and the params of their menu (Delete is in it) */
    private val mOwn = LinkedHashMap<String, String>()

    @JvmStatic
    fun canDelete(messageId: String?): Boolean = messageId != null && synchronized(mOwn) { mOwn.containsKey(messageId) }

    /** Deletes a message sent from here (blocking): its menu, then the menu's Delete */
    @JvmStatic
    fun delete(messageId: String) {
        val menuParams = synchronized(mOwn) { mOwn[messageId] } ?: throw CantChatException("Not your message")
        val menu = webCall("live_chat/get_item_context_menu", JsonObject().apply {
            add("context", webContext())
            addProperty("params", menuParams)
        }).use { response ->
            val text = response.body()?.string() ?: ""
            if (!response.isSuccessful) {
                throw CantChatException("menu: ${response.code()}")
            }
            com.google.gson.JsonParser().parse(text).asJsonObject
        }
        // The menu's Delete (an icon DELETE, or the text), else its only moderation action
        var deleteParams: String? = null
        collect(menu, "menuServiceItemRenderer") { item ->
            val endpoint = find(item, "moderateLiveChatEndpoint")?.asJsonObject ?: return@collect
            val icon = item.getAsJsonObject("icon")?.get("iconType")?.asString ?: ""
            val label = text(item.get("text")) ?: ""
            if (deleteParams == null || icon.contains("DELETE") || label.contains("Delete", true)) {
                deleteParams = endpoint.get("params")?.asString ?: deleteParams
            }
        }
        val params = deleteParams ?: throw CantChatException("No Delete in the message's menu")
        webCall("live_chat/moderate", JsonObject().apply {
            add("context", webContext())
            addProperty("params", params)
        }).use { response ->
            if (!response.isSuccessful) {
                throw CantChatException("delete: ${response.code()}")
            }
        }
        synchronized(mOwn) { mOwn.remove(messageId) }
    }

    /** The message last posted, as YouTube shows it: {id, author, photo, text} (the app shows it at once) */
    @JvmStatic
    @Volatile
    var lastSent: Array<String>? = null
        private set

    /** The message just sent, from YouTube's answer: its id and menu, so it can be deleted */
    private fun rememberSent(answer: String) {
        try {
            val json = com.google.gson.JsonParser().parse(answer).asJsonObject
            val message = find(json, "liveChatTextMessageRenderer")?.asJsonObject ?: return
            val id = message.get("id")?.asString ?: return
            lastSent = arrayOf(id, text(message.get("authorName")) ?: "", message.getAsJsonObject("authorPhoto")
                ?.getAsJsonArray("thumbnails")?.lastOrNull()?.asJsonObject?.get("url")?.asString ?: "",
                text(message.get("message")) ?: "")
            val menu = find(message.get("contextMenuEndpoint"), "params")?.asString ?: return
            synchronized(mOwn) {
                mOwn[id] = menu
                while (mOwn.size > 50) {
                    mOwn.remove(mOwn.keys.first())
                }
            }
        } catch (e: Exception) {
            // not deletable from here then
        }
    }

    // endregion

    private fun collect(element: JsonElement?, key: String, onEach: (JsonObject) -> Unit) {
        when {
            element == null -> return
            element.isJsonObject -> {
                val obj = element.asJsonObject
                obj.get(key)?.takeIf { it.isJsonObject }?.let { onEach(it.asJsonObject) }
                for ((name, value) in obj.entrySet()) {
                    if (name != key) collect(value, key, onEach)
                }
            }
            element.isJsonArray -> for (value in element.asJsonArray) collect(value, key, onEach)
        }
    }

    private fun text(element: JsonElement?): String? {
        if (element == null || !element.isJsonObject) return null
        val obj = element.asJsonObject
        obj.get("simpleText")?.asString?.let { return it }
        val runs = obj.getAsJsonArray("runs") ?: return null
        return runs.joinToString("") { it.asJsonObject.get("text")?.asString ?: "" }.ifEmpty { null }
    }

    /**
     * Null if the signed-in user can chat here, else YouTube's reason (blocking: not for the UI thread). The chat is
     * asked for as the TV app and as the website: the TV's answer often carries neither the send params nor the
     * reason one can't (e.g. Subscribers-only mode); the website's does.
     */
    @JvmStatic
    fun whyNot(chatKey: String): String? {
        if (hasWebLogin()) {
            // As the website, signed in: its answer has the send params, or why one can't write
            val chat = try { fetchWeb(chatKey) } catch (e: Exception) { null }
            if (chat != null) {
                find(chat, "sendLiveChatMessageEndpoint")?.asJsonObject?.get("params")?.asString?.let {
                    synchronized(mParams) { mParams[chatKey] = it }
                    return null
                }
                restriction(chat)?.let { return it }
            }
            return null
        }
        var reason: String? = null
        // As the Android app asks for it (bare context): its answer says whether this account may write here
        try {
            val chat = fetchClean(chatKey, "ANDROID")
            if (chat != null) {
                find(chat, "sendLiveChatMessageEndpoint")?.asJsonObject?.get("params")?.asString?.let {
                    synchronized(mParams) { mParams[chatKey] = it }
                    return null
                }
                reason = restriction(chat)
            }
        } catch (e: Exception) {
            // the other ways below
        }
        for (client in CLIENTS) {
            val chat = try { fetch(chatKey, client) } catch (e: Exception) { null } ?: continue
            find(chat, "sendLiveChatMessageEndpoint")?.asJsonObject?.get("params")?.asString?.let {
                synchronized(mParams) { mParams[chatKey] = it }
                return null
            }
            reason = reason ?: restriction(chat)
        }
        return reason
    }

    /**
     * Sends a message (blocking); throws with YouTube's reason if it can't. The params the chat gave, else built ones
     * (as the website encodes them, then once encoded), each sent as the TV app, then as the website: the first that
     * YouTube takes.
     */
    @JvmStatic
    fun send(chatKey: String, videoId: String, channelId: String?, text: String) {
        if (hasWebLogin()) {
            sendWeb(chatKey, videoId, channelId, text)
            return
        }
        if (synchronized(mParams) { mParams[chatKey] } == null) {
            whyNot(chatKey)?.let { throw CantChatException(it) }
        }
        val candidates = LinkedHashSet<String>()
        synchronized(mParams) { mParams[chatKey] }?.let { candidates.add(it) }
        if (channelId != null) {
            candidates.add(buildParams(channelId, videoId)) // as YouTube's web client (and YouTube.js) encode them
        }
        if (candidates.isEmpty()) {
            throw CantChatException("Chat isn't open (no channel)")
        }
        // Sent as YouTube's Android app (signed in with a token like this app's), the website, then the TV app,
        // each with its own User-Agent: the first YouTube takes. All the refusals are kept for the message.
        val errors = LinkedHashMap<String, String>()
        // First as YouTube's website does it (and YouGlideTube, YouTube.js): a bare WEB context with the website's
        // headers, the sign-in as is; then as the Android app the same way
        for (client in listOf("WEB", "ANDROID")) {
            for (params in candidates) {
                try {
                    sendClean(client, params, text)
                    synchronized(mParams) { mParams[chatKey] = params }
                    return
                } catch (e: Exception) {
                    errors["$client clean"] = e.message ?: e.javaClass.simpleName
                }
            }
        }
        // YouTube's public API for live chat (liveChatMessages.insert), with the same sign-in
        try {
            sendWithDataApi(videoId, text)
            return
        } catch (e: Exception) {
            errors["API"] = e.message ?: e.javaClass.simpleName
        }
        for (params in candidates) {
            for (client in CLIENTS) {
                val body = "\"params\":\"$params\",\"richMessage\":{\"textSegments\":[{\"text\":${Gson().toJson(text)}}]}," +
                        "\"clientMessageId\":\"${UUID.randomUUID()}\""
                try {
                    val answer = RetrofitHelper.getWithErrors(mApi.sendMessage(query(body, client), client.userAgent))
                    if (answer != null) {
                        synchronized(mParams) { mParams[chatKey] = params }
                        return
                    }
                    errors[client.name] = "no answer"
                } catch (e: Exception) {
                    errors[client.name] = e.message ?: e.javaClass.simpleName
                }
            }
        }
        val details = errors.entries.joinToString("\n") { "${it.key}: ${it.value}" }
        if (errors["ANDROID clean"]?.contains("failedPrecondition") == true) {
            // The message itself was fine: YouTube doesn't let this account write in this chat
            throw CantChatException("YouTube didn't let this account write in this chat. It may be for subscribers or " +
                    "members only, or in slow mode.\n\n$details")
        }
        throw CantChatException(details)
    }

    private val CLIENTS = listOf(AppClient.ANDROID, AppClient.WEB, AppClient.TV)

    // region As the website, with its login

    private const val ORIGIN = "https://www.youtube.com"
    private const val WEB_VERSION = "2.20260710.06.00"
    private const val WEB_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"

    private fun sendWeb(chatKey: String, videoId: String, channelId: String?, text: String) {
        var params = synchronized(mParams) { mParams[chatKey] }
        if (params == null) {
            whyNot(chatKey)?.let { throw CantChatException(it) }
            params = synchronized(mParams) { mParams[chatKey] }
                ?: channelId?.let { buildParams(it, videoId) }
                ?: throw CantChatException("Chat isn't open")
        }
        val body = JsonObject().apply {
            add("context", webContext())
            add("richMessage", JsonObject().apply {
                add("textSegments", com.google.gson.JsonArray().apply {
                    add(JsonObject().apply { addProperty("text", text) })
                })
            })
            addProperty("clientMessageId", UUID.randomUUID().toString())
            addProperty("params", params)
        }
        webCall("live_chat/send_message", body).use { response ->
            val answer = response.body()?.string() ?: ""
            if (response.code() == 401 || response.code() == 403) {
                throw SignInNeededException("Signed out of YouTube: sign in to chat again")
            }
            if (!response.isSuccessful) {
                val json = try { com.google.gson.JsonParser().parse(answer).asJsonObject } catch (e: Exception) { JsonObject() }
                throw CantChatException(apiError(json, response.code()))
            }
            com.liskovsoft.sharedutils.mylogger.Log.d("LiveChatWriter", "send_message as " + (webPageId ?: "main channel") +
                    ": " + response.code() + " " + answer.take(1500))
            if (answer.contains("runAttestationCommand") && !answer.contains("addChatItemAction")) {
                throw CantChatException("YouTube asked for a check before taking the message")
            }
            if (!answer.contains("addChatItemAction")) {
                // An OK that posted nothing: say what YouTube said instead of pretending it went
                val said = try {
                    val json = com.google.gson.JsonParser().parse(answer).asJsonObject
                    text(find(json, "errorMessage")?.let { find(it, "text") ?: it }) ?: text(find(json, "text"))
                } catch (e: Exception) { null }
                throw CantChatException("YouTube didn't post it" + (if (webPageId != null) " (as the chosen channel)" else "") +
                        ": " + (said ?: answer.take(300).ifEmpty { "empty answer" }))
            }
            rememberSent(answer)
        }
    }

    private fun fetchWeb(chatKey: String): JsonObject? {
        val body = JsonObject().apply {
            add("context", webContext())
            addProperty("continuation", chatKey)
        }
        webCall("live_chat/get_live_chat", body).use { response ->
            val answer = response.body()?.string() ?: return null
            return if (response.isSuccessful) com.google.gson.JsonParser().parse(answer).asJsonObject else null
        }
    }

    /** The website's context, as the chosen channel */
    private fun webContext(): JsonObject = JsonObject().apply {
        add("client", webClient())
        webPageId?.let { page -> add("user", JsonObject().apply { addProperty("onBehalfOfUser", page) }) }
    }

    private fun webClient(): JsonObject = JsonObject().apply {
        addProperty("clientName", "WEB")
        addProperty("clientVersion", WEB_VERSION)
        addProperty("hl", "en")
        addProperty("gl", "US")
    }

    /** A youtubei call as the signed-in website: its cookies and the SAPISIDHASH proof made from them */
    private fun webCall(endpoint: String, body: JsonObject, asChannel: Boolean = true): okhttp3.Response {
        val cookie = webCookie ?: throw SignInNeededException("Sign in to chat")
        val sapisid = cookieValue(cookie, "SAPISID") ?: cookieValue(cookie, "__Secure-3PAPISID")
            ?: throw SignInNeededException("Sign in to chat")
        val time = System.currentTimeMillis() / 1000
        val hash = sha1("$time $sapisid $ORIGIN")
        val request = okhttp3.Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/$endpoint?prettyPrint=false")
            .header("User-Agent", WEB_AGENT)
            .header("Cookie", cookie)
            .apply { if (asChannel) webPageId?.let { header("X-Goog-PageId", it) } }
            .header("Authorization", "SAPISIDHASH ${time}_$hash")
            .header("X-Origin", ORIGIN)
            .header("Origin", ORIGIN)
            .header("Referer", "$ORIGIN/")
            .header("X-YouTube-Client-Name", "1")
            .header("X-YouTube-Client-Version", WEB_VERSION)
            .header("X-Goog-AuthUser", "0")
            .post(okhttp3.RequestBody.create(okhttp3.MediaType.parse("application/json"), body.toString()))
            .build()
        // A plain client: not the library's (it would add the TV sign-in and its API key)
        return com.liskovsoft.sharedutils.okhttp.OkHttpManager.instance().client.newCall(request).execute()
    }

    private fun cookieValue(cookie: String, name: String): String? = cookie.split(";")
        .map { it.trim() }
        .firstOrNull { it.startsWith("$name=") }
        ?.substringAfter("=")

    private fun sha1(text: String): String =
        java.security.MessageDigest.getInstance("SHA-1").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    // endregion

    /** get_live_chat as YouTube's own app asks for it (bare context, its headers) */
    private fun fetchClean(chatKey: String, client: String): JsonObject? {
        val body = JsonObject().apply {
            add("context", JsonObject().apply { add("client", cleanClient(client)) })
            addProperty("continuation", chatKey)
        }
        cleanCall("get_live_chat", client, body).use { response ->
            val answer = response.body()?.string() ?: return null
            return if (response.isSuccessful) com.google.gson.JsonParser().parse(answer).asJsonObject else null
        }
    }

    private fun cleanClient(client: String): JsonObject {
        val web = client == "WEB"
        return JsonObject().apply {
            addProperty("clientName", client)
            addProperty("clientVersion", if (web) "2.20260710.06.00" else "19.44.38")
            addProperty("hl", "en")
            addProperty("gl", "US")
            com.liskovsoft.youtubeapi.app.AppService.instance().visitorData?.let { addProperty("visitorData", it) }
            if (!web) {
                addProperty("osName", "Android")
                addProperty("osVersion", "11")
                addProperty("androidSdkVersion", 30)
            }
        }
    }

    private fun cleanCall(endpoint: String, client: String, body: JsonObject): okhttp3.Response {
        val web = client == "WEB"
        val version = if (web) "2.20260710.06.00" else "19.44.38"
        val agent = if (web) "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"
            else "com.google.android.youtube/19.44.38 (Linux; U; Android 11) gzip"
        val visitor = com.liskovsoft.youtubeapi.app.AppService.instance().visitorData
        val request = okhttp3.Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/live_chat/$endpoint?prettyPrint=false")
            .header("User-Agent", agent)
            .header("X-YouTube-Client-Name", if (web) "1" else "3")
            .header("X-YouTube-Client-Version", version)
            .header("X-Goog-Api-Format-Version", "1")
            .apply {
                if (web) {
                    header("X-Origin", "https://www.youtube.com")
                    header("Origin", "https://www.youtube.com")
                    header("Referer", "https://www.youtube.com/")
                }
                visitor?.let { header("X-Goog-Visitor-Id", it) }
            }
            .post(okhttp3.RequestBody.create(okhttp3.MediaType.parse("application/json"), body.toString()))
            .build()
        // The library's client: it adds the sign-in (Authorization) to youtubei requests
        return com.liskovsoft.googlecommon.common.helpers.RetrofitOkHttpHelper.client.newCall(request).execute()
    }

    /** send_message with only what YouTube's own clients put in the request (no player fields), and their headers */
    private fun sendClean(client: String, params: String, text: String) {
        val web = client == "WEB"
        val version = if (web) "2.20260710.06.00" else "19.44.38"
        val agent = if (web) "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"
            else "com.google.android.youtube/19.44.38 (Linux; U; Android 11) gzip"
        val visitor = com.liskovsoft.youtubeapi.app.AppService.instance().visitorData
        val clientJson = JsonObject().apply {
            addProperty("clientName", client)
            addProperty("clientVersion", version)
            addProperty("hl", "en")
            addProperty("gl", "US")
            visitor?.let { addProperty("visitorData", it) }
            if (!web) {
                addProperty("osName", "Android")
                addProperty("osVersion", "11")
                addProperty("androidSdkVersion", 30)
            }
        }
        val body = JsonObject().apply {
            add("context", JsonObject().apply { add("client", clientJson) })
            add("richMessage", JsonObject().apply {
                add("textSegments", com.google.gson.JsonArray().apply {
                    add(JsonObject().apply { addProperty("text", text) })
                })
            })
            addProperty("clientMessageId", UUID.randomUUID().toString())
            addProperty("params", params)
        }
        val request = okhttp3.Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/live_chat/send_message?prettyPrint=false")
            .header("User-Agent", agent)
            .header("X-YouTube-Client-Name", if (web) "1" else "3")
            .header("X-YouTube-Client-Version", version)
            .header("X-Goog-Api-Format-Version", "1")
            .apply {
                if (web) {
                    header("X-Origin", "https://www.youtube.com")
                    header("Origin", "https://www.youtube.com")
                    header("Referer", "https://www.youtube.com/")
                }
                visitor?.let { header("X-Goog-Visitor-Id", it) }
            }
            .post(okhttp3.RequestBody.create(okhttp3.MediaType.parse("application/json"), body.toString()))
            .build()
        // The library's client: it adds the sign-in (Authorization) to youtubei requests
        com.liskovsoft.googlecommon.common.helpers.RetrofitOkHttpHelper.client.newCall(request).execute().use { response ->
            val answer = response.body()?.string() ?: ""
            if (!response.isSuccessful) {
                val json = try { com.google.gson.JsonParser().parse(answer).asJsonObject } catch (e: Exception) { JsonObject() }
                throw CantChatException(apiError(json, response.code()))
            }
            if (answer.contains("runAttestationCommand") && !answer.contains("addChatItemAction")) {
                throw CantChatException("YouTube asked for a check (attestation)")
            }
        }
    }

    /** YouTube Data API v3: the stream's chat id (videos.list), then the message (liveChatMessages.insert) */
    private fun sendWithDataApi(videoId: String, text: String) {
        val auth = com.liskovsoft.googlecommon.common.helpers.RetrofitOkHttpHelper.authHeaders["Authorization"]
            ?: throw CantChatException("not signed in")
        val http = com.liskovsoft.sharedutils.okhttp.OkHttpManager.instance().client
        val video = okhttp3.Request.Builder()
            .url("https://www.googleapis.com/youtube/v3/videos?part=liveStreamingDetails&id=$videoId")
            .header("Authorization", auth)
            .build()
        val chatId = http.newCall(video).execute().use { response ->
            val body = response.body()?.string() ?: ""
            val json = com.google.gson.JsonParser().parse(body).asJsonObject
            if (!response.isSuccessful) {
                throw CantChatException(apiError(json, response.code()))
            }
            json.getAsJsonArray("items")?.firstOrNull()?.asJsonObject
                ?.getAsJsonObject("liveStreamingDetails")?.get("activeLiveChatId")?.asString
                ?: throw CantChatException("no live chat id")
        }
        val message = JsonObject().apply {
            add("snippet", JsonObject().apply {
                addProperty("liveChatId", chatId)
                addProperty("type", "textMessageEvent")
                add("textMessageDetails", JsonObject().apply { addProperty("messageText", text) })
            })
        }
        val insert = okhttp3.Request.Builder()
            .url("https://www.googleapis.com/youtube/v3/liveChat/messages?part=snippet")
            .header("Authorization", auth)
            .post(okhttp3.RequestBody.create(okhttp3.MediaType.parse("application/json; charset=utf-8"), message.toString()))
            .build()
        http.newCall(insert).execute().use { response ->
            if (!response.isSuccessful) {
                val body = response.body()?.string() ?: ""
                val json = try { com.google.gson.JsonParser().parse(body).asJsonObject } catch (e: Exception) { JsonObject() }
                throw CantChatException(apiError(json, response.code()))
            }
        }
    }

    private fun apiError(json: JsonObject, code: Int): String {
        val error = json.getAsJsonObject("error")
        val reason = error?.getAsJsonArray("errors")?.firstOrNull()?.asJsonObject?.get("reason")?.asString
        val message = error?.get("message")?.asString
        return "$code ${reason ?: ""} ${message ?: ""}".trim()
    }

    private fun query(body: String, client: AppClient): String = when (client) {
        AppClient.ANDROID -> PostDataHelper.createQueryAndroid(body)
        AppClient.WEB -> PostDataHelper.createQueryWeb(body)
        else -> PostDataHelper.createQueryTV(body)
    }

    private fun fetch(chatKey: String, client: AppClient): JsonObject? =
        RetrofitHelper.get(mApi.getLiveChatJson(query("\"continuation\":\"$chatKey\"", client), client.userAgent))

    private fun restriction(chat: JsonObject): String? {
        val restricted = find(chat, "liveChatRestrictedParticipationRenderer")?.asJsonObject ?: return null
        val runs = restricted.getAsJsonObject("message")?.getAsJsonArray("runs") ?: return "Chat isn't open"
        return runs.joinToString("") { it.asJsonObject.get("text")?.asString ?: "" }.ifEmpty { "Chat isn't open" }
    }

    /** The first value under this key, anywhere in the answer */
    private fun find(element: JsonElement?, key: String): JsonElement? {
        when {
            element == null -> return null
            element.isJsonObject -> {
                val obj = element.asJsonObject
                obj.get(key)?.let { return it }
                for ((_, value) in obj.entrySet()) {
                    find(value, key)?.let { return it }
                }
            }
            element.isJsonArray -> for (value in element.asJsonArray) {
                find(value, key)?.let { return it }
            }
        }
        return null
    }

    private fun buildParams(channelId: String, videoId: String): String {
        val ids = Buffer().also { string(it, 1, channelId); string(it, 2, videoId) }
        val inner = Buffer().also { message(it, 5, ids) }
        val params = Buffer().also { message(it, 1, inner); varint(it, 2, 1); varint(it, 3, 4) }
        val once = params.readByteString().base64()
        return Buffer().writeUtf8(URLEncoder.encode(once, "UTF-8")).readByteString().base64()
    }

    private fun string(out: Buffer, field: Int, value: String) {
        val utf8 = value.toByteArray(Charsets.UTF_8)
        tag(out, field, 2)
        writeVarint(out, utf8.size.toLong())
        out.write(utf8)
    }

    private fun message(out: Buffer, field: Int, value: Buffer) {
        tag(out, field, 2)
        writeVarint(out, value.size)
        out.writeAll(value)
    }

    private fun varint(out: Buffer, field: Int, value: Int) {
        tag(out, field, 0)
        writeVarint(out, value.toLong())
    }

    private fun tag(out: Buffer, field: Int, wireType: Int) = writeVarint(out, ((field shl 3) or wireType).toLong())

    private fun writeVarint(out: Buffer, value: Long) {
        var v = value
        while (v and 0x7F.inv().toLong() != 0L) {
            out.writeByte(((v and 0x7F) or 0x80).toInt())
            v = v ushr 7
        }
        out.writeByte(v.toInt())
    }
}
