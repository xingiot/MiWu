package miwu.miot.service

import kotlinx.serialization.json.JsonElement
import miwu.miot.model.MiotResponse
import miwu.miot.model.att.ActionList
import miwu.miot.model.att.PropertyList
import miwu.miot.model.request.ActionBody
import miwu.miot.model.request.GetParams
import miwu.miot.model.request.SetParams
import miwu.miot.model.timer.DeleteTimerRequest
import miwu.miot.model.timer.EditTimerRequest
import miwu.miot.model.timer.ListTimersRequest
import retrofit2.http.Body
import retrofit2.http.POST

interface MiotService {
    @POST("miotspec/prop/set")
    suspend fun setDeviceAtt(@Body body: SetParams): MiotResponse<PropertyList>

    @POST("miotspec/prop/get")
    suspend fun getDeviceAtt(@Body body: GetParams): MiotResponse<PropertyList>

    @POST("miotspec/action")
    suspend fun doAction(@Body body: ActionBody): MiotResponse<ActionList>

    @POST("scene/list")
    suspend fun listTimers(@Body body: ListTimersRequest): MiotResponse<JsonElement>

    @POST("scene/edit")
    suspend fun editTimer(@Body body: EditTimerRequest): MiotResponse<JsonElement>

    @POST("scene/delete")
    suspend fun deleteTimer(@Body body: DeleteTimerRequest): MiotResponse<JsonElement>
}
