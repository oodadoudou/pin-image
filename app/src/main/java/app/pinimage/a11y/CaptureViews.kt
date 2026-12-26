package app.pinimage.a11y

import android.content.Context
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.graphics.Color
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import app.pinimage.R
import app.pinimage.ui.kit.IconControl
import app.pinimage.ui.kit.TOUCH_DP
import app.pinimage.ui.kit.asPanel
import app.pinimage.ui.kit.dp

/** What the screenshot button and its menus look like; the service decides where they go and what they do. */
class CaptureAction(@DrawableRes val icon: Int, @StringRes val label: Int, val run: () -> Unit)

fun captureButton(context: Context): View = ImageView(context).apply {
    asPanel()
    setImageResource(R.drawable.ic_capture)
    imageTintList = ColorStateList.valueOf(context.getColor(R.color.accent))
    scaleType = ImageView.ScaleType.CENTER
    contentDescription = context.getString(R.string.capture_button)
}

fun captureMenu(context: Context, actions: List<CaptureAction>): View = LinearLayout(context).apply {
    orientation = LinearLayout.VERTICAL
    asPanel()
    setPadding(dp(6), dp(6), dp(6), dp(6))
    actions.forEach { action ->
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(TOUCH_DP)
            setPadding(dp(10), 0, dp(16), 0)
            background = RippleDrawable(ColorStateList.valueOf(context.getColor(R.color.shade)), null, ColorDrawable(Color.WHITE))
            addView(ImageView(context).apply {
                setImageResource(action.icon)
                imageTintList = ColorStateList.valueOf(context.getColor(R.color.icon))
            })
            addView(TextView(context).apply {
                setText(action.label)
                setTextColor(context.getColor(R.color.text))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setPadding(dp(12), 0, 0, 0)
            })
            setOnClickListener { action.run() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
}

/** What to do with the picture just taken; the first action is the usual one. */
fun captureBar(context: Context, actions: List<CaptureAction>): View = LinearLayout(context).apply {
    asPanel()
    setPadding(dp(6), dp(6), dp(6), dp(6))
    actions.forEachIndexed { index, action -> addView(IconControl(context, action.icon, action.label, filled = index == 0, action = action.run)) }
}
