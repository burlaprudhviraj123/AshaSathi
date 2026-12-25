package org.arogyasathi.app.sync

import android.content.ContentValues
import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.zetetic.database.sqlcipher.SQLiteDatabase
import org.arogyasathi.app.data.ArogyasathiDbHelper
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class DirectNeonSession(
    val jwt: String,
    val email: String,
    val userId: String,
)

data class DirectNeonSyncSummary(
    val success: Boolean,
    val ashaCount: Int = 0,
    val memberCount: Int = 0,
    val protocolCount: Int = 0,
    val message: String = "",
)

/**
 * Direct serverless client for Neon Auth (Better Auth) + Neon Data API (PostgREST).
 * Zero FastAPI / Cloud Run backend server needed.
 *
 * - Auth: `POST .../neondb/auth/sign-in/email` -> `Set-Cookie` -> `GET .../token` -> 3-part JWT.
 * - Data: `GET .../neondb/rest/v1/{ashas,households,members,protocols}` into local SQLCipher DB.
 */
object NeonDirectClient {
    private const val TAG = "NeonDirect"
    private const val PREFS = "arogyasathi_neon_prefs"
    private const val KEY_JWT = "neon_jwt"

    const val DEFAULT_AUTH_URL =
        "https://ep-jolly-moon-b5sibtya.neonauth.c-7.us-east-2.aws.neon.tech/neondb/auth"
    const val DEFAULT_REST_URL =
        "https://ep-jolly-moon-b5sibtya.apirest.c-7.us-east-2.aws.neon.tech/neondb/rest/v1"

    private val authOrigin: String
        get() = runCatching {
            val u = URL(DEFAULT_AUTH_URL)
            "${u.protocol}://${u.host}"
        }.getOrDefault(DEFAULT_AUTH_URL)

    fun saveJwt(context: Context, jwt: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_JWT, jwt).apply()
    }

    fun getSavedJwt(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_JWT, null)

    fun clearJwt(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().remove(KEY_JWT).apply()
    }

    fun toAuthEmail(identifier: String): String {
        val clean = identifier.trim().lowercase()
        if (clean.contains("@")) return clean
        val digits = clean.filter { it.isDigit() }
        val normalized = if (digits.length >= 10 && clean.none { it.isLetter() }) {
            digits.takeLast(10)
        } else {
            clean.replace(Regex("""[^a-z0-9._-]"""), "")
        }
        return "$normalized@asha.ashasathi.org"
    }

    fun pinToPassword(pin: String): String {
        val digits = pin.filter { it.isDigit() }
        require(digits.length == 6) { "Enter a 6-digit PIN." }
        return "ASHA#$digits"
    }

    suspend fun signInWithPin(identifier: String, pin: String): Result<DirectNeonSession> =
        withContext(Dispatchers.IO) {
            runCatching {
                val email = toAuthEmail(identifier)
                val password = pinToPassword(pin)
                val body = JSONObject().put("email", email).put("password", password).toString()
                val res = request("POST", "$DEFAULT_AUTH_URL/sign-in/email", body = body, origin = authOrigin)
                if (res.code !in 200..299) {
                    throw IllegalStateException("Neon Auth rejected login (HTTP ${res.code}).")
                }
                val json = JSONObject(res.body)
                val userObj = json.optJSONObject("user")

                // Better Auth returns an opaque session token; exchange cookie via GET /token for a 3-part JWT.
                var jwt = listOfNotNull(res.authJwtHeader, json.optString("access_token"), json.optString("token"))
                    .firstOrNull { it.count { ch -> ch == '.' } == 2 }
                if (jwt == null && res.cookieHeader.isNotBlank()) {
                    val tokRes = request("GET", "$DEFAULT_AUTH_URL/token", cookie = res.cookieHeader, origin = authOrigin)
                    if (tokRes.code in 200..299) {
                        jwt = JSONObject(tokRes.body).optString("token").takeIf { it.count { ch -> ch == '.' } == 2 }
                    }
                }
                if (jwt.isNullOrBlank()) error("Neon Auth did not return a valid JWT token.")
                DirectNeonSession(
                    jwt = jwt,
                    email = userObj?.optString("email")?.ifBlank { email } ?: email,
                    userId = userObj?.optString("id").orEmpty(),
                )
            }
        }

    suspend fun syncIntoLocalDb(
        context: Context,
        jwt: String,
        ashaId: String? = null,
    ): DirectNeonSyncSummary = withContext(Dispatchers.IO) {
        runCatching {
            val ashasRes = request("GET", "$DEFAULT_REST_URL/ashas?select=*", jwt = jwt)
            if (ashasRes.code !in 200..299) {
                return@runCatching DirectNeonSyncSummary(
                    success = false,
                    message = "Neon sync failed (HTTP ${ashasRes.code}).",
                )
            }
            val filter = if (!ashaId.isNullOrBlank()) {
                "&asha_id=eq.${URLEncoder.encode(ashaId, "UTF-8")}"
            } else {
                ""
            }
            val hhRes = request("GET", "$DEFAULT_REST_URL/households?select=*$filter", jwt = jwt)
            val memRes = request("GET", "$DEFAULT_REST_URL/members?select=*$filter", jwt = jwt)
            val protoRes = request("GET", "$DEFAULT_REST_URL/protocols?select=*", jwt = jwt)

            val ashas = JSONArray(ashasRes.body)
            val households = if (hhRes.code in 200..299) JSONArray(hhRes.body) else JSONArray()
            val members = if (memRes.code in 200..299) JSONArray(memRes.body) else JSONArray()
            val protocols = if (protoRes.code in 200..299) JSONArray(protoRes.body) else JSONArray()

            val db = ArogyasathiDbHelper.getInstance(context.applicationContext).writableDatabase
            db.beginTransaction()
            try {
                for (i in 0 until ashas.length()) {
                    val o = ashas.optJSONObject(i) ?: continue
                    val cv = ContentValues().apply {
                        put("asha_id", o.optString("asha_id"))
                        put("name", o.optString("asha_name").ifBlank { o.optString("name") })
                        put("phone", o.optString("phone"))
                        put("villages_csv", o.optString("villages").ifBlank { o.optString("villages_csv") })
                        put("sub_centre", o.optString("sub_centre"))
                        put("sub_centre_id", o.optString("sub_centre_id"))
                        put("parent_phc", o.optString("parent_phc"))
                        put("mo_name", o.optString("mo_name"))
                        put("mo_phone", o.optString("mo_phone"))
                        put("anm_name", o.optString("anm_name"))
                        put("anm_phone", o.optString("anm_phone"))
                    }
                    db.insertWithOnConflict(ArogyasathiDbHelper.TABLE_ASHAS, null, cv, SQLiteDatabase.CONFLICT_REPLACE)
                }

                for (i in 0 until households.length()) {
                    val o = households.optJSONObject(i) ?: continue
                    val cv = ContentValues().apply {
                        put("household_id", o.optString("household_id"))
                        put("village", o.optString("village"))
                        put("asha_id", o.optString("asha_id"))
                        put("house_no", o.optString("house_no"))
                        put("head_member_id", o.optString("head_member_id"))
                        put("head_name", o.optString("head_name"))
                        put("members_count", o.optInt("members_count", 0))
                    }
                    db.insertWithOnConflict(ArogyasathiDbHelper.TABLE_HOUSEHOLDS, null, cv, SQLiteDatabase.CONFLICT_REPLACE)
                }

                for (i in 0 until members.length()) {
                    val o = members.optJSONObject(i) ?: continue
                    val cv = ContentValues().apply {
                        put("member_id", o.optString("member_id"))
                        put("household_id", o.optString("household_id"))
                        put("village", o.optString("village"))
                        put("asha_id", o.optString("asha_id"))
                        put("name", o.optString("name"))
                        put("relation", o.optString("relation"))
                        put("sex", o.optString("sex"))
                        put("dob", o.optString("dob"))
                        put("is_pregnant", if (o.optString("pregnant").equals("Y", true) || o.optBoolean("is_pregnant")) 1 else 0)
                        put("lmp_date", o.optString("lmp_date").takeUnless { it == "null" })
                        put("edd", o.optString("edd").takeUnless { it == "null" })
                        put("anc_visit_dates", o.optString("anc_visit_dates").takeUnless { it == "null" })
                        put("last_anc_bp", o.optString("last_anc_bp").takeUnless { it == "null" })
                        if (!o.isNull("last_hb_gdl")) put("last_hb_gdl", o.optDouble("last_hb_gdl"))
                        put("td_booster_eligible", if (o.optString("td_booster_eligible").equals("Y", true)) 1 else 0)
                        put("td_doses", o.optString("td_doses").takeUnless { it == "null" })
                        put("place_of_delivery", o.optString("place_of_delivery").takeUnless { it == "null" })
                        if (!o.isNull("birth_weight_kg")) put("birth_weight_kg", o.optDouble("birth_weight_kg"))
                        put("hbnc_visits_done", o.optString("hbnc_visits_done").takeUnless { it == "null" })
                        put("child_vaccines", o.optString("child_vaccines").takeUnless { it == "null" })
                        if (!o.isNull("last_muac_cm")) put("last_muac_cm", o.optDouble("last_muac_cm"))
                        put("last_muac_date", o.optString("last_muac_date").takeUnless { it == "null" })
                        put("bilateral_pitting_oedema", if (o.optString("bilateral_pitting_oedema").equals("Y", true)) 1 else 0)
                        put("ncd_condition", o.optString("ncd_condition").takeUnless { it == "null" })
                        put("last_bp_check_date", o.optString("last_bp_check_date").takeUnless { it == "null" })
                        put("last_bp_reading", o.optString("last_bp_reading").takeUnless { it == "null" })
                        put("last_sugar_check_date", o.optString("last_sugar_check_date").takeUnless { it == "null" })
                        if (!o.isNull("last_rbs_mg_dl")) put("last_rbs_mg_dl", o.optDouble("last_rbs_mg_dl"))
                    }
                    db.insertWithOnConflict(ArogyasathiDbHelper.TABLE_MEMBERS, null, cv, SQLiteDatabase.CONFLICT_REPLACE)
                }

                for (i in 0 until protocols.length()) {
                    val o = protocols.optJSONObject(i) ?: continue
                    val cv = ContentValues().apply {
                        put("section_id", o.optString("section_id"))
                        put("title", o.optString("title"))
                        put("body", o.optString("text").ifBlank { o.optString("body") })
                        put("category", o.optString("category"))
                    }
                    db.insertWithOnConflict(ArogyasathiDbHelper.TABLE_PROTOCOLS, null, cv, SQLiteDatabase.CONFLICT_REPLACE)
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }

            val msg = "Synced ${members.length()} patients & ${protocols.length()} protocols from Neon Postgres."
            Log.i(TAG, msg)
            DirectNeonSyncSummary(
                success = true,
                ashaCount = ashas.length(),
                memberCount = members.length(),
                protocolCount = protocols.length(),
                message = msg,
            )
        }.getOrElse { e ->
            Log.e(TAG, "Direct Neon sync failed: ${e.message}", e)
            DirectNeonSyncSummary(success = false, message = e.message ?: "Neon sync failed.")
        }
    }

    private data class HttpResponse(
        val code: Int,
        val body: String,
        val authJwtHeader: String?,
        val cookieHeader: String,
    )

    private fun request(
        method: String,
        url: String,
        body: String? = null,
        jwt: String? = null,
        cookie: String? = null,
        origin: String? = null,
    ): HttpResponse {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("Accept", "application/json")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
            if (!jwt.isNullOrBlank()) setRequestProperty("Authorization", "Bearer $jwt")
            if (!cookie.isNullOrBlank()) setRequestProperty("Cookie", cookie)
            if (!origin.isNullOrBlank()) setRequestProperty("Origin", origin)
        }
        if (body != null) {
            conn.outputStream.bufferedWriter(Charsets.UTF_8).use { it.write(body) }
        }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        val jwtHeader = conn.getHeaderField("set-auth-jwt")
        val cookies = conn.headerFields.entries
            .filter { it.key.equals("Set-Cookie", ignoreCase = true) }
            .flatMap { it.value }
            .mapNotNull { it.substringBefore(";").trim().takeIf { s -> s.contains("=") } }
            .joinToString("; ")
        conn.disconnect()
        return HttpResponse(code, text, jwtHeader, cookies)
    }
}
