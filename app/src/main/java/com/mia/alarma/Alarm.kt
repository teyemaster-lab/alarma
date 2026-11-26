package com.mia.alarma

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.*
import android.view.Gravity
import android.view.WindowManager
import android.widget.*
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Sched {
    private fun pi(ctx: Context, id: String, title: String, body: String): PendingIntent {
        val i = Intent(ctx, AlarmReceiver::class.java).putExtra("title", title).putExtra("body", body)
        return PendingIntent.getBroadcast(ctx, id.hashCode(), i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
    fun once(ctx: Context, id: String, t: Long, title: String, body: String) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val show = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE)
        am.setAlarmClock(AlarmManager.AlarmClockInfo(t, show), pi(ctx, id, title, body))
    }
    fun scheduleAll(ctx: Context, json: String) {
        val arr = JSONArray(json)
        val now = System.currentTimeMillis()
        for (k in 0 until arr.length()) {
            val o = arr.getJSONObject(k)
            val t = o.getLong("t")
            if (t > now) once(ctx, o.getString("id"), t, o.getString("title"), o.getString("body"))
        }
    }
    fun sync(ctx: Context, json: String) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val p = ctx.getSharedPreferences("a", 0)
        val old = JSONArray(p.getString("list", "[]"))
        for (k in 0 until old.length()) am.cancel(pi(ctx, old.getJSONObject(k).getString("id"), "", ""))
        p.edit().putString("list", json).apply()
        scheduleAll(ctx, json)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        Sched.scheduleAll(c, c.getSharedPreferences("a", 0).getString("list", "[]") ?: "[]")
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val s = Intent(c, AlarmService::class.java)
            .putExtra("title", i.getStringExtra("title"))
            .putExtra("body", i.getStringExtra("body"))
        c.startForegroundService(s)
    }
}

class AlarmService : Service() {
    private var mp: MediaPlayer? = null
    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        val title = i?.getStringExtra("title") ?: "Alarma"
        val body = i?.getStringExtra("body") ?: ""
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        val ch = NotificationChannel("alarm", "Alarmas", NotificationManager.IMPORTANCE_HIGH)
        ch.setSound(null, null)
        ch.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        nm.createNotificationChannel(ch)
        val ai = Intent(this, AlarmActivity::class.java)
            .putExtra("title", title).putExtra("body", body)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val fs = PendingIntent.getActivity(this, 1, ai,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, "alarm")
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title).setContentText(body)
            .setCategory(Notification.CATEGORY_ALARM)
            .setFullScreenIntent(fs, true).setContentIntent(fs).setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 29)
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        else startForeground(1, n)
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            mp?.release()
            mp = MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                setDataSource(this@AlarmService, uri)
                isLooping = true
                prepare(); start()
            }
        } catch (e: Exception) {}
        try {
            (getSystemService(VIBRATOR_SERVICE) as Vibrator)
                .vibrate(VibrationEffect.createWaveform(longArrayOf(0, 600, 400), 0))
        } catch (e: Exception) {}
        try { startActivity(ai) } catch (e: Exception) {}
        Handler(Looper.getMainLooper()).postDelayed({ stopSelf() }, 5 * 60 * 1000L)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        try { mp?.stop() } catch (e: Exception) {}
        mp?.release(); mp = null
        try { (getSystemService(VIBRATOR_SERVICE) as Vibrator).cancel() } catch (e: Exception) {}
        super.onDestroy()
    }
}

class AlarmActivity : Activity() {
    private fun stopAlarm() {
        stopService(Intent(this, AlarmService::class.java))
        finish()
    }
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val d = resources.displayMetrics.density
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.gravity = Gravity.CENTER
        root.setBackgroundColor(Color.parseColor("#D8283C"))
        root.setPadding((24 * d).toInt(), (24 * d).toInt(), (24 * d).toInt(), (24 * d).toInt())
        fun tv(t: String, sp: Float, bold: Boolean): TextView {
            val x = TextView(this)
            x.text = t; x.textSize = sp; x.setTextColor(Color.WHITE); x.gravity = Gravity.CENTER
            if (bold) x.setTypeface(null, android.graphics.Typeface.BOLD)
            return x
        }
        root.addView(tv(SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date()), 60f, true))
        root.addView(tv(intent.getStringExtra("title") ?: "Alarma", 24f, true))
        val sc = ScrollView(this)
        sc.addView(tv(intent.getStringExtra("body") ?: "", 16f, false))
        root.addView(sc, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(tv("Desliza para apagar  ➜", 16f, true))
        val sb = SeekBar(this)
        sb.max = 100
        sb.scaleY = 2.2f
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) {}
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {
                if ((s?.progress ?: 0) >= 90) stopAlarm() else s?.progress = 0
            }
        })
        val lp = LinearLayout.LayoutParams(-1, -2)
        lp.setMargins(0, (28 * d).toInt(), 0, (28 * d).toInt())
        root.addView(sb, lp)
        val btn = Button(this)
        btn.text = "Cerrar"
        btn.setOnClickListener { stopAlarm() }
        root.addView(btn)
        setContentView(root)
    }
}
