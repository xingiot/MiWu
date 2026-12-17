package miwu.android.wrapper.common

import android.content.Context
import android.graphics.Color
import android.view.MotionEvent
import android.view.animation.OvershootInterpolator
import androidx.core.view.isVisible
import miwu.android.R
import miwu.android.databinding.MiotWidgetSwitchBarBinding
import miwu.android.wrapper.base.MiwuWrapper
import miwu.annotation.Wrapper
import miwu.support.MiwuWidget
import miwu.widget.SwitchBar

@Wrapper(SwitchBar::class)
class SwitchBarWrapper(context: Context, widget: MiwuWidget<Boolean>) :
    MiwuWrapper<Boolean>(context, widget) {
    override val view get() = binding.root
    private val binding by viewBinding(MiotWidgetSwitchBarBinding::inflate)
    private var value = false
        set(value) {
            field = value
            val (iconRes, barRes, text, titleColor, subTitleColor) = when (value) {
                true -> SwitchStyle(
                    iconRes = R.drawable.bg_switch_button_on,
                    barRes = R.drawable.bg_switch_bar_on,
                    text = "已开启",
                    titleColor = Color.WHITE,
                    subTitleColor = Color.parseColor("#E0F7F2"),
                )
                false -> SwitchStyle(
                    iconRes = R.drawable.bg_switch_button_off,
                    barRes = R.drawable.bg_switch_bar_off,
                    text = "已关闭",
                    titleColor = Color.parseColor("#D0D0D0"),
                    subTitleColor = Color.parseColor("#888888"),
                )
            }
            binding.apply {
                root.setBackgroundResource(barRes)
                img.setBackgroundResource(iconRes)
                title.text = text
                title.setTextColor(titleColor)
                subTitle.setTextColor(subTitleColor)
            }
        }

    private data class SwitchStyle(
        val iconRes: Int,
        val barRes: Int,
        val text: String,
        val titleColor: Int,
        val subTitleColor: Int,
    )

    override fun onUpdateValue(value: Boolean) {
        this.value = value
    }

    override fun initWrapper() {
        if (deviceType != "light") {
            with(binding.subTitle) {
                text = descriptionTranslation
                isVisible = true
            }
        }
        binding.img.setIcon(icon)
        binding.root.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate().scaleX(0.95f).scaleY(0.95f).setDuration(80).start()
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

    override fun onClick() {
        value = !value
        update(value)
    }
}