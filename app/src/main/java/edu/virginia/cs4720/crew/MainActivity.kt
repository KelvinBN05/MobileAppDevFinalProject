package edu.virginia.cs4720.crew

import android.Manifest
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import edu.virginia.cs4720.crew.ui.CrewApp
import edu.virginia.cs4720.crew.ui.FirebaseSetupScreen
import edu.virginia.cs4720.crew.ui.theme.CrewTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity(), SensorEventListener {

    private val firebaseReady: Boolean get() = (application as CrewApplication).firebaseReady
    private val appViewModel: AppViewModel by viewModels { AppViewModel.Factory }

    private var sensorManager: SensorManager? = null
    private var stepCounter: Sensor? = null
    private var stepListenerRegistered = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (firebaseReady) {
            sensorManager = getSystemService(SensorManager::class.java)
            stepCounter = sensorManager?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
            appViewModel.setStepSensorAvailable(stepCounter != null)

            // Only listen while RESUMED; re-evaluate when the user opts in/out or grants permission.
            lifecycleScope.launch {
                repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    appViewModel.stepCountingActive.collect { updateStepListener(it) }
                }
            }
        }

        setContent {
            CrewTheme {
                if (firebaseReady) CrewApp(appViewModel) else FirebaseSetupScreen()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (firebaseReady) appViewModel.onResume(hasActivityRecognitionPermission())
    }

    override fun onPause() {
        super.onPause()
        updateStepListener(false)
        if (firebaseReady) appViewModel.onPause()
    }

    private fun updateStepListener(active: Boolean) {
        val manager = sensorManager ?: return
        val sensor = stepCounter ?: return
        if (active && !stepListenerRegistered) {
            manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL)
            stepListenerRegistered = true
        } else if (!active && stepListenerRegistered) {
            manager.unregisterListener(this)
            stepListenerRegistered = false
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type == Sensor.TYPE_STEP_COUNTER) {
            appViewModel.onStepCounterChanged(event.values[0].toLong())
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun hasActivityRecognitionPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACTIVITY_RECOGNITION) ==
            PackageManager.PERMISSION_GRANTED
}
