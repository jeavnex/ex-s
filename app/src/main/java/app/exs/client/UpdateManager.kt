package app.exs.client

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

class UpdateManager(private val activity: Activity) {
    private val executor = Executors.newSingleThreadExecutor()
    private val prefs = activity.getSharedPreferences("updates", Activity.MODE_PRIVATE)
    private val apk = File(activity.cacheDir, "updates/ex-s-universal.apk")
    private var busy = false
    val isBusy get() = busy
    private var visible = false
    private var deferred: (() -> Unit)? = null
    private var dialog: AlertDialog? = null

    fun resume() {
        visible = true
        prefs.getString("requested", null)?.let {
            prefs.edit().remove("requested").apply()
            if (it == BuildConfig.VERSION_NAME) {
                toast("Установлена EX-S $it")
                apk.delete()
            } else toast("Обновление не завершено. Установлена EX-S ${BuildConfig.VERSION_NAME}")
        }
        val pending = deferred
        deferred = null
        pending?.invoke()
        val version = prefs.getString("install", null) ?: return
        prefs.edit().remove("install").apply()
        when {
            version == BuildConfig.VERSION_NAME -> {
                apk.delete()
                toast("Установлена EX-S $version")
            }
            !allowed() -> toast("Установка не разрешена. Откройте настройки EX-S и повторите обновление.")
            apk.exists() -> install(version)
            else -> toast("Файл обновления недоступен. Повторите загрузку.")
        }
    }

    fun pause() { visible = false }

    fun unregister() {
        dialog?.dismiss()
        executor.shutdownNow()
        deferred = null
    }

    private fun ui(action: () -> Unit) = activity.runOnUiThread {
        if (!activity.isFinishing && !activity.isDestroyed && !executor.isShutdown) {
            if (visible) action() else deferred = action
        }
    }

    fun check(showUpToDate: Boolean, onChecked: (ReleaseInfo?) -> Unit) {
        if (busy) return
        busy = true
        executor.execute {
            val release = runCatching { latest() }.getOrNull()
            ui {
                busy = false
                onChecked(release)
                when {
                    release == null -> if (showUpToDate) toast("GitHub недоступен. Проверьте сеть и повторите позже.")
                    compareVersions(release.version, BuildConfig.VERSION_NAME) > 0 ->
                        dialog = AlertDialog.Builder(activity).setTitle("Доступна EX-S ${release.version}")
                            .setMessage("Скачать обновление и открыть установщик Android? Данные приложения сохранятся.")
                            .setNegativeButton("Позже", null)
                            .setPositiveButton("Скачать") { _, _ -> download(release) }.show()
                    showUpToDate -> toast("Установлена актуальная версия ${BuildConfig.VERSION_NAME}")
                }
            }
        }
    }

    private fun <T> request(url: String, read: (HttpURLConnection) -> T): T {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 12000
        connection.readTimeout = 25000
        connection.useCaches = false
        connection.setRequestProperty("User-Agent", "EX-S/${BuildConfig.VERSION_NAME}")
        return try {
            check(connection.responseCode == 200 && connection.url.protocol == "https")
            read(connection)
        } finally { connection.disconnect() }
    }

    private fun latest() = request("https://api.github.com/repos/jeavnex/ex-s/releases/latest") { c ->
        val json = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
        val tag = json.getString("tag_name")
        require(tag.matches(Regex("v[0-9]+[.][0-9]+[.][0-9]+")))
        val url = "https://github.com/jeavnex/ex-s/releases/download/$tag/${apk.name}"
        val assets = json.getJSONArray("assets")
        val item = (0 until assets.length()).map { assets.getJSONObject(it) }
            .single { it.getString("browser_download_url") == url }
        val digest = item.getString("digest").removePrefix("sha256:")
        require(digest.matches(Regex("[a-f0-9]{64}")))
        ReleaseInfo(tag.drop(1), url, digest, item.getLong("size"))
    }

    private fun download(release: ReleaseInfo) {
        busy = true
        val progress = AlertDialog.Builder(activity).setTitle("EX-S ${release.version}")
            .setMessage("Загружено 0 %").setCancelable(false).show()
        dialog = progress
        executor.execute {
            val result = runCatching {
                apk.parentFile!!.mkdirs()
                val hash = MessageDigest.getInstance("SHA-256")
                var bytes = 0L
                var last = -1
                request(release.url) { c ->
                    c.inputStream.use { input ->
                        apk.outputStream().use { output ->
                            val buffer = ByteArray(65536)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                bytes += count
                                require(bytes <= release.size)
                                hash.update(buffer, 0, count)
                                output.write(buffer, 0, count)
                                val percent = (bytes * 100 / release.size).toInt()
                                if (last != percent) {
                                    last = percent
                                    ui { progress.setMessage("Загружено $percent %") }
                                }
                            }
                        }
                    }
                }
                check(bytes == release.size && hash.digest().joinToString("") { "%02x".format(it) } == release.digest)
                ui { progress.setMessage("Загружено 100 % · Проверяем подпись…") }
                verify(apk, release.version)
            }
            ui {
                busy = false
                progress.dismiss()
                if (result.isSuccess) {
                    dialog = AlertDialog.Builder(activity).setTitle("Обновление готово")
                        .setMessage("EX-S ${release.version} · Загружено 100 %. Подпись проверена.")
                        .setPositiveButton("Установить") { _, _ -> install(release.version) }
                        .setNegativeButton("Позже", null).show()
                } else {
                    apk.delete()
                    AlertDialog.Builder(activity).setTitle("Обновление не установлено")
                        .setMessage(if (result.exceptionOrNull() is java.io.IOException) "Проверьте сеть и свободное место." else "Ошибка проверки файла, версии или подписи APK.")
                        .setNegativeButton("Закрыть", null).setPositiveButton("Повторить") { _, _ -> download(release) }.show()
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun verify(file: File, version: String) {
        val pm = activity.packageManager
        val current = pm.getPackageInfo(activity.packageName, PackageManager.GET_SIGNATURES)
        val next = requireNotNull(pm.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNATURES))
        require(next.packageName == current.packageName && next.versionCode > current.versionCode && next.versionName == version)
        require(!next.signatures.isNullOrEmpty() && next.signatures.contentEquals(current.signatures))
    }

    private fun allowed() = Build.VERSION.SDK_INT < 26 || activity.packageManager.canRequestPackageInstalls()

    private fun install(version: String) {
        runCatching {
            if (!allowed() && Build.VERSION.SDK_INT >= 26) {
                AlertDialog.Builder(activity).setTitle("Разрешите установку из EX-S")
                    .setMessage("Включите разрешение и нажмите «Назад». Откроется установщик Android.")
                    .setNegativeButton("Отмена", null).setPositiveButton("Настройки") { _, _ ->
                        runCatching {
                            prefs.edit().putString("install", version).apply()
                            activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}")))
                        }.onFailure { prefs.edit().clear().apply(); toast("Откройте настройки Android → Установка неизвестных приложений → EX-S") }
                    }.show()
            } else {
                val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.files", apk)
                prefs.edit().putString("requested", version).apply()
                activity.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            }
        }.onFailure {
            prefs.edit().remove("requested").apply()
            dialog = AlertDialog.Builder(activity).setTitle("Установщик Android не открылся")
                .setMessage("Проверьте разрешение на установку приложений для EX-S.")
                .setPositiveButton("Повторить") { _, _ -> install(version) }
                .setNegativeButton("Закрыть", null).show()
        }
    }

    private fun toast(message: String) = Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
    data class ReleaseInfo(val version: String, val url: String, val digest: String, val size: Long)

    companion object {
        fun compareVersions(left: String, right: String): Int {
            val a = left.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
            val b = right.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
            for (index in 0 until maxOf(a.size, b.size)) {
                val delta = a.getOrElse(index) { 0 }.compareTo(b.getOrElse(index) { 0 })
                if (delta != 0) return delta
            }
            return 0
        }
    }
}
