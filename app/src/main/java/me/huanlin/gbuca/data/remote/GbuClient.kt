package me.huanlin.gbuca.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import me.huanlin.gbuca.data.GbuException
import me.huanlin.gbuca.data.local.PersistentCookieJar
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.util.concurrent.TimeUnit

/**
 * GBU 教务客户端：统一认证（iAAA）登录 + 教务接口。
 *
 * 服务器地址由用户在 OOBE 中配置（[Endpoints]），每次请求现场解析。
 * 登录链路：
 *  ① POST {iaaa}/iaaa/oauthlogin.do （明文表单）→ token
 *  ② GET  {jwxt}/oauth/login/code?_rand&token → 302 → 建立教务会话 Cookie
 */
class GbuClient(
    private val cookieJar: PersistentCookieJar,
    private val endpointsProvider: () -> Endpoints,
) {

    companion object {
        /** 认证中心中教务系统的 OAuth 应用标识（非域名，保持常量）。 */
        const val APP_ID = "gbu_jwxt"

        private const val UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"
    }

    /** 当前服务端点：每次访问取最新配置，域名修改即时生效。 */
    val endpoints: Endpoints get() = endpointsProvider()

    /** WebView 兜底登录入口。 */
    fun webLoginUrl(): String {
        val e = endpoints
        return "https://${e.iaaaHost}/iaaa/oauth.jsp?appID=$APP_ID&redirectURL=" +
            java.net.URLEncoder.encode(e.redirUrl, "UTF-8") + "&appName=%E6%95%99%E5%8A%A1%E7%B3%BB%E7%BB%9F"
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** API 客户端：不自动跟随重定向，以便识别会话过期（302 → 登录页）。 */
    private val apiClient: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false)
        .addInterceptor { chain ->
            chain.proceed(
                chain.request().newBuilder()
                    .header("User-Agent", UA)
                    .header("X-Requested-With", "XMLHttpRequest")
                    .header("Accept", "application/json, text/javascript, */*; q=0.01")
                    .header("Referer", "${endpoints.jwxtBase}/xsxk/zyxk")
                    .build()
            )
        }
        .build()

    /** 登录客户端：跟随重定向以完成 oauth/code → 302 → main 的 Cookie 建立。 */
    private val loginClient: OkHttpClient = apiClient.newBuilder()
        .followRedirects(true)
        .build()

    val hasSession: Boolean get() = cookieJar.hasJwxtSession()

    suspend fun login(username: String, password: String): Unit = withContext(Dispatchers.IO) {
        // 旧 iAAA 会话状态会导致服务端 NPE（"操作失败:null"），登录前先清
        cookieJar.clearIaaa()
        val u = username.trim().trim('\u3000')
        val p = password.trim().trim('\u3000')
        val form = FormBody.Builder()
            .add("appid", APP_ID)
            .add("userName", u)
            .add("password", p)
            .add("randCode", "")
            .add("smsCode", "")
            .add("otpCode", "")
            .add("redirUrl", endpoints.redirUrl)
            .build()
        val req = Request.Builder().url("${endpoints.iaaaBase}oauthlogin.do").post(form).build()

        val (httpCode, body) = apiClient.newCall(req).execute().use { resp ->
            resp.code to (resp.body?.string() ?: throw GbuException.Network(java.io.IOException("空响应")))
        }
        // 隐私约定：不记录响应内容（含 token / 密码相关字段）到日志
        val obj: JsonObject = runCatching { json.parseToJsonElement(body) as? JsonObject }
            .getOrElse { throw iaaaNotJson(body, httpCode) }
            ?: throw iaaaNotJson(body, httpCode)

        val success = (obj["success"] as? JsonPrimitive)?.content == "true"
        if (!success) {
            val errors = obj["errors"] as? JsonObject
            val code = (errors?.get("code") as? JsonPrimitive)?.content ?: ""
            val msg = (errors?.get("msg") as? JsonPrimitive)?.content
                ?: (obj["msg"] as? JsonPrimitive)?.content
                ?: "登录失败（未知错误）"
            val showCode = (obj["showCode"] as? JsonPrimitive)?.content == "true"
            when {
                code == "E21" -> throw GbuException.BadCredentials("尝试次数过多，账号已临时锁定，请半小时后再试")
                code == "E02" -> throw GbuException.BadCredentials("账号未激活，请先在 iAAA 网页激活")
                showCode -> throw GbuException.NeedCaptcha()
                else -> throw GbuException.BadCredentials(msg)
            }
        }
        val token = (obj["token"] as? JsonPrimitive)?.content
            ?: throw GbuException.ApiError(
                stage = GbuException.ApiError.Stage.IaaaLogin,
                summary = "认证服务器未返回登录令牌（认证地址可能不正确）",
                url = "${endpoints.iaaaBase}oauthlogin.do",
                httpStatus = httpCode,
                snippet = body,
            )

        val rand = Math.random()
        val codeReq = Request.Builder()
            .url("${endpoints.jwxtBase}/oauth/login/code?_rand=$rand&token=$token")
            .get()
            .build()
        loginClient.newCall(codeReq).execute().use { resp ->
            if (!cookieJar.hasJwxtSession() && !resp.request.url.encodedPath.contains("authentication")) {
                val e = GbuException.ApiError(
                    stage = GbuException.ApiError.Stage.JwxtSession,
                    summary = "教务系统会话建立失败（教务地址可能不正确，或需要网页登录）",
                    url = resp.request.url.toString(),
                    httpStatus = resp.code,
                    snippet = runCatching { resp.body?.string() }.getOrNull(),
                )
                android.util.Log.w("GbuClient", e.detail)
                throw e
            }
        }
    }

    /** queryYxkc 单页。会话过期时抛 [GbuException.SessionExpired]。 */
    suspend fun queryYxkc(xn: String, xq: String, xnxq: String, pageNum: Int, pageSize: Int = 200): YxkcResponse =
        withContext(Dispatchers.IO) {
            val form = FormBody.Builder()
                .add("p_xn", xn)
                .add("p_xq", xq)
                .add("p_xnxq", xnxq)
                .add("p_dqxnxq", xnxq)
                .add("p_xkfsdm", "yixuan")
                .add("p_sfxsgwckb", "1")
                .add("pageNum", pageNum.toString())
                .add("pageSize", pageSize.toString())
                .build()
            val req = Request.Builder().url("${endpoints.jwxtBase}/Xsxk/queryYxkc").post(form).build()
            apiClient.newCall(req).execute().use { resp -> parseApiResponse(resp) { json.decodeFromString(it) } }
        }

    suspend fun queryXnxq(): String = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("${endpoints.jwxtBase}/component/queryXnxq")
            .post(FormBody.Builder().build())
            .build()
        apiClient.newCall(req).execute().use { resp -> parseApiResponse(resp) { it } }
    }

    /**
     * component/queryKsxxByXs 考试信息。POST 空表单，返回 JSON 数组；
     * 接口不接受学期参数也不分页，一次返回该生全部学期的考试（学期由 KSHKID 前缀判定）。
     * 会话过期时抛 [GbuException.SessionExpired]。
     */
    suspend fun queryKsxxByXs(): List<KsxxItem> = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("${endpoints.jwxtBase}/component/queryKsxxByXs")
            .post(FormBody.Builder().build())
            .build()
        apiClient.newCall(req).execute().use { resp ->
            parseApiResponse(resp) { body ->
                // 无考试时服务端可能返回空体 / null，均视为空列表
                if (body.isBlank() || body.trim() == "null") emptyList()
                else json.decodeFromString<List<KsxxItem>>(body)
            }
        }
    }

    /** 日期 → 学期周次。返回 (xn, xq, zc)；zc：未开学为 0，第 1 周 = 1。 */
    suspend fun queryXnxqZc(rq: java.time.LocalDate): Triple<String, String, Int>? = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("${endpoints.jwxtBase}/component/getXnxqByRq?rq=$rq")
            .get()
            .build()
        apiClient.newCall(req).execute().use { resp ->
            val body = parseApiResponse(resp) { json.decodeFromString<XnxqByRqResponse>(it) }
            val r = body.content?.rqxnxq ?: return@use null
            val xn = r.xn ?: return@use null
            val xq = r.xq ?: return@use null
            val zc = r.zc?.toIntOrNull() ?: return@use null
            Triple(xn, xq, zc)
        }
    }

    /** iAAA 返回的不是 JSON：通常是认证地址填错，拿到了 404 或门户首页 HTML。 */
    private fun iaaaNotJson(body: String, httpCode: Int) = GbuException.ApiError(
        stage = GbuException.ApiError.Stage.IaaaLogin,
        summary = "认证接口返回的不是登录结果（认证地址可能不正确）",
        url = "${endpoints.iaaaBase}oauthlogin.do",
        httpStatus = httpCode,
        snippet = body,
    )

    private fun <T> parseApiResponse(resp: Response, parse: (String) -> T): T {
        val url = resp.request.url.toString()
        if (resp.isRedirect) {
            android.util.Log.w("GbuClient", "302 redirect → 会话过期 url=$url")
            throw GbuException.SessionExpired()
        }
        val text = resp.body?.string() ?: throw GbuException.Network(java.io.IOException("空响应"))
        if (!resp.isSuccessful) {
            val e = GbuException.ApiError(
                stage = GbuException.ApiError.Stage.CourseApi,
                summary = "教务接口返回 HTTP ${resp.code}（教务地址或学期可能不正确）",
                url = url,
                httpStatus = resp.code,
                snippet = text,
            )
            android.util.Log.w("GbuClient", e.detail)
            throw e
        }
        val trimmed = text.trimStart()
        if (trimmed.startsWith("<")) {
            android.util.Log.w("GbuClient", "返回 HTML（登录页）→ 会话过期 url=$url")
            throw GbuException.SessionExpired()
        }
        return runCatching { parse(text) }.getOrElse { cause ->
            val e = GbuException.ApiError(
                stage = GbuException.ApiError.Stage.Parse,
                summary = "教务接口返回的数据无法解析（接口可能已变更）",
                url = url,
                httpStatus = resp.code,
                snippet = text,
            )
            android.util.Log.w("GbuClient", e.detail, cause)
            throw e
        }
    }

    fun parseXnxqTerms(body: String): List<XnxqParser.Term> = XnxqParser.parse(body)

    /** 从日期推算当前学期（queryXnxq 失败时的兜底）。 */
    fun fallbackXnxq(now: java.time.LocalDate = java.time.LocalDate.now()): Triple<String, String, String> {
        val y = now.year
        return when (now.monthValue) {
            in 9..12 -> Triple("$y-${y + 1}", "1", "$y-${y + 1}1")
            in 1..2 -> Triple("${y - 1}-$y", "1", "${y - 1}-${y}1")
            else -> Triple("${y - 1}-$y", "2", "${y - 1}-${y}2")
        }
    }
}
