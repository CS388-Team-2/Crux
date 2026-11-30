package com.climb.companion.ui.session

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager

// Watches the phone's sensors to find climbing attempts
// Barometer is used to track climb starts and ends
// Accelerometer is used to estimate positon and make an x y graph
class AttemptTracker(
    context: Context,
    private val onStatus: (String) -> Unit = {},
    private val onAttempt: (maxHeight: Double, seconds: Int, path: String) -> Unit,
) : SensorEventListener {

    // Numbers to tune on a real phone
    private val startHeight = 0.5   // meters above the ground that count as climbing
    private val groundHeight = 0.3  // lower than this counts as back on the ground
    private val fadeSeconds = 1.5   // sideways speed fades with this time constant so x does not run away
    private val noiseLimit = 0.1    // remove x axis sensor noise
    private val calibrationCount = 10 // pressure readings averaged to learn the ground
    private val smoothCount = 5     // median smoothing, uses the middle of this many readings

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val barometer: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_PRESSURE)
    private val sideways: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)

    val hasBarometer: Boolean = barometer != null

    // What the tracker remembers between readings
    private var running = false
    private var groundPressure = 0f // baseline ground pressure
    private var climbing = false
    private var startMillis = 0L
    private var maxHeight = 0.0
    private var pressureTotal = 0f  // added up while learning the ground
    private var pressureCount = 0
    private val recent = ArrayDeque<Float>() // last few pressure readings, for smoothing
    private var lastStatus = ""

    // The x y path of the current attempt
    private var x = 0.0
    private var speed = 0.0
    private var lastNanos = 0L
    private val points = mutableListOf<String>()

    // Starts listening. The ground level is learned from the first few readings
    // Coming back from another screen keeps the ground level we already have
    fun start() {
        if (running || barometer == null) return
        running = true
        if (groundPressure == 0f) beginCalibration()
        sensorManager.registerListener(this, barometer, SensorManager.SENSOR_DELAY_NORMAL)
        if (sideways != null) {
            sensorManager.registerListener(this, sideways, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    fun stop() {
        running = false
        sensorManager.unregisterListener(this)
    }

    // Re-zero button, learns the ground level again
    fun recalibrate() {
        if (running) beginCalibration()
    }

    private fun beginCalibration() {
        groundPressure = 0f
        climbing = false
        pressureTotal = 0f
        pressureCount = 0
        recent.clear()
        setStatus("Calibrating, hold still")
    }

    // Tells the screen what the tracker is doing
    private fun setStatus(text: String) {
        if (text == lastStatus) return
        lastStatus = text
        onStatus(text)
    }

    // Android calls this every time a sensor has a new reading
    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type == Sensor.TYPE_LINEAR_ACCELERATION) {
            moveSideways(event)
        } else {
            checkHeight(event.values[0])
        }
    }

    // Adds up the sideways acceleration to guess how far we moved left or right
    private fun moveSideways(event: SensorEvent) {
        val seconds = (event.timestamp - lastNanos) / 1_000_000_000.0
        lastNanos = event.timestamp
        if (!climbing || seconds > 0.5) return

        // Ignore tiny readings 
        // The sign is flipped so the path is right when the phone's screen faces the climber
        val accel = if (Math.abs(event.values[0]) < noiseLimit) 0.0 else -event.values[0].toDouble()

        speed = (speed + accel * seconds) * Math.exp(-seconds / fadeSeconds)
        x += speed * seconds
    }

    // Uses a new pressure reading to find where an attempt starts and ends
    private fun checkHeight(raw: Float) {
        // Use the middle of the last few readings so one noisy reading does not matter
        recent.addLast(raw)
        if (recent.size > smoothCount) recent.removeFirst()
        if (recent.size < smoothCount) return
        val reading = recent.sorted()[smoothCount / 2]

        // The average of the first readings is the ground level
        if (groundPressure == 0f) {
            pressureTotal += reading
            pressureCount++
            if (pressureCount < calibrationCount) return
            groundPressure = pressureTotal / pressureCount
            setStatus("Ready")
            return
        }

        // Turn the pressure difference into meters above the ground
        val height = SensorManager.getAltitude(groundPressure, reading).toDouble()

        if (!climbing) {
            // an attempt has started
            if (height > startHeight) {
                climbing = true
                startMillis = System.currentTimeMillis()
                maxHeight = height
                x = 0.0
                speed = 0.0
                points.clear()
                addPoint(height)
                setStatus("Climbing")
            }
            return
        }

        if (height > maxHeight) maxHeight = height
        addPoint(height)

        // finish attempt
        if (height < groundHeight) {
            climbing = false
            val seconds = ((System.currentTimeMillis() - startMillis) / 1000).toInt()
            onAttempt(maxHeight, seconds, points.joinToString(";"))
            setStatus("Ready")
        }
    }

    // Saves "x,height" to points
    private fun addPoint(height: Double) {
        points.add("${Math.round(x * 100) / 100.0},${Math.round(height * 100) / 100.0}")
    }

    // Required by SensorEventListener, not used
    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
