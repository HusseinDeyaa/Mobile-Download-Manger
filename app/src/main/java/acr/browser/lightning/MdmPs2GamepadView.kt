package acr.browser.lightning.mdm

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.util.TypedValue
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.hypot
import kotlin.math.min

@SuppressLint("ViewConstructor")
class MdmPs2GamepadView(
    context: Context,
    private val activeWebViewProvider: () -> WebView?,
    private val onCloseClicked: () -> Unit,
) : FrameLayout(context) {

    private var topBarOffsetDp = 96f
    private val pressedButtons = BooleanArray(17)
    private val axes = FloatArray(4) // 0:LX, 1:LY, 2:RX, 3:RY

    private val btnL2: Ps2PadButton
    private val btnL1: Ps2PadButton
    private val btnL3: Ps2PadButton
    private val btnSelect: Ps2PadButton
    private val btnStart: Ps2PadButton
    private val btnR2: Ps2PadButton
    private val btnR1: Ps2PadButton
    private val btnR3: Ps2PadButton

    private val dpadUp: Ps2PadButton
    private val dpadDown: Ps2PadButton
    private val dpadLeft: Ps2PadButton
    private val dpadRight: Ps2PadButton

    private val btnTri: Ps2PadButton
    private val btnCir: Ps2PadButton
    private val btnCross: Ps2PadButton
    private val btnSq: Ps2PadButton

    private val leftStick: Ps2AnalogStick
    private val rightStick: Ps2AnalogStick
    private val closeBtn: TextView

    private val activeStickDirs = HashMap<String, Boolean>()

    init {
        layoutDirection = LAYOUT_DIRECTION_LTR
        setBackgroundColor(Color.TRANSPARENT)

        btnL2 = makeBtn(6, "L2", Ps2Shape.RECT_TALL, KeyEvent.KEYCODE_1, "1", "Digit1")
        btnL1 = makeBtn(4, "L1", Ps2Shape.RECT_WIDE, KeyEvent.KEYCODE_Q, "q", "KeyQ")
        btnL3 = makeBtn(10, "L3", Ps2Shape.CIRCLE_SMALL, KeyEvent.KEYCODE_F, "f", "KeyF")

        btnSelect = makeBtn(8, "SELECT", Ps2Shape.SELECT_RECT, KeyEvent.KEYCODE_SHIFT_RIGHT, "Shift", "ShiftRight")
        btnStart = makeBtn(9, "START", Ps2Shape.START_TRI, KeyEvent.KEYCODE_ENTER, "Enter", "Enter")

        btnR2 = makeBtn(7, "R2", Ps2Shape.RECT_TALL, KeyEvent.KEYCODE_2, "2", "Digit2")
        btnR1 = makeBtn(5, "R1", Ps2Shape.RECT_WIDE, KeyEvent.KEYCODE_E, "e", "KeyE")
        btnR3 = makeBtn(11, "R3", Ps2Shape.CIRCLE_SMALL, KeyEvent.KEYCODE_G, "g", "KeyG")

        dpadUp = makeBtn(12, "", Ps2Shape.DPAD_UP, KeyEvent.KEYCODE_DPAD_UP, "ArrowUp", "ArrowUp")
        dpadDown = makeBtn(13, "", Ps2Shape.DPAD_DOWN, KeyEvent.KEYCODE_DPAD_DOWN, "ArrowDown", "ArrowDown")
        dpadLeft = makeBtn(14, "", Ps2Shape.DPAD_LEFT, KeyEvent.KEYCODE_DPAD_LEFT, "ArrowLeft", "ArrowLeft")
        dpadRight = makeBtn(15, "", Ps2Shape.DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_RIGHT, "ArrowRight", "ArrowRight")

        btnTri = makeBtn(3, "", Ps2Shape.PS_TRIANGLE, KeyEvent.KEYCODE_C, "c", "KeyC", Color.parseColor("#2DD4BF"))
        btnCir = makeBtn(1, "", Ps2Shape.PS_CIRCLE, KeyEvent.KEYCODE_Z, "z", "KeyZ", Color.parseColor("#F87171"))
        btnCross = makeBtn(0, "", Ps2Shape.PS_CROSS, KeyEvent.KEYCODE_SPACE, " ", "Space", Color.parseColor("#818CF8"))
        btnSq = makeBtn(2, "", Ps2Shape.PS_SQUARE, KeyEvent.KEYCODE_X, "x", "KeyX", Color.parseColor("#F472B6"))

        leftStick = Ps2AnalogStick(context) { nx, ny ->
            axes[0] = nx
            axes[1] = ny
            updateStickKeyFallback("L_LEFT", nx < -0.45f, KeyEvent.KEYCODE_A, "a", "KeyA")
            updateStickKeyFallback("L_RIGHT", nx > 0.45f, KeyEvent.KEYCODE_D, "d", "KeyD")
            updateStickKeyFallback("L_UP", ny < -0.45f, KeyEvent.KEYCODE_W, "w", "KeyW")
            updateStickKeyFallback("L_DOWN", ny > 0.45f, KeyEvent.KEYCODE_S, "s", "KeyS")
            syncVirtualGamepadToJs()
        }

        rightStick = Ps2AnalogStick(context) { nx, ny ->
            axes[2] = nx
            axes[3] = ny
            updateStickKeyFallback("R_LEFT", nx < -0.45f, KeyEvent.KEYCODE_J, "j", "KeyJ")
            updateStickKeyFallback("R_RIGHT", nx > 0.45f, KeyEvent.KEYCODE_L, "l", "KeyL")
            updateStickKeyFallback("R_UP", ny < -0.45f, KeyEvent.KEYCODE_I, "i", "KeyI")
            updateStickKeyFallback("R_DOWN", ny > 0.45f, KeyEvent.KEYCODE_K, "k", "KeyK")
            syncVirtualGamepadToJs()
        }

        closeBtn = TextView(context).apply {
            text = "✕ إغلاق"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(10), dp(5), dp(10), dp(5))
            isClickable = true
            isFocusable = true
            elevation = dp(12).toFloat()
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.parseColor("#D9DC2626"))
                setStroke(dp(1), Color.WHITE)
            }
            setOnClickListener {
                resetAllInputs()
                onCloseClicked()
            }
        }

        listOf(
            btnL2, btnL1, btnL3, btnSelect, btnStart, btnR2, btnR1, btnR3,
            dpadUp, dpadDown, dpadLeft, dpadRight,
            btnTri, btnCir, btnCross, btnSq,
            leftStick, rightStick, closeBtn
        ).forEach { addView(it) }
    }

    fun setTopBarOffsetDp(offsetDp: Float) {
        if (offsetDp > 10f && topBarOffsetDp != offsetDp) {
            topBarOffsetDp = offsetDp
            if (width > 0 && height > 0) layoutControls(width, height)
        }
    }

    fun installVirtualGamepadShim(wv: WebView?) {
        wv ?: return
        val js = """
            (function(){
                if(window._mdmGpInstalled) return;
                window._mdmGpInstalled = true;
                window._mdmGpState = { axes:[0,0,0,0], btns:new Array(17).fill(false) };
                const origGet = navigator.getGamepads ? navigator.getGamepads.bind(navigator) : null;
                navigator.getGamepads = function(){
                    const list = origGet ? Array.from(origGet()) : [null,null,null,null];
                    const st = window._mdmGpState;
                    if(!st) return list;
                    list[0] = {
                        id: 'PS2 Virtual Controller (MDM)',
                        index: 0,
                        connected: true,
                        mapping: 'standard',
                        timestamp: performance.now(),
                        axes: st.axes.slice(),
                        buttons: st.btns.map(function(p){ return {pressed:!!p, touched:!!p, value:p?1:0}; })
                    };
                    return list;
                };
            })();
        """.trimIndent()
        wv.evaluateJavascript(js, null)
    }

    fun resetAllInputs() {
        for (i in pressedButtons.indices) pressedButtons[i] = false
        for (i in axes.indices) axes[i] = 0f
        activeStickDirs.clear()
        syncVirtualGamepadToJs()
    }

    private fun makeBtn(
        gpIndex: Int,
        label: String,
        shape: Ps2Shape,
        keyCode: Int,
        jsKey: String,
        jsCode: String,
        accentColor: Int = Color.parseColor("#CBD5E1"),
    ): Ps2PadButton {
        return Ps2PadButton(context, label, shape, accentColor) { isDown ->
            pressedButtons[gpIndex] = isDown
            dispatchKey(keyCode, jsKey, jsCode, isDown)
            syncVirtualGamepadToJs()
        }
    }

    private fun updateStickKeyFallback(tag: String, active: Boolean, keyCode: Int, jsKey: String, jsCode: String) {
        val prev = activeStickDirs[tag] == true
        if (active != prev) {
            activeStickDirs[tag] = active
            dispatchKey(keyCode, jsKey, jsCode, active)
        }
    }

    private fun dispatchKey(keyCode: Int, jsKey: String, jsCode: String, isDown: Boolean) {
        val wv = activeWebViewProvider() ?: return
        val action = if (isDown) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP
        runCatching { wv.dispatchKeyEvent(KeyEvent(action, keyCode)) }
        val evType = if (isDown) "keydown" else "keyup"
        val safeKey = if (jsKey == "'") "\\'" else jsKey
        val js = "(function(){var t=document.activeElement||document.body||document;var e=new KeyboardEvent('$evType',{key:'$safeKey',code:'$jsCode',keyCode:$keyCode,which:$keyCode,bubbles:true,cancelable:true});t.dispatchEvent(e);document.dispatchEvent(e);window.dispatchEvent(e);})();"
        wv.evaluateJavascript(js, null)
    }

    private fun syncVirtualGamepadToJs() {
        val wv = activeWebViewProvider() ?: return
        installVirtualGamepadShim(wv)
        val btnStr = pressedButtons.joinToString(",") { if (it) "true" else "false" }
        val axStr = axes.joinToString(",") { it.toString() }
        val js = "if(window._mdmGpState){window._mdmGpState.axes=[$axStr];window._mdmGpState.btns=[$btnStr];}"
        wv.evaluateJavascript(js, null)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) layoutControls(w, height)
    }

    private fun place(v: View, x: Int, y: Int, w: Int, h: Int) {
        v.layoutParams = LayoutParams(w, h).apply {
            leftMargin = x
            topMargin = y
        }
    }

    private fun layoutControls(w: Int, h: Int) {
        val isLand = w > h
        val topSafe = dp(if (isLand) 54 else (topBarOffsetDp.toInt() + 10))
        val botSafe = dp(60)
        val unit = min(w, h)

        val shoulderW = (unit * (if (isLand) 0.115f else 0.13f)).toInt().coerceIn(dp(38), dp(64))
        val shoulderH = (shoulderW * 0.62f).toInt()
        val l3Size = (shoulderW * 0.72f).toInt()
        val pad = dp(12)

        place(btnL2, pad, topSafe, shoulderW, (shoulderW * 0.8f).toInt())
        place(btnL1, pad, topSafe + (shoulderW * 0.85f).toInt(), shoulderW, shoulderH)
        place(btnL3, pad + shoulderW + dp(8), topSafe + dp(14), l3Size, l3Size)

        place(btnR2, w - pad - shoulderW, topSafe, shoulderW, (shoulderW * 0.8f).toInt())
        place(btnR1, w - pad - shoulderW, topSafe + (shoulderW * 0.85f).toInt(), shoulderW, shoulderH)
        place(btnR3, w - pad - shoulderW - dp(8) - l3Size, topSafe + dp(14), l3Size, l3Size)

        val selW = (shoulderW * 0.9f).toInt()
        val selH = (selW * 0.6f).toInt()
        val midX = w / 2
        place(btnSelect, midX - selW - dp(8), topSafe + dp(4), selW, selH)
        place(btnStart, midX + dp(8), topSafe + dp(4), selW, selH)

        val cw = dp(74)
        val ch = dp(26)
        place(closeBtn, midX - cw / 2, topSafe + selH + dp(12), cw, ch)

        val dpadCell = (unit * (if (isLand) 0.115f else 0.11f)).toInt().coerceIn(dp(34), dp(54))
        val faceSize = (unit * (if (isLand) 0.13f else 0.125f)).toInt().coerceIn(dp(38), dp(60))
        val stickSize = (unit * (if (isLand) 0.24f else 0.23f)).toInt().coerceIn(dp(74), dp(124))

        if (isLand) {
            val dpadCX = pad + (dpadCell * 1.55f).toInt()
            val dpadCY = h - botSafe - (dpadCell * 2.1f).toInt()
            layoutDpad(dpadCX, dpadCY, dpadCell)

            val faceCX = w - pad - (faceSize * 1.55f).toInt()
            val faceCY = h - botSafe - (faceSize * 1.9f).toInt()
            layoutFaceButtons(faceCX, faceCY, faceSize)

            val stickY = h - botSafe - stickSize
            place(leftStick, (w * 0.22f).toInt(), stickY, stickSize, stickSize)
            place(rightStick, (w * 0.78f).toInt() - stickSize, stickY, stickSize, stickSize)
        } else {
            val stickY = h - botSafe - stickSize
            place(leftStick, (w * 0.14f).toInt(), stickY, stickSize, stickSize)
            place(rightStick, (w * 0.86f).toInt() - stickSize, stickY, stickSize, stickSize)

            val dpadCY = stickY - (dpadCell * 1.75f).toInt()
            layoutDpad(pad + (dpadCell * 1.45f).toInt(), dpadCY, dpadCell)

            val faceCY = stickY - (faceSize * 1.65f).toInt()
            layoutFaceButtons(w - pad - (faceSize * 1.45f).toInt(), faceCY, faceSize)
        }
        requestLayout()
    }

    private fun layoutDpad(cx: Int, cy: Int, cell: Int) {
        val gap = (cell * 0.88f).toInt()
        place(dpadUp, cx - cell / 2, cy - gap - cell / 2, cell, cell)
        place(dpadDown, cx - cell / 2, cy + gap - cell / 2, cell, cell)
        place(dpadLeft, cx - gap - cell / 2, cy - cell / 2, cell, cell)
        place(dpadRight, cx + gap - cell / 2, cy - cell / 2, cell, cell)
    }

    private fun layoutFaceButtons(cx: Int, cy: Int, size: Int) {
        val gap = (size * 0.96f).toInt()
        place(btnTri, cx - size / 2, cy - gap - size / 2, size, size)
        place(btnCross, cx - size / 2, cy + gap - size / 2, size, size)
        place(btnSq, cx - gap - size / 2, cy - size / 2, size, size)
        place(btnCir, cx + gap - size / 2, cy - size / 2, size, size)
    }

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()
}

private enum class Ps2Shape {
    RECT_TALL, RECT_WIDE, CIRCLE_SMALL, SELECT_RECT, START_TRI,
    DPAD_UP, DPAD_DOWN, DPAD_LEFT, DPAD_RIGHT,
    PS_TRIANGLE, PS_CIRCLE, PS_CROSS, PS_SQUARE
}

@SuppressLint("ViewConstructor")
private class Ps2PadButton(
    context: Context,
    private val label: String,
    private val shape: Ps2Shape,
    private val accentColor: Int,
    private val onStateChanged: (Boolean) -> Unit,
) : View(context) {

    private var pressed = false
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CBD5E1")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (!pressed) {
                    pressed = true
                    scaleX = 0.91f
                    scaleY = 0.91f
                    invalidate()
                    onStateChanged(true)
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                if (pressed) {
                    pressed = false
                    scaleX = 1f
                    scaleY = 1f
                    invalidate()
                    onStateChanged(false)
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val cx = w / 2f
        val cy = h / 2f
        val r = min(w, h) / 2f - 3f

        val baseFill = if (pressed) Color.parseColor("#CC475569") else Color.parseColor("#BF1F2429")
        fillPaint.color = baseFill
        strokePaint.color = if (pressed) Color.WHITE else Color.parseColor("#9964748B")
        strokePaint.strokeWidth = 2.5f

        when (shape) {
            Ps2Shape.RECT_TALL, Ps2Shape.RECT_WIDE, Ps2Shape.SELECT_RECT -> {
                val rad = min(w, h) * 0.25f
                canvas.drawRoundRect(2f, 2f, w - 2f, h - 2f, rad, rad, fillPaint)
                canvas.drawRoundRect(2f, 2f, w - 2f, h - 2f, rad, rad, strokePaint)
                if (label.isNotEmpty()) {
                    textPaint.textSize = min(w, h) * (if (label.length > 3) 0.28f else 0.42f)
                    canvas.drawText(label, cx, cy + textPaint.textSize * 0.35f, textPaint)
                }
            }
            Ps2Shape.START_TRI -> {
                val p = Path().apply {
                    moveTo(w * 0.12f, h * 0.1f)
                    lineTo(w * 0.92f, cy)
                    lineTo(w * 0.12f, h * 0.9f)
                    close()
                }
                canvas.drawPath(p, fillPaint)
                canvas.drawPath(p, strokePaint)
            }
            Ps2Shape.CIRCLE_SMALL -> {
                canvas.drawCircle(cx, cy, r, fillPaint)
                canvas.drawCircle(cx, cy, r, strokePaint)
                textPaint.textSize = r * 0.72f
                canvas.drawText(label, cx, cy + textPaint.textSize * 0.35f, textPaint)
            }
            Ps2Shape.DPAD_UP, Ps2Shape.DPAD_DOWN, Ps2Shape.DPAD_LEFT, Ps2Shape.DPAD_RIGHT -> {
                canvas.save()
                val rot = when (shape) {
                    Ps2Shape.DPAD_UP -> 0f
                    Ps2Shape.DPAD_RIGHT -> 90f
                    Ps2Shape.DPAD_DOWN -> 180f
                    else -> 270f
                }
                canvas.rotate(rot, cx, cy)
                val p = Path().apply {
                    moveTo(w * 0.16f, h * 0.12f)
                    lineTo(w * 0.84f, h * 0.12f)
                    lineTo(w * 0.84f, h * 0.62f)
                    lineTo(cx, h * 0.95f)
                    lineTo(w * 0.16f, h * 0.62f)
                    close()
                }
                canvas.drawPath(p, fillPaint)
                canvas.drawPath(p, strokePaint)
                canvas.restore()
            }
            Ps2Shape.PS_TRIANGLE, Ps2Shape.PS_CIRCLE, Ps2Shape.PS_CROSS, Ps2Shape.PS_SQUARE -> {
                fillPaint.color = if (pressed) Color.parseColor("#D9334155") else Color.parseColor("#CC14171A")
                canvas.drawCircle(cx, cy, r, fillPaint)
                canvas.drawCircle(cx, cy, r, strokePaint)

                strokePaint.color = accentColor
                strokePaint.strokeWidth = (r * 0.15f).coerceAtLeast(3f)
                val s = r * 0.46f
                when (shape) {
                    Ps2Shape.PS_TRIANGLE -> {
                        val p = Path().apply {
                            moveTo(cx, cy - s)
                            lineTo(cx + s * 0.95f, cy + s * 0.78f)
                            lineTo(cx - s * 0.95f, cy + s * 0.78f)
                            close()
                        }
                        canvas.drawPath(p, strokePaint)
                    }
                    Ps2Shape.PS_CIRCLE -> {
                        canvas.drawCircle(cx, cy, s * 0.88f, strokePaint)
                    }
                    Ps2Shape.PS_CROSS -> {
                        val d = s * 0.78f
                        canvas.drawLine(cx - d, cy - d, cx + d, cy + d, strokePaint)
                        canvas.drawLine(cx + d, cy - d, cx - d, cy + d, strokePaint)
                    }
                    Ps2Shape.PS_SQUARE -> {
                        val d = s * 0.76f
                        canvas.drawRect(cx - d, cy - d, cx + d, cy + d, strokePaint)
                    }
                    else -> {}
                }
            }
        }
    }
}

@SuppressLint("ViewConstructor")
private class Ps2AnalogStick(
    context: Context,
    private val onMove: (nx: Float, ny: Float) -> Unit,
) : View(context) {

    private var knobX = 0f
    private var knobY = 0f
    private var activePointerId = MotionEvent.INVALID_POINTER_ID

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#B316191D")
    }
    private val ringBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
        color = Color.parseColor("#8064748B")
    }
    private val knobPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val cx = width / 2f
        val cy = height / 2f
        val maxDist = (min(width, height) / 2f) * 0.56f
        if (maxDist <= 1f) return false

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activePointerId = event.getPointerId(0)
                updateKnob(event.x - cx, event.y - cy, maxDist)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val idx = event.findPointerIndex(activePointerId)
                if (idx >= 0) updateKnob(event.getX(idx) - cx, event.getY(idx) - cy, maxDist)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                val pIdx = event.actionIndex
                if (event.getPointerId(pIdx) == activePointerId || event.actionMasked != MotionEvent.ACTION_POINTER_UP) {
                    activePointerId = MotionEvent.INVALID_POINTER_ID
                    knobX = 0f
                    knobY = 0f
                    invalidate()
                    onMove(0f, 0f)
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun updateKnob(dx: Float, dy: Float, maxDist: Float) {
        val dist = hypot(dx, dy)
        val clamped = if (dist > maxDist) maxDist / dist else 1f
        knobX = dx * clamped
        knobY = dy * clamped
        invalidate()
        onMove((knobX / maxDist).coerceIn(-1f, 1f), (knobY / maxDist).coerceIn(-1f, 1f))
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val cx = w / 2f
        val cy = h / 2f
        val outerR = min(w, h) / 2f - 3f
        val knobR = outerR * 0.48f

        canvas.drawCircle(cx, cy, outerR, ringPaint)
        canvas.drawCircle(cx, cy, outerR, ringBorder)

        val kx = cx + knobX
        val ky = cy + knobY
        knobPaint.shader = RadialGradient(
            kx - knobR * 0.2f,
            ky - knobR * 0.2f,
            knobR,
            intArrayOf(Color.parseColor("#D99CA3AF"), Color.parseColor("#D9374151")),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(kx, ky, knobR, knobPaint)
        canvas.drawCircle(kx, ky, knobR, ringBorder)
    }
}