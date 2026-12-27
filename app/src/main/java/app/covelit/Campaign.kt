package app.covelit

import org.json.JSONArray
import org.json.JSONObject

/** One row of the POC Sheet's Campaigns tab, as the script sends it. */
data class Campaign(
    val rowId: String,
    val campaign: String,
    val name: String,
    val profileLink: String,
    val deliverable: String,
    val platform: String,
    val brand: String,
    val status: String,
    val statusOther: String,
    val liveLink: String,
    val liveDate: String,
    val dealType: String,
    val pan: String,
    val invoice: String,
    val incentive: String,
    val isLive: Boolean,
    val archived: Boolean,
    val accountsPending: Boolean,
) {
    val title get() = campaign.ifBlank { "(no campaign name)" }
    val statusText get() = when (status) {
        "Other" -> statusOther.ifBlank { "Other" }
        "-", "" -> "No status"
        else -> status
    }
    val platformLabel get() = if (platform in setOf("IG", "YT", "X", "Snap")) platform else "Other"
    val dealLabel get() = dealType.ifBlank { "–" }
    val isPaidDeal get() = dealType == "Paid"
    /** PAN and invoice belong to Paid rows only (the script refuses them on Barter, FOC or no deal type). */
    val noInvoiceNeeded get() = dealType != "Paid"
    val hasProfile get() = isWeb(profileLink)
    val hasLive get() = isWeb(liveLink)
    val hasInvoice get() = invoice.startsWith("https://")
    val reminderText get() = "Hey $name, please share your PAN & invoice for $campaign so we can process your payout."

    /** Deal type colours, the same as Covelit PC. */
    val dealColor: Int get() = when (dealType) {
        "Paid" -> 0xFF14B8A6.toInt()
        "Barter" -> 0xFFA855F7.toInt()
        "FOC" -> 0xFF64748B.toInt()
        else -> 0x55FFFFFF
    }

    companion object {
        val STATUSES = listOf(
            "-", "Draft / Concept shared", "Addressing feedback on draft", "Draft approved", "Content shared",
            "Addressing feedback on content", "Content approved", "It's live", "Other"
        )
        private val PAN = Regex("^[A-Z]{5}[0-9]{4}[A-Z]$")
        fun isValidPan(pan: String) = PAN.matches(pan.trim().uppercase())
        private fun isWeb(s: String) = s.startsWith("https://") || s.startsWith("http://")

        fun fromJson(o: JSONObject) = Campaign(
            rowId = o.optString("rowId"),
            campaign = o.optString("campaign"),
            name = o.optString("name"),
            profileLink = o.optString("profileLink"),
            deliverable = o.optString("deliverable"),
            platform = o.optString("platform"),
            brand = o.optString("brand"),
            status = o.optString("status", "-"),
            statusOther = o.optString("statusOther"),
            liveLink = o.optString("liveLink"),
            liveDate = o.optString("liveDate"),
            dealType = o.optString("dealType"),
            pan = o.optString("pan"),
            invoice = o.optString("invoice"),
            incentive = o.optString("incentive", "Unpaid"),
            isLive = o.optBoolean("isLive"),
            archived = o.optBoolean("archived"),
            accountsPending = o.optBoolean("accountsPending"),
        )
    }
}

data class CampaignSummary(
    val currentMonth: String,
    val delivered: Int,
    val inPipeline: Int,
    val total: Int,
    val incentive: Int,
    val accountsPending: Int,
) {
    val counter get() = "$delivered / $total"

    companion object {
        fun fromJson(o: JSONObject?) = o?.let {
            CampaignSummary(
                it.optString("currentMonth"), it.optInt("delivered"), it.optInt("inPipeline"),
                it.optInt("total"), it.optInt("incentive"), it.optInt("accountsPending"),
            )
        }
    }
}

data class InvoiceRef(val url: String, val label: String)

/** The whole campaigns_list answer. */
class CampaignData(json: JSONObject) {
    val currentMonth: String = json.optString("currentMonth")
    val sheetUrl: String = json.optString("sheetUrl")
    val summary: CampaignSummary? = CampaignSummary.fromJson(json.optJSONObject("summary"))
    val campaigns: List<Campaign> = json.optJSONArray("campaigns").objects().map { Campaign.fromJson(it) }.filter { it.rowId.isNotEmpty() }
    private val invoices: JSONObject = json.optJSONObject("invoices") ?: JSONObject()

    fun invoicesFor(creator: String): List<InvoiceRef> =
        invoices.optJSONArray(creator.trim().lowercase()).objects()
            .map { InvoiceRef(it.optString("url"), it.optString("label").ifBlank { "Invoice" }) }
            .filter { it.url.startsWith("https://") }
}

data class LinkItem(val id: String, val name: String, val url: String) {
    val pending get() = id.startsWith("local-")

    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("url", url)

    companion object {
        fun listFrom(array: JSONArray?): List<LinkItem> = array.objects()
            .map { LinkItem(it.optString("id"), it.optString("name"), it.optString("url")) }
            .filter { it.id.isNotEmpty() && (it.url.startsWith("https://") || it.url.startsWith("http://")) }

        fun toArray(list: List<LinkItem>) = JSONArray().also { a -> list.forEach { a.put(it.toJson()) } }
    }
}

/** The next meeting, saved by Covelit PC in CovelitSync/calendar.json. */
data class NextEvent(val title: String, val start: Long, val end: Long) {
    companion object {
        fun fromJson(o: JSONObject?): NextEvent? {
            if (o == null) return null
            return try {
                NextEvent(
                    o.optString("title"),
                    java.time.OffsetDateTime.parse(o.optString("start")).toInstant().toEpochMilli(),
                    java.time.OffsetDateTime.parse(o.optString("end")).toInstant().toEpochMilli(),
                ).takeIf { it.title.isNotBlank() }
            } catch (e: Exception) {
                null
            }
        }
    }
}

internal fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
