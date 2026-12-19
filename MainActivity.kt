package com.aks.smssender

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var tvReportTicker: TextView
    private lateinit var etSingleNumber: EditText
    private lateinit var btnAddNumber: Button
    private lateinit var etNumbersList: EditText
    private lateinit var etMessage: EditText
    private lateinit var etDelay: EditText
    private lateinit var rbSim1: RadioButton
    private lateinit var rbSim2: RadioButton
    private lateinit var btnStart: Button
    private lateinit var btnStop: Button
    private lateinit var btnClear: Button

    private val handler = Handler(Looper.getMainLooper())
    private var isSending = false
    private var numberQueue: MutableList<String> = mutableListOf()
    private var currentIndex = 0
    private var sentCount = 0
    private var currentSimSentCount = 0
    private var activeSimSlot = 0 // 0 = SIM 1, 1 = SIM 2
    private val autoSwitchLimit = 85

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvReportTicker = findViewById(R.id.tvReportTicker)
        etSingleNumber = findViewById(R.id.etSingleNumber)
        btnAddNumber = findViewById(R.id.btnAddNumber)
        etNumbersList = findViewById(R.id.etNumbersList)
        etMessage = findViewById(R.id.etMessage)
        etDelay = findViewById(R.id.etDelay)
        rbSim1 = findViewById(R.id.rbSim1)
        rbSim2 = findViewById(R.id.rbSim2)
        btnStart = findViewById(R.id.btnStart)
        btnStop = findViewById(R.id.btnStop)
        btnClear = findViewById(R.id.btnClear)

        // Start marquee ticker
        tvReportTicker.isSelected = true

        requestPermissionsIfNeeded()

        btnAddNumber.setOnClickListener {
            val num = etSingleNumber.text.toString().trim()
            if (num.isNotEmpty()) {
                val existing = etNumbersList.text.toString().trim()
                etNumbersList.setText(if (existing.isEmpty()) num else "$existing\n$num")
                etSingleNumber.text.clear()
                updateTicker("Number Added: $num")
            }
        }

        btnStart.setOnClickListener {
            if (!isSending) startSending()
        }

        btnStop.setOnClickListener {
            isSending = false
            handler.removeCallbacksAndMessages(null)
            updateTicker("STOPPED | Sent: $sentCount/${numberQueue.size} | Active: SIM ${activeSimSlot + 1}")
        }

        btnClear.setOnClickListener {
            isSending = false
            handler.removeCallbacksAndMessages(null)
            etSingleNumber.text.clear()
            etNumbersList.text.clear()
            etMessage.text.clear()
            numberQueue.clear()
            currentIndex = 0
            sentCount = 0
            currentSimSentCount = 0
            updateTicker("CLEARED | Ready | Auto-Switch at 85 SMS")
        }
    }

    private fun startSending() {
        val rawNumbers = etNumbersList.text.toString()
        val message = etMessage.text.toString().trim()

        if (rawNumbers.isBlank() || message.isEmpty()) {
            Toast.makeText(this, "Numbers aur message dono likhein", Toast.LENGTH_SHORT).show()
            return
        }

        if (!hasPermissions()) {
            requestPermissionsIfNeeded()
            return
        }

        numberQueue = rawNumbers.split("\n", ",", " ", ";")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toMutableList()

        if (numberQueue.isEmpty()) {
            Toast.makeText(this, "Sahi numbers add karein", Toast.LENGTH_SHORT).show()
            return
        }

        activeSimSlot = if (rbSim1.isChecked) 0 else 1
        currentIndex = 0
        sentCount = 0
        currentSimSentCount = 0
        isSending = true

        sendNextSms(message)
    }

    private fun sendNextSms(message: String) {
        if (!isSending || currentIndex >= numberQueue.size) {
            isSending = false
            updateTicker("COMPLETED! Total Sent: $sentCount/${numberQueue.size} | Active: SIM ${activeSimSlot + 1}")
            return
        }

        // Auto-switch SIM after 85 SMS
        if (currentSimSentCount >= autoSwitchLimit) {
            activeSimSlot = if (activeSimSlot == 0) 1 else 0
            currentSimSentCount = 0
            runOnUiThread {
                if (activeSimSlot == 0) rbSim1.isChecked = true else rbSim2.isChecked = true
            }
            updateTicker("AUTO-SWITCHED to SIM ${activeSimSlot + 1} (85 SMS limit reached)")
        }

        val phone = numberQueue[currentIndex]
        val success = sendSmsViaSim(phone, message, activeSimSlot)

        if (success) {
            sentCount++
            currentSimSentCount++
            updateTicker("SENT ($sentCount/${numberQueue.size}) -> $phone | SIM ${activeSimSlot + 1}: $currentSimSentCount/85")
        } else {
            updateTicker("FAILED -> $phone | SIM ${activeSimSlot + 1} check karein")
        }

        currentIndex++
        val delaySec = etDelay.text.toString().toLongOrNull() ?: 3L
        handler.postDelayed({ sendNextSms(message) }, delaySec * 1000L)
    }

    @SuppressLint("MissingPermission")
    private fun sendSmsViaSim(phoneNumber: String, message: String, simSlot: Int): Boolean {
        return try {
            val subscriptionManager = getSystemService(SubscriptionManager::class.java)
            val subInfoList = subscriptionManager?.activeSubscriptionInfoList
            val subInfo = subInfoList?.find { it.simSlotIndex == simSlot }

            val smsManager: SmsManager = if (subInfo != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    getSystemService(SmsManager::class.java).createForSubscriptionId(subInfo.subscriptionId)
                } else {
                    @Suppress("DEPRECATION")
                    SmsManager.getSmsManagerForSubscriptionId(subInfo.subscriptionId)
                }
            } else {
                @Suppress("DEPRECATION")
                SmsManager.getDefault()
            }

            val parts = smsManager.divideMessage(message)
            smsManager.sendMultipartTextMessage(phoneNumber, null, parts, null, null)
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun updateTicker(status: String) {
        tvReportTicker.text = "AKS SMS SENDER  •  $status  •  "
        tvReportTicker.isSelected = true
    }

    private fun hasPermissions(): Boolean {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestPermissionsIfNeeded() {
        val perms = arrayOf(Manifest.permission.SEND_SMS, Manifest.permission.READ_PHONE_STATE)
        if (!hasPermissions()) {
            ActivityCompat.requestPermissions(this, perms, 101)
        }
    }
}
