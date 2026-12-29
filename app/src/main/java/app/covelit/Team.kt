package app.covelit

import org.json.JSONObject

/** You, as authLogin / authMe send it. */
data class Employee(
    val employeeId: String,
    val name: String,
    val email: String,
    val designation: String,
    val phone: String,
    val businessEmail: String,
    val personalEmail: String,
    val dpUrl: String,
    val sheetUrl: String,
) {
    val firstName get() = name.trim().split(Regex("\\s+")).firstOrNull().orEmpty().ifBlank { "there" }

    companion object {
        const val BUSINESS_EMAIL = "business@horusmedia.co.in"

        fun fromJson(o: JSONObject) = Employee(
            employeeId = o.optString("employeeId"),
            name = o.optString("name"),
            email = o.optString("email"),
            designation = o.optString("designation"),
            phone = o.optString("phone"),
            businessEmail = o.optString("businessEmail").ifBlank { BUSINESS_EMAIL },
            personalEmail = o.optString("personalEmail").ifBlank { o.optString("email") },
            dpUrl = o.optString("dpUrl"),
            sheetUrl = o.optString("sheetUrl"),
        ).takeIf { it.employeeId.isNotBlank() }
    }
}

/** Config tab values the apps read (update banner). */
data class AppConfig(val latestAndroidVersion: String, val androidDownloadUrl: String) {
    companion object {
        fun fromJson(text: String): AppConfig {
            val o = try { JSONObject(text.ifBlank { "{}" }) } catch (e: Exception) { JSONObject() }
            return AppConfig(o.optString("LatestAndroidVersion").trim(), o.optString("AndroidDownloadUrl").trim())
        }

        /** true when [latest] is a newer dotted version than [current], e.g. 10.1 > 10.0. */
        fun isNewer(latest: String, current: String): Boolean {
            fun parts(v: String) = v.trim().removePrefix("v").split('.', '-', ' ').map { it.toIntOrNull() ?: 0 }
            val a = parts(latest)
            val b = parts(current)
            for (i in 0 until maxOf(a.size, b.size)) {
                val x = a.getOrElse(i) { 0 }
                val y = b.getOrElse(i) { 0 }
                if (x != y) return x > y
            }
            return false
        }
    }
}

data class Teammate(
    val employeeId: String,
    val name: String,
    val designation: String,
    val dpUrl: String,
    val status: String,
    val coveredBy: String,
    val coveredByName: String,
    val isMe: Boolean,
) {
    val away get() = status == "Away"
    val statusText get() = if (away) (if (coveredByName.isNotBlank()) "Away · $coveredByName covers" else "Away") else "Available"

    companion object {
        fun fromJson(o: JSONObject) = Teammate(
            o.optString("employeeId"), o.optString("name"), o.optString("designation"), o.optString("dpUrl"),
            o.optString("status", "Available"), o.optString("coveredBy"), o.optString("coveredByName"), o.optBoolean("isMe"),
        )
    }
}

data class Poke(val pokeId: String, val otherId: String, val otherName: String, val otherDpUrl: String, val level: Int, val updatedAt: String = "")

/** getTeamStatus: the team, who poked you, and who you poked. */
class TeamStatus(json: JSONObject) {
    val team: List<Teammate> = json.optJSONArray("team").objects().map { Teammate.fromJson(it) }.filter { it.employeeId.isNotBlank() }
    val me: Teammate? = json.optJSONObject("me")?.let { Teammate.fromJson(it) } ?: team.firstOrNull { it.isMe }
    val others get() = team.filter { !it.isMe && it.employeeId != me?.employeeId }
    val incoming: List<Poke> = json.optJSONArray("incomingPokes").objects().map {
        Poke(it.optString("pokeId"), it.optString("fromEmployeeId"), it.optString("fromName"),
            if (it.isNull("fromDpUrl")) "" else it.optString("fromDpUrl"), it.optInt("level"), it.optString("updatedAt"))
    }.filter { it.level in 1..3 }
    val outgoing: List<Poke> = json.optJSONArray("outgoingPokes").objects().map {
        Poke(it.optString("pokeId"), it.optString("toEmployeeId"), "", "", it.optInt("level"))
    }.filter { it.level in 1..3 }

    fun incomingFrom(id: String) = incoming.firstOrNull { it.otherId == id }
    fun outgoingTo(id: String) = outgoing.firstOrNull { it.otherId == id }?.level ?: 0

    companion object {
        /** Poke colours: Low green, Mid amber, High red. */
        fun levelColor(level: Int): Int = when (level) {
            1 -> 0xFF30D158.toInt()
            2 -> 0xFFFF9F0A.toInt()
            3 -> 0xFFFF453A.toInt()
            else -> 0x66FFFFFF
        }

        fun levelName(level: Int) = when (level) { 1 -> "Low"; 2 -> "Mid"; 3 -> "High"; else -> "Poke" }
    }
}
