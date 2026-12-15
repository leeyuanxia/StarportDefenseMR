package com.starport.defense.mr.platform

import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import com.pico.spatial.ui.platform.stub.SpatialLaunchActivity
import com.starport.defense.mr.state.SkyDial
import com.starport.defense.mr.state.StarportViewModelHolder

class LaunchActivity : SpatialLaunchActivity() {
    private val dial = SkyDial()

    // Handle only an angle_sensor scroll delivered to this app by Android. Other
    // scroll sources (controller, mouse, touchpad) belong to the spatial UI.
    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.actionMasked != MotionEvent.ACTION_SCROLL ||
            !event.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER) || event.device?.name != "angle_sensor"
        ) return super.dispatchGenericMotionEvent(event)
        var ticks = event.getAxisValue(MotionEvent.AXIS_SCROLL).toDouble()
        for (i in 0 until event.historySize) {
            ticks += event.getHistoricalAxisValue(MotionEvent.AXIS_SCROLL, i)
        }
        if (!ticks.isFinite() || ticks == 0.0) return super.dispatchGenericMotionEvent(event)
        val vm = StarportViewModelHolder.obtain(this)
        val level = dial.advance(vm.ui.value.immersionLevel, ticks)
        if (level != vm.ui.value.immersionLevel) {
            Log.i("StarportSky", "Android rotary -> sky $level")
            vm.setLocalSky(level)
        }
        return true
    }
}
