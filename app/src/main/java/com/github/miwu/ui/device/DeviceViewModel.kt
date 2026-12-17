package com.github.miwu.ui.device

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import miwu.dispatchers.IoDispatcher
import miwu.dispatchers.UiDispatcher
import com.github.miwu.domain.gateway.MiotClientFactory
import com.github.miwu.domain.repository.FavoriteDeviceRepository
import com.github.miwu.domain.usecase.device.ResolveDeviceSessionUseCase
import com.github.miwu.utils.Logger
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.Locale
import miwu.android.icon.generated.icon.AndroidIcons
import miwu.android.translate.AndroidTranslateHelper
import miwu.miot.model.spec.SpecAtt
import miwu.miot.model.miot.MiotDevice
import miwu.miot.model.timer.CloudTimerScene
import miwu.miot.provider.MiotSpecAttrProvider
import miwu.support.manager.MiotDeviceManager
import org.koin.core.annotation.KoinViewModel
import org.koin.core.annotation.Named
import org.koin.core.annotation.Provided

@KoinViewModel
class DeviceViewModel(
    @Provided private val application: Application,
    @Provided private val savedStateHandle: SavedStateHandle,
    @UiDispatcher private val uiDispatcher: CoroutineDispatcher,
    @IoDispatcher private val workDispatcher: CoroutineDispatcher,
    private val favoriteDeviceRepository: FavoriteDeviceRepository,
    private val specAttrProvider: MiotSpecAttrProvider,
    resolveDeviceSession: ResolveDeviceSessionUseCase,
    clientFactory: MiotClientFactory,
) : AndroidViewModel(application), MiotDeviceManager.Callback {
    private val logger = Logger()
    private val mutableEvent = MutableStateFlow<Event?>(null)
    private val mutableCountdownState = MutableStateFlow(CountdownUiState())
    private val mutableOutletMetrics = MutableStateFlow(OutletMetricsUiState())
    private var switchTarget: Pair<Int, Int>? = null
    private var powerPropKey: Pair<Int, Int>? = null
    private var voltagePropKey: Pair<Int, Int>? = null
    private var currentPropKey: Pair<Int, Int>? = null
    private var consumptionPropKey: Pair<Int, Int>? = null
    @Volatile
    private var currentSwitchOn: Boolean? = null
    @Volatile
    private var suppressSwitchCancel: Boolean = false
    private val session = resolveDeviceSession(savedStateHandle["did"])
    val device: MiotDevice? = session?.device
    private val user = session?.user
    private val miotDeviceClient = user?.let(clientFactory::createDeviceClient)
    val event: StateFlow<Event?> = mutableEvent.asStateFlow()
    val countdownState: StateFlow<CountdownUiState> = mutableCountdownState.asStateFlow()
    val outletMetrics: StateFlow<OutletMetricsUiState> = mutableOutletMetrics.asStateFlow()
    val isFromTile = savedStateHandle.get<Boolean>("isFromTile") ?: false
    private var favorite = device?.let { current ->
        favoriteDeviceRepository.devices.value.any { it.did == current.did }
    } == true
    val isFavorite: Boolean get() = favorite
    val manager: MiotDeviceManager? by lazy {
        val currentDevice = device ?: return@lazy null
        MiotDeviceManager.build(
            miotDeviceClient,
            specAttrProvider,
            currentDevice,
            AndroidIcons,
            AndroidCache(application),
            AndroidTranslateHelper,
            uiDispatcher,
            workDispatcher,
            this
        )
    }

    fun printDeviceInfo() {
        device?.run {
            logger.info(
                "Current device: model={}, did={}, isOnline={}, specType={}",
                model,
                did,
                isOnline,
                specType,
            )
        }
    }

    fun addFavorite() {
        device?.let { currentDevice ->
            viewModelScope.launch { favoriteDeviceRepository.add(currentDevice) }
        }
    }

    fun toggleFavorite(): Boolean {
        val currentDevice = device ?: return favorite
        favorite = !favorite
        viewModelScope.launch {
            if (favorite) favoriteDeviceRepository.add(currentDevice)
            else favoriteDeviceRepository.remove(currentDevice)
        }
        return favorite
    }

    override fun onDeviceInitiated() {
        mutableEvent.value = Event.DeviceInitiated
    }

    fun consumeEvent(event: Event) {
        mutableEvent.compareAndSet(event, null)
    }

    override fun onCleared() {
        miotDeviceClient?.close()
        super.onCleared()
    }

    override fun onDeviceAttLoaded(specAtt: SpecAtt) {
        logger.info("Device attributes loaded: did={}", device?.did)
        val switchService = specAtt.services.firstOrNull { it.name == "switch" }
        val onProperty = switchService?.properties?.firstOrNull {
            it.name == "on" && "write" in it.access
        }
        if (switchService != null && onProperty != null) {
            switchTarget = switchService.iid to onProperty.iid
            mutableCountdownState.value = mutableCountdownState.value.copy(visible = true)
            refreshCountdown()
        }
        val powerService = specAtt.services.firstOrNull { it.name == "power-consumption" }
        if (powerService != null) {
            powerPropKey = powerService.properties?.firstOrNull { it.name == "electric-power" }
                ?.let { powerService.iid to it.iid }
            voltagePropKey = powerService.properties?.firstOrNull { it.name == "voltage" }
                ?.let { powerService.iid to it.iid }
            currentPropKey = powerService.properties?.firstOrNull { it.name == "electric-current" }
                ?.let { powerService.iid to it.iid }
            consumptionPropKey = powerService.properties?.firstOrNull { it.name == "power-consumption" }
                ?.let { powerService.iid to it.iid }
            if (powerPropKey != null || voltagePropKey != null || currentPropKey != null || consumptionPropKey != null) {
                mutableOutletMetrics.value = mutableOutletMetrics.value.copy(visible = true)
            }
        }
    }

    override fun onPropertyUpdated(siid: Int, piid: Int, value: Any?) {
        val key = siid to piid
        if (key == switchTarget) {
            currentSwitchOn = when (value) {
                is Boolean -> value
                is String -> value.toBooleanStrictOrNull()
                else -> currentSwitchOn
            }
        }
        val text = formatMetricNumber(value) ?: return
        val current = mutableOutletMetrics.value
        when (key) {
            powerPropKey -> mutableOutletMetrics.value = current.copy(powerText = "$text W")
            voltagePropKey -> mutableOutletMetrics.value = current.copy(voltageText = "$text V")
            currentPropKey -> mutableOutletMetrics.value = current.copy(currentText = "$text A")
            consumptionPropKey -> mutableOutletMetrics.value = current.copy(consumptionText = "$text kWh")
        }
    }

    private fun formatMetricNumber(value: Any?): String? {
        if (value == null) return null
        return when (value) {
            is Float -> if (value % 1f == 0f) value.toInt().toString() else String.format(Locale.US, "%.2f", value)
            is Double -> if (value % 1.0 == 0.0) value.toInt().toString() else String.format(Locale.US, "%.2f", value)
            else -> value.toString()
        }
    }

    override fun onPropertyWriteRequested(siid: Int, piid: Int, value: Any) {
        val target = switchTarget ?: return
        if (siid != target.first || piid != target.second) return
        if (value is Boolean) {
            currentSwitchOn = value
        }
        if (suppressSwitchCancel) return
        if (mutableCountdownState.value.activeTimer != null) {
            cancelCountdown(toastMessage = "已手动操作开关，自动结束倒计时")
        }
    }

    fun toggleCountdownTargetMode() {
        val current = mutableCountdownState.value
        mutableCountdownState.value = current.copy(targetOn = !current.targetOn)
    }

    fun refreshCountdown() {
        val currentDevice = device ?: return
        val client = miotDeviceClient ?: return
        viewModelScope.launch {
            mutableCountdownState.value = mutableCountdownState.value.copy(isLoading = true)
            val result = withContext(workDispatcher) { client.listTimers(currentDevice) }
            result.onSuccess { timers ->
                val active = timers.firstOrNull { it.enabled && it.isCountdown }
                    ?: timers.firstOrNull { it.enabled }
                mutableCountdownState.value = mutableCountdownState.value.copy(
                    isLoading = false,
                    activeTimer = active,
                    statusText = active?.let(::formatTimerStatus) ?: "未设置（点击下方档位）",
                )
            }.onFailure { error ->
                logger.warn("Load cloud timers failed: {}", error.message)
                mutableCountdownState.value = mutableCountdownState.value.copy(
                    isLoading = false,
                    statusText = "查询失败，请点刷新",
                )
            }
        }
    }

    fun startCountdown(minutes: Int) {
        val currentDevice = device ?: return
        val client = miotDeviceClient ?: return
        val (siid, piid) = switchTarget ?: return
        val current = mutableCountdownState.value
        val targetOn = current.targetOn
        val existingUsId = current.activeTimer?.takeIf { it.isCountdown }?.usId?.toLongOrNull() ?: 0L
        val desiredInitialState = !targetOn
        val needAutoSwitch = currentSwitchOn != desiredInitialState
        viewModelScope.launch {
            mutableCountdownState.value = current.copy(isLoading = true, statusText = "正在下发云端倒计时...")
            if (needAutoSwitch) {
                suppressSwitchCancel = true
                try {
                    manager?.updateValue(siid, piid, desiredInitialState)
                } finally {
                    suppressSwitchCancel = false
                }
            }
            val result = withContext(workDispatcher) {
                client.setCountdownTimer(
                    device = currentDevice,
                    siid = siid,
                    piid = piid,
                    targetOn = targetOn,
                    delayMinutes = minutes,
                    existingUsId = existingUsId,
                )
            }
            result.onSuccess {
                val actionLabel = if (targetOn) "开启" else "关闭"
                val prefix = if (needAutoSwitch) {
                    if (desiredInitialState) "已自动开启，" else "已自动关闭，"
                } else {
                    "已设置 "
                }
                mutableEvent.value = Event.Toast("${prefix}${minutes} 分钟后$actionLabel")
                refreshCountdown()
            }.onFailure { error ->
                logger.warn("Set countdown failed: {}", error.message)
                mutableCountdownState.value = mutableCountdownState.value.copy(isLoading = false)
                mutableEvent.value = Event.Toast("设置倒计时失败: ${error.message ?: "未知错误"}")
            }
        }
    }

    fun cancelCountdown(toastMessage: String = "已取消云端倒计时") {
        val client = miotDeviceClient ?: return
        val activeTimer = mutableCountdownState.value.activeTimer ?: return
        viewModelScope.launch {
            mutableCountdownState.value = mutableCountdownState.value.copy(
                isLoading = true,
                statusText = "正在取消倒计时...",
            )
            val result = withContext(workDispatcher) { client.deleteTimer(activeTimer.usId) }
            result.onSuccess {
                mutableEvent.value = Event.Toast(toastMessage)
                refreshCountdown()
            }.onFailure { error ->
                logger.warn("Cancel countdown failed: {}", error.message)
                mutableCountdownState.value = mutableCountdownState.value.copy(isLoading = false)
                mutableEvent.value = Event.Toast("取消失败: ${error.message ?: "未知错误"}")
            }
        }
    }

    private fun formatTimerStatus(timer: CloudTimerScene): String {
        val actionLabel = if (timer.actionOn) "开启" else "关闭"
        val parts = timer.cron.trim().split(Regex("\\s+"))
        if (parts.size < 4) return "已启用：$actionLabel"
        val minute = parts[0].toIntOrNull() ?: return "已启用：$actionLabel"
        val hour = parts[1].toIntOrNull() ?: return "已启用：$actionLabel"
        val day = parts[2].toIntOrNull()
        val month = parts[3].toIntOrNull()
        val timeStr = String.format(Locale.getDefault(), "%02d:%02d", hour, minute)
        if (day == null || month == null) {
            return "定时 $timeStr $actionLabel"
        }
        val now = Calendar.getInstance()
        val target = Calendar.getInstance().apply {
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis < now.timeInMillis - 60_000L) {
                add(Calendar.YEAR, 1)
            }
        }
        val diffMinutes = ((target.timeInMillis - now.timeInMillis) / 60_000L).coerceAtLeast(0L)
        return if (diffMinutes > 0L) {
            "约 ${diffMinutes} 分钟后$actionLabel ($timeStr)"
        } else {
            "即将$actionLabel ($timeStr)"
        }
    }

    data class OutletMetricsUiState(
        val visible: Boolean = false,
        val powerText: String = "-- W",
        val voltageText: String = "-- V",
        val currentText: String = "-- A",
        val consumptionText: String = "-- kWh",
    )

    data class CountdownUiState(
        val visible: Boolean = false,
        val isLoading: Boolean = false,
        val targetOn: Boolean = false,
        val activeTimer: CloudTimerScene? = null,
        val statusText: String = "未设置",
    )

    sealed interface Event {
        object DeviceInitiated : Event
        data class Toast(val message: String) : Event
    }
}
