package com.github.miwu.ui.device

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.OvershootInterpolator
import android.widget.LinearLayout
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.github.miwu.R as AppR
import com.github.miwu.ui.device.DeviceViewModel.Event.DeviceInitiated
import com.github.miwu.utils.Logger
import kndroidx.activity.ViewActivityX
import kndroidx.extension.start
import kndroidx.extension.toast
import kotlinx.coroutines.launch
import miwu.android.R
import miwu.android.wrapper.base.ViewMiwuWrapper
import miwu.miot.model.miot.MiotDevice
import miwu.support.MiwuWidget
import miwu.support.MiwuWrapper
import miwu.support.generated.wrapper.WrapperRegistry
import org.koin.androidx.viewmodel.ext.android.viewModel
import com.github.miwu.databinding.ActivityDeviceBinding as Binding

class DeviceActivity : ViewActivityX<Binding>(Binding::inflate) {
    override val viewModel: DeviceViewModel by viewModel()
    private val logger = Logger()
    private val marginBottom by lazy { resources.getDimensionPixelSize(R.dimen.device_miwu_layout_margin_bottom) }
    private val wrapperList = arrayListOf<ViewMiwuWrapper<*>>()
    private var hasFavoriteAction = false

    override fun init() {
        if (viewModel.device == null || viewModel.manager == null) {
            logger.error("device = ${viewModel.device}, manager = ${viewModel.manager}")
            "设备不可用，请返回后重试".toast()
            finish()
            return
        }
        with(viewModel) {
            lifecycleScope.launch {
                repeatOnLifecycle(Lifecycle.State.STARTED) {
                    launch {
                        event.collect { pendingEvent ->
                            pendingEvent?.let {
                                onEvent(it)
                                consumeEvent(it)
                            }
                        }
                    }
                    launch {
                        countdownState.collect(::renderCountdownState)
                    }
                    launch {
                        outletMetrics.collect(::renderOutletMetrics)
                    }
                }
            }
            printDeviceInfo()
            updateFavoriteButton()
            setupClickAnimations()
            manager?.init()
        }
    }

    private fun setupClickAnimations() {
        listOf(
            binding.countdownModeBtn,
            binding.countdown15m,
            binding.countdown30m,
            binding.countdown60m,
            binding.countdown90m,
            binding.countdownCancel,
            binding.countdownRefresh,
        ).forEach(::applyPressScaleAnimation)
    }

    private fun applyPressScaleAnimation(target: View) {
        target.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate().scaleX(0.93f).scaleY(0.93f).setDuration(75).start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(140)
                        .setInterpolator(OvershootInterpolator(1.2f))
                        .start()
                }
            }
            false
        }
    }

    override fun onDestroy() {
        viewModel.manager?.stop()
        super.onDestroy()
    }

    fun onEvent(event: DeviceViewModel.Event) {
        when (event) {
            DeviceInitiated -> {
                initDeviceLayout()
                if (wrapperList.isNotEmpty()) {
                    binding.placeholder.isVisible = false
                }
                wrapperList.forEach(MiwuWrapper<*>::init)
            }

            is DeviceViewModel.Event.Toast -> {
                event.message.toast()
            }
        }
    }

    fun onToggleCountdownMode() {
        viewModel.toggleCountdownTargetMode()
    }

    fun onStartCountdown(minutes: Int) {
        viewModel.startCountdown(minutes)
    }

    fun onCancelCountdown() {
        viewModel.cancelCountdown()
    }

    fun onRefreshCountdown() {
        viewModel.refreshCountdown()
    }

    private fun renderOutletMetrics(state: DeviceViewModel.OutletMetricsUiState) {
        binding.outletMetricsCard.isVisible = state.visible
        binding.metricPowerValue.text = state.powerText
        binding.metricVoltageValue.text = state.voltageText
        binding.metricCurrentValue.text = state.currentText
        binding.metricConsumptionValue.text = state.consumptionText
    }

    private fun renderCountdownState(state: DeviceViewModel.CountdownUiState) {
        binding.countdownCard.isVisible = state.visible
        binding.countdownModeBtn.text = if (state.targetOn) "到时开启" else "到时关闭"
        binding.countdownStatus.text = state.statusText
        binding.countdownCancel.isVisible = state.activeTimer != null
        val enabled = !state.isLoading
        binding.countdown15m.isEnabled = enabled
        binding.countdown30m.isEnabled = enabled
        binding.countdown60m.isEnabled = enabled
        binding.countdown90m.isEnabled = enabled
        binding.countdownCancel.isEnabled = enabled
        binding.countdownRefresh.isEnabled = enabled
        binding.countdownModeBtn.isEnabled = enabled
    }

    fun onStarButtonClick() {
        val isFavorite = viewModel.toggleFavorite()
        hasFavoriteAction = true
        updateFavoriteButton()
        if (isFavorite) {
            AppR.string.device_favorited.toast()
        } else {
            AppR.string.device_unfavorited.toast()
        }
    }

    private fun updateFavoriteButton() {
        binding.favoriteButton.setText(
            when {
                viewModel.isFavorite -> AppR.string.device_favorited
                hasFavoriteAction -> AppR.string.device_unfavorited
                else -> AppR.string.favorite_device
            }
        )
    }

    private inline fun <reified T : ViewGroup> T.addWidget(
        widget: MiwuWidget<*>,
        onWrapperCreated: T.(ViewMiwuWrapper<*>) -> Unit = { addWrapper(it) }
    ) = createWrapper(widget)
        ?.also { logger.debug("Widget found: {}", widget) }
        ?.also { isVisible = true }
        ?.also { onWrapperCreated(it) }
        ?.also(wrapperList::add)

    private fun ViewGroup.addWrapper(wrapper: ViewMiwuWrapper<*>) =
        wrapper.view
            .apply { layoutParams = createLayoutParams() }
            .let(::addView)

    private fun createLayoutParams() =
        LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            setMargins(0, 0, 0, marginBottom)
        }

    private fun initDeviceLayout() {
        val useCompactOutletMetrics = viewModel.outletMetrics.value.visible
        with(viewModel.manager?.layout ?: return) {
            with(binding) {
                Header {
                    if (useCompactOutletMetrics && it.serviceName == "power-consumption") {
                        return@Header
                    }
                    header.addWidget(it)
                }
                HeaderPanel {
                    headerPanel.addWidget(it)
                }
                ControlPanel {
                    controlPanel.addWidget(it)
                }
                Body {
                    body.addWidget(it) { add(it.view) }
                }
                FooterPanel {
                    footerPanel.addWidget(it)
                }
                Footer {
                    footer.addWidget(it)
                }
                Unknown {
                    unknown.addWidget(it)
                }
            }
        }
    }

    private fun createWrapper(miotWidget: MiwuWidget<*>): ViewMiwuWrapper<*>? =
        WrapperRegistry.create(this, miotWidget)

    companion object {
        fun Context.startDeviceActivity(device: MiotDevice) {
            start<DeviceActivity> {
                putExtra("did", device.did)
            }
        }
    }
}
