package br.app.lasttro

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.provider.CalendarContract
import android.util.Base64
import android.os.Build
import android.widget.Toast
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.core.view.WindowCompat
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Calendar
import java.text.SimpleDateFormat
import java.util.Locale
import java.io.ByteArrayOutputStream

class MainActivity : FragmentActivity() {
    private lateinit var store: SessionStore
    private var token by mutableStateOf<String?>(null)
    private var biometricEnabled by mutableStateOf(false)
    private var appUnlocked by mutableStateOf(true)
    private var biometricError by mutableStateOf<String?>(null)
    private lateinit var biometricPrompt: BiometricPrompt
    private var biometricAction: (() -> Unit)? = null
    private var promptActive = false
    private var darkTheme by mutableStateOf(true)
    private var dashboard by mutableStateOf<JSONObject?>(null)
    private var calendarEvents by mutableStateOf(JSONArray())
    private var deviceEvents by mutableStateOf(JSONArray())
    private var alerts by mutableStateOf(JSONArray())
    private var dismissedAlerts by mutableStateOf<Set<String>>(emptySet())
    private var calendarConnected by mutableStateOf(false)
    private var selectedCalendarMonth = currentMonth()
    private var loading by mutableStateOf(false)
    private var error by mutableStateOf<String?>(null)
    private var pendingStatement: Pair<String, JSONObject>? = null
    private val statementFile = registerForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val statement = pendingStatement
        pendingStatement = null
        if (uri != null && statement != null) try {
            contentResolver.openOutputStream(uri)?.use { renderStatementPdf(it, statement.first, statement.second) }
                ?: throw IllegalStateException("Nao foi possivel abrir o arquivo.")
            error = null
        } catch (cause: Exception) { error = cause.message ?: "Falha ao salvar PDF." }
    }
    private val calendarPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) loadDeviceCalendarMonth(selectedCalendarMonth)
        else error = "Permissão do calendário não concedida."
    }
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            NativeAlerts.schedule(this)
            MobilePush.register(this)
        }
    }
    private val photoPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) Thread {
            try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                val largest = maxOf(bounds.outWidth, bounds.outHeight)
                if (largest <= 0) throw IllegalArgumentException("Imagem inválida.")
                var sample = 1
                while (largest / sample > 720) sample *= 2
                val options = BitmapFactory.Options().apply { inSampleSize = sample }
                val bitmap = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
                    ?: throw IllegalArgumentException("Imagem inválida.")
                val buffer = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.JPEG, 82, buffer)
                bitmap.recycle()
                if (buffer.size() > 500_000) throw IllegalArgumentException("Foto muito grande. Escolha outra imagem.")
                val avatar = "data:image/jpeg;base64," + Base64.encodeToString(buffer.toByteArray(), Base64.NO_WRAP)
                runOnUiThread { mutate("POST", "/api/profile", JSONObject().put("avatar", avatar)) }
            } catch (cause: Exception) {
                runOnUiThread { error = cause.message ?: "Falha ao carregar foto." }
            }
        }.start()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = SessionStore(this)
        MobilePush.ensureChannel(this)
        token = store.get("token")
        biometricEnabled = store.get("biometricLock") == "true"
        appUnlocked = token == null || !biometricEnabled
        darkTheme = store.get("theme") != "light"
        biometricPrompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                promptActive = false
                biometricError = null
                val action = biometricAction
                biometricAction = null
                if (action != null) action() else {
                    appUnlocked = true
                    if (dashboard == null) loadDashboard()
                }
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                promptActive = false
                biometricAction = null
                if (errorCode != BiometricPrompt.ERROR_USER_CANCELED && errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON) {
                    biometricError = errString.toString()
                }
            }
        })
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false)
        setContent {
            val colors = if (darkTheme) darkColorScheme(
                primary = Color(0xFFAD52F5),
                secondary = Color(0xFF58D3B2),
                background = Color(0xFF101014),
                surface = Color(0xFF1B1B20),
                onPrimary = Color(0xFFFFFFFF),
                onBackground = Color(0xFFF5F3FA),
                onSurface = Color(0xFFF5F3FA),
                onSurfaceVariant = Color(0xFFAAAAB4),
                outlineVariant = Color(0xFF383842)
            ) else lightColorScheme(
                primary = Color(0xFF7835C8),
                secondary = Color(0xFF087D66),
                background = Color(0xFFF5F7FB),
                surface = Color.White,
                onPrimary = Color.White,
                onBackground = Color(0xFF172339),
                onSurface = Color(0xFF172339),
                onSurfaceVariant = Color(0xFF536077),
                outlineVariant = Color(0xFFD9E1EC)
            )
            SideEffect {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }
            CompositionLocalProvider(LocalLasttroDarkTheme provides darkTheme) {
            MaterialTheme(colorScheme = colors) {
                Surface(Modifier.fillMaxSize()) {
                    LasttroRoot(
                        signedIn = token != null,
                        locked = token != null && !appUnlocked,
                        biometricEnabled = biometricEnabled,
                        biometricError = biometricError,
                        dashboard = dashboard,
                        calendarEvents = calendarEvents,
                        deviceEvents = deviceEvents,
                        alerts = alerts,
                        dismissedAlerts = dismissedAlerts,
                        calendarConnected = calendarConnected,
                        loading = loading,
                        error = error,
                        onLogin = ::beginLogin,
                        onUnlock = { authenticate() },
                        onBiometricChange = ::changeBiometricLock,
                        onRefresh = ::loadDashboard,
                        onMutation = MutationActions(::mutate),
                        onConnectCalendar = ::connectCalendar,
                        onCalendarMonth = ::loadCalendarMonth,
                        onConnectDeviceCalendar = ::connectDeviceCalendar,
                        onExportStatement = ::exportStatement,
                        onOpenNotifications = ::requestNotifications,
                        onDismissAlert = ::dismissAlert,
                        onClearAlerts = ::clearAlerts,
                        onPickPhoto = { photoPicker.launch("image/*") },
                        onRemovePhoto = { mutate("POST", "/api/profile", JSONObject().put("avatar", "")) },
                        darkTheme = darkTheme,
                        onThemeChange = { dark ->
                            darkTheme = dark
                            store.put("theme", if (dark) "dark" else "light")
                        },
                        onLogout = ::logout
                    )
                }
            }
            }
        }
        handleCallback(intent)
        if (token != null && appUnlocked) loadDashboard()
        if (token != null) requestNotificationsOnce()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED) {
            loadDeviceCalendarMonth(selectedCalendarMonth)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleCallback(intent)
    }

    override fun onResume() {
        super.onResume()
        if (token != null && biometricEnabled && !appUnlocked) window.decorView.post { authenticate() }
    }

    override fun onStop() {
        if (token != null && biometricEnabled) appUnlocked = false
        super.onStop()
    }

    private fun authenticators(): Int = if (Build.VERSION.SDK_INT >= 30) {
        BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
    } else BiometricManager.Authenticators.BIOMETRIC_STRONG

    private fun authenticate(onSuccess: (() -> Unit)? = null) {
        if (promptActive) return
        if (BiometricManager.from(this).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) != BiometricManager.BIOMETRIC_SUCCESS) {
            biometricError = "Cadastre uma digital nas configuracoes do celular."
            return
        }
        biometricError = null
        biometricAction = onSuccess
        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Desbloquear Lasttro")
            .setAllowedAuthenticators(authenticators())
            .apply { if (Build.VERSION.SDK_INT < 30) setNegativeButtonText("Cancelar") }
            .build()
        promptActive = true
        biometricPrompt.authenticate(promptInfo)
    }

    private fun changeBiometricLock(enabled: Boolean) {
        authenticate {
            store.put("biometricLock", enabled.toString())
            biometricEnabled = enabled
            appUnlocked = true
        }
    }

    private fun beginLogin() {
        val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val verifier = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.UTF_8))
        val challenge = Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
        store.put("pendingVerifier", verifier)
        error = null
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ApiClient.loginUrl(challenge))))
    }

    private fun handleCallback(intent: Intent?) {
        val uri = intent?.data ?: return
        if (uri.scheme != "lasttro" || uri.host != "auth") return
        intent.data = null
        if (uri.getQueryParameter("calendar") == "connected") {
            loadDashboard()
            return
        }
        val code = uri.getQueryParameter("code") ?: return
        val verifier = store.get("pendingVerifier") ?: run {
            error = "Login expirado. Tente novamente."
            return
        }
        loading = true
        Thread {
            try {
                val result = ApiClient.post("/api/auth/mobile/exchange", JSONObject().put("code", code).put("verifier", verifier))
                val sessionToken = result.getString("token")
                store.put("token", sessionToken)
                store.put("email", result.getJSONObject("user").getString("email"))
                store.clear("pendingVerifier")
                runOnUiThread {
                    token = sessionToken
                    appUnlocked = true
                    error = null
                    loadDashboard()
                    requestNotificationsOnce()
                }
            } catch (cause: Exception) {
                runOnUiThread {
                    loading = false
                    error = cause.message ?: "Nao foi possivel entrar."
                }
            }
        }.start()
    }

    private fun loadDashboard() {
        val currentToken = token ?: return
        loading = true
        Thread {
            try {
                val result = ApiClient.get("/api/dashboard", currentToken)
                val newAlerts = try { ApiClient.get("/api/mobile/alerts", currentToken).optJSONArray("alerts") ?: JSONArray() }
                    catch (_: Exception) { JSONArray() }
                val calendarStatus = try { ApiClient.get("/api/calendar/status", currentToken) } catch (_: Exception) { JSONObject() }
                val connected = calendarStatus.optBoolean("connected")
                val month = selectedCalendarMonth
                val events = if (connected) {
                    try { fetchCalendarEvents(month, currentToken) }
                    catch (_: Exception) { JSONArray() }
                } else JSONArray()
                runOnUiThread {
                    dashboard = result
                    alerts = newAlerts
                    dismissedAlerts = NativeAlerts.dismissed(this)
                    calendarConnected = connected
                    calendarEvents = events
                    loading = false
                    error = null
                }
            } catch (cause: Exception) {
                runOnUiThread {
                    loading = false
                    if (cause is ApiException && cause.status == 401) {
                        store.clear("token")
                        NativeAlerts.cancel(this)
                        token = null
                        dashboard = null
                    }
                    error = cause.message ?: "Falha ao atualizar."
                }
            }
        }.start()
    }

    private fun mutate(method: String, path: String, body: JSONObject?, onResult: ((Boolean) -> Unit)? = null) {
        val currentToken = token ?: run { onResult?.invoke(false); return }
        loading = true
        Thread {
            try {
                when (method) {
                    "POST" -> ApiClient.post(path, body ?: JSONObject(), currentToken)
                    "PUT" -> ApiClient.put(path, body ?: JSONObject(), currentToken)
                    "DELETE" -> ApiClient.delete(path, currentToken)
                    else -> throw IllegalArgumentException("Metodo invalido")
                }
                runOnUiThread {
                    onResult?.invoke(true)
                    loadDashboard()
                }
            } catch (cause: Exception) {
                runOnUiThread {
                    loading = false
                    val message = cause.message ?: "Nao foi possivel salvar."
                    error = message
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                    onResult?.invoke(false)
                }
            }
        }.start()
    }

    private fun connectCalendar() {
        val currentToken = token ?: return
        Thread {
            try {
                val url = ApiClient.get("/api/auth/calendar-url?mobile=1", currentToken).getString("url")
                runOnUiThread { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            } catch (cause: Exception) {
                runOnUiThread { error = cause.message ?: "Nao foi possivel conectar a agenda." }
            }
        }.start()
    }

    private fun loadCalendarMonth(month: String) {
        val currentToken = token ?: return
        selectedCalendarMonth = month
        loadDeviceCalendarMonth(month)
        if (!calendarConnected) return
        Thread {
            try {
                val events = fetchCalendarEvents(month, currentToken)
                runOnUiThread { calendarEvents = events }
            } catch (cause: Exception) {
                runOnUiThread { error = cause.message ?: "Falha ao carregar agenda." }
            }
        }.start()
    }

    private fun connectDeviceCalendar() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED) {
            loadDeviceCalendarMonth(selectedCalendarMonth)
        } else calendarPermission.launch(Manifest.permission.READ_CALENDAR)
    }

    private fun fetchCalendarEvents(month: String, currentToken: String): JSONArray {
        val events = JSONArray()
        listOf(month, shiftMonth(month, 1)).forEach { key ->
            try {
                val page = ApiClient.get("/api/calendar/events?month=$key", currentToken).optJSONArray("events") ?: JSONArray()
                for (index in 0 until page.length()) events.put(page.get(index))
            } catch (_: Exception) { }
        }
        return events
    }

    private fun loadDeviceCalendarMonth(month: String) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) return
        Thread {
            try {
                val parts = month.split('-').map(String::toInt)
                val start = Calendar.getInstance().apply { set(parts[0], parts[1] - 1, 1, 0, 0, 0); set(Calendar.MILLISECOND, 0) }
                val end = start.clone() as Calendar
                end.add(Calendar.MONTH, 2)
                val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
                    android.content.ContentUris.appendId(it, start.timeInMillis)
                    android.content.ContentUris.appendId(it, end.timeInMillis)
                }.build()
                val events = JSONArray()
                contentResolver.query(uri, arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN), null, null,
                    CalendarContract.Instances.BEGIN + " ASC")?.use { cursor ->
                    val formatter = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT)
                    while (cursor.moveToNext()) {
                        val title = cursor.getString(0) ?: "Compromisso"
                        events.put(JSONObject().put("nome", title).put("inicio", formatter.format(java.util.Date(cursor.getLong(1)))))
                    }
                }
                runOnUiThread { deviceEvents = events }
            } catch (cause: Exception) {
                runOnUiThread { error = cause.message ?: "Falha ao ler calendário do aparelho." }
            }
        }.start()
    }

    private fun logout() {
        val currentToken = token
        val fid = store.get("fid")
        NativeAlerts.cancel(this)
        store.clear("token")
        store.clear("email")
        store.clear("fid")
        dashboard = null
        token = null
        appUnlocked = true
        alerts = JSONArray()
        if (currentToken != null) Thread {
            try { ApiClient.post("/api/logout", JSONObject().put("fid", fid ?: ""), currentToken) } catch (_: Exception) { }
        }.start()
    }

    private fun exportStatement(month: String, data: JSONObject) {
        pendingStatement = month to data
        statementFile.launch("lasttro-extrato-$month.pdf")
    }

    private fun requestNotificationsOnce() {
        if (Build.VERSION.SDK_INT < 33) {
            NativeAlerts.schedule(this)
            MobilePush.register(this)
            return
        }
        val preferences = getSharedPreferences("lasttro_permissions", MODE_PRIVATE)
        if (!preferences.getBoolean("askedNotifications", false)) {
            preferences.edit().putBoolean("askedNotifications", true).apply()
            requestNotifications()
        } else {
            NativeAlerts.schedule(this)
            MobilePush.register(this)
        }
    }

    private fun requestNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            NativeAlerts.schedule(this)
            MobilePush.register(this)
        }
    }

    private fun dismissAlert(id: String) {
        NativeAlerts.dismiss(this, id)
        dismissedAlerts = NativeAlerts.dismissed(this)
    }

    private fun clearAlerts() {
        alerts.objects().forEach { NativeAlerts.dismiss(this, it.optString("id")) }
        dismissedAlerts = NativeAlerts.dismissed(this)
    }
}
