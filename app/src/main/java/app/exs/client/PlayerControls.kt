package app.exs.client

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import org.json.JSONObject

/** Fullscreen WebChromeClient surfaces are outside the Compose hierarchy. */
internal class PlayerControls(
    private val activity: Activity,
    private val tv: Boolean,
    private val surface: () -> View,
    private val send: (JSONObject) -> Unit,
) {
    private var dialog: AlertDialog? = null
    private var generation = 0
    private var waiting = false
    private var choosing = false
    private var season = false
    private var cursor: Cursor? = null

    private fun toast(text: String) = Toast.makeText(activity, text, Toast.LENGTH_SHORT).show()

    fun close() {
        generation++
        waiting = false
        dialog?.dismiss()
        dialog = null
        cursor?.let { (it.parent as? ViewGroup)?.removeView(it) }
        cursor = null
    }

    private fun show(builder: AlertDialog.Builder) {
        dialog?.dismiss()
        dialog = builder.show()
    }

    fun open() {
        close()
        choosing = false
        request(JSONObject().put("op", "list"))
    }

    private fun request(payload: JSONObject) {
        val id = generation
        waiting = true
        send(payload.put("id", id))
        activity.window.decorView.postDelayed({
            if (id == generation && waiting) {
                waiting = false
                if (choosing) toast("Нет ответа плеера. Проверьте выбор.") else unavailable()
            }
        }, 2200)
    }

    private fun unavailable() {
        val builder = AlertDialog.Builder(activity).setTitle("Меню плеера")
            .setMessage(if (tv) "Плеер ещё загружается или не передал списки. Откройте его кнопки указателем."
                else "Списки пока недоступны. Можно нажать на кнопки самого плеера.")
            .setPositiveButton("Повторить") { _, _ -> open() }.setNegativeButton("Закрыть", null)
        if (tv) builder.setNeutralButton("Указатель") { _, _ -> pointer() }
        show(builder)
    }

    fun receive(event: JSONObject) {
        if (!waiting || event.optInt("id", -1) != generation) return
        waiting = false
        if (choosing) {
            if (!event.optBoolean("applied")) {
                toast("Список изменился. Откройте меню снова.")
            } else if (season) {
                val id = generation
                activity.window.decorView.postDelayed({ if (id == generation) open() }, 750)
            }
            return
        }
        val raw = event.optJSONArray("groups") ?: return unavailable()
        val groups = (0 until minOf(raw.length(), 12)).mapNotNull { index ->
            val g = raw.optJSONObject(index) ?: return@mapNotNull null
            val labels = g.optJSONArray("labels") ?: return@mapNotNull null
            if (labels.length() !in 1..500) return@mapNotNull null
            val name = g.optString("name")
            if (name !in setOf("Сезон", "Серия", "Озвучка", "Качество", "Субтитры")) return@mapNotNull null
            Group(index, name, Array(labels.length()) { labels.optString(it).take(100) }, g.optInt("current", -1))
        }
        if (groups.isEmpty()) return unavailable()
        fun list() {
            val names = groups.map { g ->
                g.name + (g.labels.getOrNull(g.current)?.let { "   ·   $it" } ?: "")
            }
            val builder = AlertDialog.Builder(activity).setTitle("Меню плеера")
                .setItems(names.toTypedArray()) { _, which ->
                    val group = groups[which]
                    val options = AlertDialog.Builder(activity).setTitle(group.name)
                        .setSingleChoiceItems(group.labels, group.current) { d, item ->
                            d.dismiss()
                            choosing = true
                            season = group.name == "Сезон"
                            request(JSONObject().put("op", "choose").put("group", group.index).put("item", item))
                        }.setNegativeButton("Назад") { _, _ -> list() }
                        .setOnCancelListener { list() }
                    show(options)
                    dialog?.listView?.apply {
                        requestFocus()
                        setSelection(group.current.coerceIn(0, group.labels.lastIndex))
                    }
                }.setNegativeButton("Закрыть", null)
            if (tv) builder.setNeutralButton("Указатель") { _, _ -> pointer() }
            show(builder)
        }
        list()
    }

    private data class Group(val index: Int, val name: String, val labels: Array<String>, val current: Int)

    fun pointer() {
        close()
        val root = activity.window.decorView as ViewGroup
        cursor = Cursor(activity).also { root.addView(it, -1, -1) }
        toast("Стрелки — перемещение · OK — нажать · Назад — убрать указатель")
    }

    fun handle(event: KeyEvent): Boolean {
        val dot = cursor ?: return false
        val code = event.keyCode
        if (code == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP) close()
            return true
        }
        if (code !in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_CENTER && code != KeyEvent.KEYCODE_ENTER) return false
        if (event.action != KeyEvent.ACTION_DOWN || dot.width == 0) return true
        val step = dot.resources.displayMetrics.density * when {
            event.repeatCount > 10 -> 28f
            event.repeatCount > 3 -> 14f
            else -> 5f
        }
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> dot.cy -= step
            KeyEvent.KEYCODE_DPAD_DOWN -> dot.cy += step
            KeyEvent.KEYCODE_DPAD_LEFT -> dot.cx -= step
            KeyEvent.KEYCODE_DPAD_RIGHT -> dot.cx += step
            else -> if (event.repeatCount == 0) {
                val target = surface()
                val origin = IntArray(2)
                val offset = IntArray(2)
                dot.getLocationOnScreen(origin)
                target.getLocationOnScreen(offset)
                val time = SystemClock.uptimeMillis()
                for (action in intArrayOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                    val touch = MotionEvent.obtain(time, time + action * 50L, action,
                        dot.cx + origin[0] - offset[0], dot.cy + origin[1] - offset[1], 0)
                    try { target.dispatchTouchEvent(touch) } finally { touch.recycle() }
                }
            }
        }
        dot.cx = dot.cx.coerceIn(0f, dot.width - 1f)
        dot.cy = dot.cy.coerceIn(0f, dot.height - 1f)
        dot.invalidate()
        return true
    }

    private class Cursor(activity: Activity) : View(activity) {
        var cx = 0f
        var cy = 0f
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            cx = w * .12f
            cy = h * .09f
        }
        override fun onDraw(canvas: Canvas) {
            val size = resources.displayMetrics.density
            paint.color = Color.BLACK
            canvas.drawCircle(cx, cy, 9f * size, paint)
            paint.color = Color.rgb(100, 241, 204)
            canvas.drawCircle(cx, cy, 7f * size, paint)
            paint.color = Color.BLACK
            canvas.drawCircle(cx, cy, 2f * size, paint)
        }
    }
}
