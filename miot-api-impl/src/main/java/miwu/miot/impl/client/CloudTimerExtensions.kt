package miwu.miot.impl.client

import java.util.Calendar
import miwu.miot.model.miot.MiotDevice
import miwu.miot.model.requireCodeSuccess
import miwu.miot.model.timer.CloudTimerParser
import miwu.miot.model.timer.CloudTimerScene
import miwu.miot.model.timer.DeleteTimerRequest
import miwu.miot.model.timer.EditTimerRequest
import miwu.miot.model.timer.ListTimersRequest
import miwu.miot.model.timer.TimerActionParam
import miwu.miot.model.timer.TimerSetting
import miwu.miot.service.MiotService
import miwu.miot.utils.runCatchingSuspend

internal suspend fun MiotService.listDeviceTimers(device: MiotDevice): Result<List<CloudTimerScene>> =
    runCatchingSuspend {
        val response = listTimers(ListTimersRequest(did = device.did))
        response.requireCodeSuccess("List cloud timers")
        CloudTimerParser.parseList(response.result)
    }

internal suspend fun MiotService.setDeviceCountdownTimer(
    device: MiotDevice,
    siid: Int,
    piid: Int,
    targetOn: Boolean,
    delayMinutes: Int,
    existingUsId: Long = 0L,
): Result<Unit> = runCatchingSuspend {
    require(delayMinutes > 0) { "delayMinutes must be positive" }
    val targetCal = Calendar.getInstance().apply {
        add(Calendar.MINUTE, delayMinutes)
    }
    val cron = "${targetCal.get(Calendar.MINUTE)} ${targetCal.get(Calendar.HOUR_OF_DAY)} " +
        "${targetCal.get(Calendar.DAY_OF_MONTH)} ${targetCal.get(Calendar.MONTH) + 1} *"
    val fallbackCron = "0 0 1 1 *"
    val onParam = listOf(TimerActionParam(device.did, siid, piid, true))
    val offParam = listOf(TimerActionParam(device.did, siid, piid, false))
    val setting = TimerSetting(
        enableTimer = "1",
        enablePush = "1",
        timerType = "1",
        enableTimerOn = if (targetOn) "1" else "0",
        enableTimerOff = if (targetOn) "0" else "1",
        onTime = if (targetOn) cron else fallbackCron,
        onParam = onParam,
        offTime = if (targetOn) fallbackCron else cron,
        offParam = offParam,
    )
    val request = EditTimerRequest(
        usId = existingUsId,
        did = device.did,
        name = if (targetOn) "倒计时开启" else "倒计时关闭",
        setting = setting,
    )
    editTimer(request).requireCodeSuccess("Set countdown timer")
    Unit
}

internal suspend fun MiotService.deleteDeviceTimer(usId: String): Result<Unit> =
    runCatchingSuspend {
        deleteTimer(DeleteTimerRequest(usId = usId)).requireCodeSuccess("Delete cloud timer")
        Unit
    }
