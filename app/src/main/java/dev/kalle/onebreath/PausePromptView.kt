package dev.kalle.onebreath

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ImageSpan
import android.view.*
import android.view.animation.LinearInterpolator
import android.widget.*
import androidx.core.view.ViewCompat
import kotlin.math.*

private val INK = Color.rgb(16, 23, 24)
private val SAGE = Color.rgb(185, 205, 182)
private val QUIET = Color.rgb(144, 162, 164)
private val SEED = Color.rgb(229, 235, 231)
private val OVER_ALLOWANCE = Color.rgb(230, 162, 155)
private val GRASS_QUIET = intArrayOf(Color.rgb(35, 51, 48), Color.rgb(42, 60, 54), Color.rgb(51, 71, 63), Color.rgb(46, 66, 58))
private val GRASS_BUTTON = intArrayOf(Color.rgb(150, 176, 148), Color.rgb(160, 186, 158), Color.rgb(170, 194, 167), Color.rgb(165, 190, 162))

/** Draws the Dense tuft natively, 512-space origin at (ox, oy). */
private fun Canvas.drawGrass(paint: Paint, tones: IntArray, ox: Float, oy: Float, scale: Float, mirror: Boolean, sway: Float = 0f, phase: Float = 0f) {
    denseGrass.forEachIndexed { index, spec ->
        val shape = bladeShape(spec, mirror, sway * sin(phase + index * 1.3f))
        fun path(points: FloatArray) = Path().apply {
            moveTo(ox + points[0] * scale, oy + points[1] * scale)
            for (i in 2 until points.size step 2) lineTo(ox + points[i] * scale, oy + points[i + 1] * scale)
            close()
        }
        val color = tones[spec.tone]
        val dark = Color.rgb((Color.red(color) * .72f).toInt(), (Color.green(color) * .72f).toInt(), (Color.blue(color) * .72f).toInt())
        paint.shader = null; paint.color = color; paint.style = Paint.Style.FILL
        drawPath(path(shape.full), paint)
        paint.shader = LinearGradient(ox + shape.start[0] * scale, oy + shape.start[1] * scale, ox + shape.end[0] * scale, oy + shape.end[1] * scale,
            intArrayOf(dark and 0x00FFFFFF, dark and 0x00FFFFFF, dark), floatArrayOf(0f, .25f, .8f), Shader.TileMode.CLAMP)
        drawPath(path(shape.half), paint)
        paint.shader = null
    }
}

/** Native view keeps the overlay independent of any Activity/Compose lifecycle. */
class PausePromptView(base: Context, private val pkg: String, private val onNotNow: () -> Unit, private val onOpen: () -> Unit,
    private val blockAll: Boolean = false) : LinearLayout(base.interfaceContext()) {
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private val grassPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val openAction = TextView(context)
    private val today = TextView(context)
    private val exceeded = TextView(context)
    private var shownUsage: AppDailyUsage? = null
    private var shownMinutes: Int? = null
    private var shownRepeatTime: String? = null
    private var shownStreakDays = 0
    private var opening = false
    private var task: TaskUnlockSession? = null
    init {
        orientation = VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
        setBackgroundColor(INK)
        setWillNotDraw(false)
        setPadding(dp(28), dp(36), dp(28), dp(30))
        isFocusableInTouchMode = true
        setOnKeyListener { _, code, event ->
            if (code == KeyEvent.KEYCODE_BACK) { if (event.action == KeyEvent.ACTION_UP) onNotNow(); true } else false
        }
        addView(Space(context), LayoutParams(1, 0, 0.55f))
        addView(DandelionView(context), LayoutParams(LayoutParams.MATCH_PARENT, 0, 1.8f))
        addView(Space(context), LayoutParams(1, 0, 0.6f))
        val info = runCatching { context.packageManager.getApplicationInfo(pkg, 0) }.getOrNull()
        if (blockAll) {
            addView(TextView(context).apply {
                setText(R.string.block_all_message); textSize = 22f; setTextColor(SEED); gravity = Gravity.CENTER
            }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            addView(today.apply {
                textSize = 26f; gravity = Gravity.CENTER; setTextColor(QUIET)
                setPadding(0, dp(12), 0, dp(20))
            }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        } else if (info != null) {
            addView(ImageView(context).apply {
                setImageDrawable(info.loadIcon(context.packageManager)); contentDescription = null
            }, LayoutParams(dp(44), dp(44)))
            addView(TextView(context).apply {
                text = info.loadLabel(context.packageManager); textSize = 15f
                setTextColor(QUIET); gravity = Gravity.CENTER
                minHeight = dp(40)
            }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        addView(NotNowButton(context, onNotNow, if (blockAll) resources.getString(R.string.block_all_keep) else uiText("Not now", "Inte nu")),
            LayoutParams(LayoutParams.MATCH_PARENT, dp(76)).apply { topMargin = dp(6) })
        addView(openAction.apply {
            setText(if (blockAll) R.string.block_all_remove else R.string.pause_open_app)
            textSize = 15f; gravity = Gravity.CENTER; setTextColor(SAGE)
            minHeight = dp(52)
            isClickable = true; isFocusable = true; contentDescription = text
            setOnClickListener {
                if (!blockAll && context.breathStore.taskUnlock.value[pkg] == true) showTask() else finishOpen()
            }
            accessibilityDelegate = ButtonRole
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        if (!blockAll) addView(today.apply {
            textSize = 14f; gravity = Gravity.CENTER; setTextColor(QUIET)
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        if (!blockAll) addView(exceeded.apply {
            setText(R.string.pause_maximum_reached); textSize = 13f; gravity = Gravity.CENTER; setTextColor(OVER_ALLOWANCE)
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        addView(Space(context), LayoutParams(1, dp(80)))
        if (!blockAll) updateUsage(context.breathStore.usage(pkg))
    }
    private fun finishOpen() {
        if (opening) return
        opening = true
        onOpen()
    }
    private fun showTask() {
        if (task != null || opening) return
        val session = TaskUnlockSession().also { task = it }
        removeAllViews()
        // No IME: the local number pad keeps the pending app and overlay lifecycle unchanged.
        val scroll = ScrollView(context).apply { isFillViewport = true }
        val body = LinearLayout(context).apply { orientation = VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        scroll.addView(body, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        fun readout(size: Float, color: Int) = TextView(context).apply {
            textSize = size; setTextColor(color); gravity = Gravity.CENTER
        }
        body.addView(Space(context), LayoutParams(1, 0, 1f))
        val progress = readout(16f, QUIET).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        body.addView(progress, LayoutParams(LayoutParams.MATCH_PARENT, dp(48)))
        val question = readout(36f, SEED).apply {
            contentDescription = uiText("Question", "Fråga")
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        body.addView(question, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })
        val answer = readout(30f, SAGE).apply {
            minHeight = dp(64)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        body.addView(answer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        var input = ""
        fun updateAnswer() {
            answer.text = input.ifEmpty { "—" }
            answer.contentDescription = (if (AppLanguage.swedish) "Svar: ${input.ifEmpty { "tomt" }}" else "Answer: ${input.ifEmpty { "blank" }}")
        }
        fun refresh(wrong: Boolean = false) {
            progress.text = resources.getString(if (wrong) R.string.task_progress_retry else R.string.task_progress, session.consecutive, TaskUnlockSession.REQUIRED)
            progress.contentDescription = (if (AppLanguage.swedish) "${session.consecutive} av ${TaskUnlockSession.REQUIRED} rätt i rad" else "${session.consecutive} of ${TaskUnlockSession.REQUIRED} correct in a row") + if (wrong) uiText(", Try again", ", försök igen") else ""
            progress.setTextColor(if (wrong) OVER_ALLOWANCE else QUIET)
            question.text = resources.getString(R.string.task_question, session.question.prompt)
            question.contentDescription = (if (AppLanguage.swedish) "Fråga: ${session.question.left} " else "Question: ${session.question.left} ") +
                (if (session.question.operation == ArithmeticOperation.MULTIPLY) uiText("multiplied by", "gånger") else uiText("divided by", "delat med")) + " ${session.question.right}"
            updateAnswer()
        }
        fun key(label: String, description: String = label, action: () -> Unit) = TextView(context).apply {
            val icon = when (label) { "⌫" -> R.drawable.ic_backspace; "✓" -> R.drawable.ic_submit; else -> null }
            text = if (icon == null) label else ""
            if (icon != null) { foreground = context.getDrawable(icon); foregroundGravity = Gravity.CENTER }
            textSize = 24f; gravity = Gravity.CENTER; setTextColor(SAGE)
            contentDescription = description; isClickable = true; isFocusable = true
            background = RippleDrawable(ColorStateList.valueOf(Color.argb(35, 185, 205, 182)),
                GradientDrawable().apply { setColor(Color.rgb(25, 34, 36)); cornerRadius = dp(18).toFloat(); setStroke(dp(1), Color.rgb(42, 55, 56)) }, null)
            accessibilityDelegate = ButtonRole
            setOnClickListener { action() }
        }
        val keys = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("⌫", "0", "✓"))
        keys.forEach { labels ->
            val row = LinearLayout(context).apply { orientation = HORIZONTAL }
            labels.forEach { label ->
                val description = when (label) { "⌫" -> uiText("Delete digit", "Radera siffra"); "✓" -> uiText("Submit answer", "Skicka svar"); else -> label }
                row.addView(key(label, description) {
                    when (label) {
                        "⌫" -> { input = input.dropLast(1); updateAnswer() }
                        "✓" -> if (input.isNotEmpty() && !opening) {
                            val correct = session.submit(input.toInt())
                            input = ""
                            if (session.complete) finishOpen() else refresh(wrong = !correct)
                        }
                        else -> if (input.length < 3 && !opening) {
                            input = if (input == "0") label else input + label
                            updateAnswer()
                        }
                    }
                }, LayoutParams(0, dp(56), 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
            }
            body.addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        body.addView(NotNowButton(context, onNotNow), LayoutParams(LayoutParams.MATCH_PARENT, dp(76)).apply { topMargin = dp(20) })
        body.addView(Space(context), LayoutParams(1, 0, 1f))
        refresh()
    }
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP) onNotNow()
            return true
        }
        return super.dispatchKeyEvent(event)
    }
    fun updateUsage(usage: AppDailyUsage, repeatMinutes: Int? = null, repeatRemainingMs: Long = 0L, streakDays: Int = 0) {
        if (blockAll) return
        val time = repeatMinutes?.let { repeatWindowTime(repeatRemainingMs) }
        if (time != shownRepeatTime || streakDays != shownStreakDays) {
            shownRepeatTime = time
            shownStreakDays = streakDays
            val openLabel = resources.getString(R.string.pause_open_app)
            val warning = if (streakDays > 0) resources.getString(R.string.pause_break_streak, streakDays) else null
            val label = if (warning == null) openLabel else "$openLabel\n$warning"
            openAction.contentDescription = if (warning == null) openLabel else "$openLabel, $warning"
            openAction.text = if (time == null) label else {
                SpannableString("\uFFFC $time  –  $label").apply {
                    context.getDrawable(R.drawable.ic_unlock)?.mutate()?.let { icon ->
                        icon.setTint(OVER_ALLOWANCE); icon.setBounds(0, 0, dp(18), dp(18))
                        setSpan(ImageSpan(icon, ImageSpan.ALIGN_BOTTOM), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                }
            }
            val seconds = (repeatRemainingMs.coerceAtLeast(0) + 999) / 1_000
            val ignoreState = if (time == null) null else {
                val minutes = (seconds / 60).toInt()
                val remainder = (seconds % 60).toInt()
                resources.getString(R.string.repeat_ignore_remaining,
                    resources.getQuantityString(R.plurals.repeat_ignore_minutes, minutes, minutes),
                    resources.getQuantityString(R.plurals.repeat_ignore_seconds, remainder, remainder))
            }
            ViewCompat.setStateDescription(openAction, ignoreState)
        }
        if (shownUsage == usage && shownMinutes == repeatMinutes) return
        shownUsage = usage
        shownMinutes = repeatMinutes
        today.text = if (repeatMinutes != null) (if (AppLanguage.swedish) "${repeatMinutes} min: ${usage.counter}" else "${repeatMinutes}min: ${usage.counter}")
            else resources.getString(R.string.pause_today_count, usage.opens, usage.allowed)
        val maximum = if (repeatMinutes != null) usage.exceeded else usage.reached
        openAction.setTextColor(if (maximum) OVER_ALLOWANCE else SAGE)
        exceeded.visibility = if (maximum) View.VISIBLE else View.GONE
    }
    fun updateBlockAll(remainingMs: Long) {
        if (blockAll) today.text = blockAllTime(remainingMs)
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        // A quiet band of grass along the bottom edge, behind the system bar.
        val h = dp(118).toFloat(); val scale = h / 370f; val step = 400f * scale
        var x = -70f * scale; var k = 0
        while (x < width) {
            canvas.drawGrass(grassPaint, GRASS_QUIET, x, height - 540f * scale + 8f * scale, scale, k % 2 == 1)
            x += step; k++
        }
    }
}

private object ButtonRole : View.AccessibilityDelegate() {
    override fun onInitializeAccessibilityNodeInfo(host: View, node: android.view.accessibility.AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(host, node); node.className = "android.widget.Button"
    }
}

/** The main answer: a full-width sage pill with tufts of grass growing in from both ends. */
private class NotNowButton(context: Context, onClick: () -> Unit, private val label: String = uiText("Not now", "Inte nu")) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = INK; textAlign = Paint.Align.CENTER; textSize = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 20f, resources.displayMetrics)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val clip = Path()
    init {
        isClickable = true; isFocusable = true; contentDescription = label
        setOnClickListener { onClick() }
        accessibilityDelegate = ButtonRole
    }
    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val r = h / 2
        paint.shader = null; paint.color = if (isPressed) Color.rgb(201, 218, 198) else SAGE
        canvas.drawRoundRect(0f, 0f, w, h, r, r, paint)
        clip.reset(); clip.addRoundRect(0f, 0f, w, h, r, r, Path.Direction.CW)
        canvas.save(); canvas.clipPath(clip)
        val scale = h * .62f / 370f
        canvas.drawGrass(paint, GRASS_BUTTON, -40f * scale, h - 540f * scale + 4f * scale, scale, false)
        canvas.drawGrass(paint, GRASS_BUTTON, w - 472f * scale, h - 540f * scale + 4f * scale, scale, true)
        canvas.restore()
        val available = w - 2 * 28 * resources.displayMetrics.density
        val original = text.textSize
        if (text.measureText(label) > available) text.textSize *= available / text.measureText(label)
        canvas.drawText(label, w / 2, h / 2 - (text.descent() + text.ascent()) / 2, text)
        text.textSize = original
    }
    override fun drawableStateChanged() { super.drawableStateChanged(); invalidate() }
}

/** A breathing dandelion head with a gap where seeds have left; three seeds keep drifting away. */
private class DandelionView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private var phase = 0f
    private val animation = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 12_000; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
        addUpdateListener { phase = it.animatedValue as Float; invalidate() }
    }
    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); animation.start() }
    override fun onDetachedFromWindow() { animation.cancel(); super.onDetachedFromWindow() }
    private val crown = Path()
    /** The same upright seed as [SeedShape], turned about its body. */
    private fun seed(canvas: Canvas, bx: Float, by: Float, angle: Float, length: Float, fan: Float, stroke: Float, alpha: Int) {
        canvas.save()
        canvas.translate(bx, by); canvas.rotate(angle)
        paint.style = Paint.Style.STROKE; paint.strokeWidth = stroke; paint.color = SEED; paint.alpha = alpha
        canvas.drawLine(0f, 0f, 0f, -length, paint)
        crown.rewind()
        for (k in -3..3) {
            val a = Math.toRadians(k * 20.0); val l = fan * (1f - .015f * k * k)
            val across = l * sin(a).toFloat(); val up = l * cos(a).toFloat()
            crown.moveTo(0f, -length)
            crown.quadTo(across * .3f, -length - up * .62f - l * .08f, across, -length - up)
        }
        paint.strokeWidth = stroke * .75f
        canvas.drawPath(crown, paint)
        paint.style = Paint.Style.FILL; paint.color = Color.rgb(176, 122, 78); paint.alpha = alpha
        canvas.drawCircle(0f, 0f, stroke * 1.3f, paint)
        canvas.restore()
    }
    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f; val cy = height / 2f
        val breath = 1f + .035f * sin(phase * 6f * PI.toFloat())   // a 4 s breath, three per loop
        val r = min(width, height) * .34f * breath
        val stroke = resources.displayMetrics.density * 1.4f
        var angle = 0f
        while (angle < 360f) {
            if (angle !in 25f..95f) seed(canvas, cx + cos(Math.toRadians(angle - 90.0)).toFloat() * r * .16f,
                cy + sin(Math.toRadians(angle - 90.0)).toFloat() * r * .16f, angle, r * .68f, r * .16f, stroke, 225)
            angle += 10f
        }
        paint.style = Paint.Style.FILL; paint.color = Color.rgb(207, 198, 168); paint.alpha = 255
        canvas.drawCircle(cx, cy, r * .13f, paint)
        for (k in 0 until 3) {
            val p = (phase * 2f + k / 3f) % 1f
            val dist = r * (.9f + p * 1.1f)
            val dir = Math.toRadians(60.0 - 90.0)
            val wave = sin(p * 2f * PI.toFloat()) * r * .12f
            val x = cx + cos(dir).toFloat() * dist - sin(dir).toFloat() * wave
            val y = cy + sin(dir).toFloat() * dist + cos(dir).toFloat() * wave
            seed(canvas, x, y, 40f + p * 15f, r * .5f, r * .14f, stroke, (255 * sin(p * PI.toFloat())).toInt().coerceIn(0, 255))
        }
    }
}
