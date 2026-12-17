package miwu.miot.model.timer

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class CloudTimerScene(
    val usId: String,
    val did: String,
    val name: String,
    val enabled: Boolean,
    val isCountdown: Boolean,
    val actionOn: Boolean,
    val cron: String,
)

@Serializable
data class ListTimersRequest(
    @SerialName("did") val did: String,
    @SerialName("st_id") val stId: Int = 8,
    @SerialName("identify") val identify: String = did,
)

@Serializable
data class DeleteTimerRequest(
    @SerialName("us_id") val usId: String,
)

@Serializable
data class EditTimerRequest(
    @SerialName("us_id") val usId: Long = 0L,
    @SerialName("did") val did: String,
    @SerialName("identify") val identify: String = did,
    @SerialName("st_id") val stId: Int = 8,
    @SerialName("name") val name: String,
    @SerialName("authed") val authed: List<String> = listOf(did),
    @SerialName("setting") val setting: TimerSetting,
)

@Serializable
data class TimerSetting(
    @SerialName("enable_timer") val enableTimer: String = "1",
    @SerialName("enable_push") val enablePush: String = "1",
    @SerialName("timer_type") val timerType: String = "1",
    @SerialName("enable_timer_on") val enableTimerOn: String,
    @SerialName("enable_timer_off") val enableTimerOff: String,
    @SerialName("on_time") val onTime: String,
    @SerialName("on_method") val onMethod: String = "set_properties",
    @SerialName("on_param") val onParam: List<TimerActionParam>,
    @SerialName("off_time") val offTime: String,
    @SerialName("off_method") val offMethod: String = "set_properties",
    @SerialName("off_param") val offParam: List<TimerActionParam>,
)

@Serializable
data class TimerActionParam(
    @SerialName("did") val did: String,
    @SerialName("siid") val siid: Int,
    @SerialName("piid") val piid: Int,
    @SerialName("value") val value: Boolean,
)

object CloudTimerParser {

    fun parseList(result: JsonElement?): List<CloudTimerScene> {
        if (result == null) return emptyList()
        val items = when (result) {
            is JsonArray -> result.mapNotNull { it as? JsonObject }
            is JsonObject -> result.values.mapNotNull { it as? JsonObject }
            else -> emptyList()
        }
        return items.mapNotNull(::parseItem)
    }

    private fun parseItem(obj: JsonObject): CloudTimerScene? {
        val usId = obj["us_id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
        val setting = obj["setting"] as? JsonObject ?: return null
        val did = obj["did"]?.jsonPrimitive?.contentOrNull
            ?: obj["identify"]?.jsonPrimitive?.contentOrNull
            ?: ""
        val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: ""
        val status = obj["status"]?.jsonPrimitive?.intOrNull ?: 0
        val enableTimer = setting["enable_timer"].asFlag()
        val timerType = setting["timer_type"]?.jsonPrimitive?.contentOrNull ?: ""
        val enableOn = setting["enable_timer_on"].asFlag()
        val enableOff = setting["enable_timer_off"].asFlag()
        val isCountdown = timerType == "1"
        val actionOn = enableOn && !enableOff
        val cron = when {
            enableOff -> setting["off_time"]?.jsonPrimitive?.contentOrNull.orEmpty()
            enableOn -> setting["on_time"]?.jsonPrimitive?.contentOrNull.orEmpty()
            else -> ""
        }
        return CloudTimerScene(
            usId = usId,
            did = did,
            name = name,
            enabled = enableTimer && status == 0 && (enableOn || enableOff),
            isCountdown = isCountdown,
            actionOn = actionOn,
            cron = cron,
        )
    }

    private fun JsonElement?.asFlag(): Boolean {
        val primitive = this as? JsonPrimitive ?: return false
        primitive.booleanOrNull?.let { return it }
        primitive.intOrNull?.let { return it != 0 }
        return primitive.contentOrNull == "1" || primitive.contentOrNull.equals("true", ignoreCase = true)
    }
}
