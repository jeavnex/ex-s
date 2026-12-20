package app.exs.client

import android.app.Activity
import android.view.KeyEvent
import android.view.View
import android.widget.ListView
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class PlayerControlsTest {
    @Test fun listNavigationDoesNotChangeTrackUntilOk() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val sent = mutableListOf<JSONObject>()
        val controls = PlayerControls(activity, true, { activity.window.decorView }) { sent.add(it) }
        controls.open()
        val id = sent.single().getInt("id")
        val response = JSONObject("""{"groups":[{"name":"Озвучка","labels":["A","B","C"],"current":1}]}""")
        controls.receive(response.put("id", id - 1))
        assertNull(ShadowAlertDialog.getLatestAlertDialog())
        controls.receive(response.put("id", id))
        fun items(): ListView = ShadowAlertDialog.getLatestAlertDialog().listView
        items().performItemClick(null, 0, 0)
        val choices = items()
        assertEquals(1, choices.checkedItemPosition)
        choices.setSelection(2)
        assertEquals(1, sent.size)
        choices.performItemClick(null, 2, 2)
        assertEquals(2, sent.size)
        assertEquals("choose", sent.last().getString("op"))
        assertEquals(2, sent.last().getInt("item"))
        assertEquals(id, sent.last().getInt("id"))
        controls.close()
    }

    @Test fun backLeavesPointerBeforePlayback() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val target = View(activity)
        val controls = PlayerControls(activity, true, { target }) {}
        val back = KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK)
        controls.pointer()
        assertTrue(controls.handle(back))
        assertFalse(controls.handle(back))
    }
}
