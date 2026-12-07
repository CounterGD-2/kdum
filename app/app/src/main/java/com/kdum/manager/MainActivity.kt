package com.kdum.manager

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var catalogUrl: EditText
    private lateinit var catalogArea: LinearLayout
    private val io = ThreadLocal<Boolean>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        append("KDUM 0.1.0 — DSU frontend")
        append("Host/guest switching requires reboot. No physical partitions will be flashed.")
    }

    private fun buildUi() {
        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 28, 24, 24)
        }
        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(TextView(this).apply {
            text = "KDUM"
            textSize = 30f
            setPadding(0, 0, 0, 4)
        })
        content.addView(TextView(this).apply {
            text = "KernelSU Dual Userspace Manager · DSU edition"
            textSize = 14f
        })
        content.addView(button("Device check") { runDeviceCheck() })
        content.addView(button("Import local GSI") { pickGsi() })
        content.addView(TextView(this).apply {
            text = "Online GSI catalog URL (HTTPS)"
            setPadding(0, 16, 0, 4)
        })
        catalogUrl = EditText(this).apply {
            hint = "https://your-host/catalog.json"
            setSingleLine(true)
        }
        content.addView(catalogUrl)
        content.addView(button("Load online catalog") { loadCatalog() })
        catalogArea = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(catalogArea)
        content.addView(button("Boot host on next reboot") { bootHost() })
        content.addView(button("Open Android DSU settings") { openDsuSettings() })
        content.addView(TextView(this).apply {
            text = "Activity log"
            textSize = 18f
            setPadding(0, 18, 0, 6)
        })
        status = TextView(this).apply {
            textSize = 12f
            setTextIsSelectable(true)
            setPadding(12, 12, 12, 12)
            setBackgroundColor(0x11000000)
        }
        content.addView(status, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        scroll.addView(content)
        outer.addView(scroll)
        setContentView(outer)
    }

    private fun button(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        setOnClickListener { action() }
    }

    private fun append(line: String) {
        runOnUiThread { status.append("\n$line") }
    }

    private fun runDeviceCheck() {
        thread {
            val commands = listOf(
                "echo '== Device ==' ",
                "getprop ro.product.model",
                "getprop ro.product.device",
                "getprop ro.build.version.release",
                "getprop ro.build.version.sdk",
                "echo '== DSU ==' ",
                "pm path com.android.dynsystem 2>&1",
                "command -v gsi_tool 2>&1",
                "gsi_tool status 2>&1",
                "echo '== Dynamic partitions ==' ",
                "getprop ro.boot.dynamic_partitions",
                "getprop ro.boot.super_partition",
                "ls -l /dev/block/by-name/super 2>&1",
                "echo '== Data storage ==' ",
                "mount | grep ' /data '",
                "df -h /data",
                "echo '== Kernel config ==' ",
                "zcat /proc/config.gz 2>/dev/null | grep -E 'CONFIG_(DM_VERITY|DM_VERITY_FEC|DM_SNAPSHOT|DM_THIN_PROVISIONING)='"
            )
            val result = Root.exec(commands.joinToString(" ; "))
            append("Device check:\n${result.output}\nexit=${result.code}")
            if (result.code != 0) append("Root command returned a non-zero status; check KernelSU grant.")
        }
    }

    private fun pickGsi() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/octet-stream", "application/gzip", "application/x-gzip"))
        }
        startActivityForResult(i, REQ_GSI)
    }

    @Deprecated("Legacy activity result used to keep this starter dependency-free")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_GSI && resultCode == RESULT_OK) {
            data?.data?.let { uri -> stageLocalGsi(uri) }
        }
    }

    private fun stageLocalGsi(uri: Uri) {
        thread {
            try {
                val inputFile = File(cacheDir, "selected-gsi")
                contentResolver.openInputStream(uri).use { input ->
                    requireNotNull(input) { "Cannot open selected file" }
                    FileOutputStream(inputFile).use { output -> input.copyTo(output) }
                }
                val isGzip = inputFile.inputStream().use { it.read() == 0x1f && it.read() == 0x8b }
                val sparse = inputFile.inputStream().use { s ->
                    val b = ByteArray(4); s.read(b) == 4 &&
                        (b[0].toInt() and 255) == 0x3a &&
                        (b[1].toInt() and 255) == 0xff &&
                        (b[2].toInt() and 255) == 0x26 &&
                        (b[3].toInt() and 255) == 0xed
                }
                require(!sparse) { "Android sparse image detected. Convert it to an unsparsed raw image with simg2img first." }

                val gz = File(cacheDir, "kdum-system.raw.gz")
                val systemSize: Long
                if (isGzip) {
                    systemSize = GZIPInputStream(inputFile.inputStream().buffered()).use { src ->
                        val buffer = ByteArray(1024 * 1024)
                        var total = 0L
                        while (true) {
                            val n = src.read(buffer)
                            if (n < 0) break
                            total += n
                        }
                        total
                    }
                    inputFile.copyTo(gz, overwrite = true)
                } else {
                    systemSize = inputFile.length()
                    GZIPOutputStream(FileOutputStream(gz)).use { out ->
                        inputFile.inputStream().use { it.copyTo(out) }
                    }
                }
                require(systemSize >= 512L * 1024 * 1024) { "Image is unexpectedly small ($systemSize bytes)." }
                val sha = sha256(gz)
                append("Prepared local image: ${gz.length()} compressed bytes; $systemSize uncompressed bytes; SHA-256 $sha")
                installStaged(gz, systemSize, DEFAULT_USERDATA)
            } catch (e: Exception) {
                append("Import failed: ${e.message}")
            }
        }
    }

    private fun loadCatalog() {
        val address = catalogUrl.text.toString().trim()
        if (!address.startsWith("https://")) {
            append("Catalog URL must use HTTPS.")
            return
        }
        thread {
            try {
                val conn = URL(address).openConnection() as HttpURLConnection
                conn.connectTimeout = 15000
                conn.readTimeout = 30000
                conn.instanceFollowRedirects = true
                conn.setRequestProperty("User-Agent", "KDUM/0.1.0")
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                val root = JSONObject(body)
                require(root.optInt("schema_version") == 1) { "Unsupported catalog schema." }
                val images = root.getJSONArray("images")
                val entries = (0 until images.length()).map { images.getJSONObject(it) }
                runOnUiThread {
                    catalogArea.removeAllViews()
                    if (entries.isEmpty()) append("Catalog is valid but contains no images.")
                    entries.forEach { item ->
                        val name = item.optString("name", item.optString("id", "Unnamed GSI"))
                        catalogArea.addView(button("$name · ${item.optString("architecture", "?")}") {
                            confirmCatalogInstall(item)
                        })
                    }
                    append("Loaded ${entries.size} catalog entries.")
                }
            } catch (e: Exception) {
                append("Catalog error: ${e.message}")
            }
        }
    }

    private fun confirmCatalogInstall(item: JSONObject) {
        val uri = item.optString("uri")
        val size = item.optLong("system_size", -1)
        val userdata = item.optLong("userdata_size", DEFAULT_USERDATA)
        if (!uri.startsWith("https://") || size < 512L * 1024 * 1024) {
            append("Catalog entry rejected: HTTPS URI and valid system_size are required.")
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Install ${item.optString("name", "GSI")}?")
            .setMessage("KDUM will download the image and hand it to Android DSU. The OEM may reject an untrusted image. Continue?")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Continue") { _, _ -> downloadAndInstall(uri, size, userdata, item.optString("sha256")) }
            .show()
    }

    private fun downloadAndInstall(address: String, expectedSize: Long, userdata: Long, expectedSha: String) {
        thread {
            try {
                val conn = URL(address).openConnection() as HttpURLConnection
                conn.connectTimeout = 20000
                conn.readTimeout = 60000
                conn.instanceFollowRedirects = true
                conn.setRequestProperty("User-Agent", "KDUM/0.1.0")
                require(conn.responseCode in 200..299) { "HTTP ${conn.responseCode}" }
                val outFile = File(cacheDir, "catalog-system.raw.gz")
                conn.inputStream.use { input -> FileOutputStream(outFile).use { input.copyTo(it) } }
                conn.disconnect()
                if (expectedSha.matches(Regex("(?i)^[0-9a-f]{64}$"))) {
                    val actual = sha256(outFile)
                    require(actual.equals(expectedSha, true)) { "SHA-256 mismatch; refusing installation." }
                } else {
                    append("Warning: catalog entry has no valid SHA-256; integrity cannot be verified.")
                }
                installStaged(outFile, expectedSize, userdata)
            } catch (e: Exception) {
                append("Download failed: ${e.message}")
            }
        }
    }

    private fun installStaged(file: File, systemSize: Long, userdataSize: Long) {
        val destination = "/sdcard/Download/KDUM/system.raw.gz"
        val copy = "mkdir -p /sdcard/Download/KDUM && cp ${Root.quote(file.absolutePath)} ${Root.quote(destination)} && chmod 0644 ${Root.quote(destination)}"
        val copied = Root.exec(copy)
        require(copied.code == 0) { "Could not stage image for DSU: ${copied.output}" }

        val launch = "am start-activity -n com.android.dynsystem/com.android.dynsystem.VerificationActivity " +
            "-a android.os.image.action.START_INSTALL " +
            "-d ${Root.quote("file://$destination")} " +
            "--el KEY_SYSTEM_SIZE $systemSize --el KEY_USERDATA_SIZE $userdataSize"
        val result = Root.exec(launch)
        append("DSU handoff result:\n${result.output}\nexit=${result.code}")
        if (result.code != 0) append("The DSU frontend may be missing, disabled, or incompatible on this firmware.")
    }

    private fun bootHost() {
        AlertDialog.Builder(this)
            .setTitle("Return to Samsung One UI?")
            .setMessage("KDUM will disable sticky DSU mode (if gsi_tool is available) and reboot. This does not erase the guest image.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Reboot") { _, _ ->
                thread {
                    val r = Root.exec("if command -v gsi_tool >/dev/null 2>&1; then gsi_tool disable; else exit 127; fi && reboot")
                    append("Host reboot request:\n${r.output}\nexit=${r.code}")
                }
            }.show()
    }

    private fun openDsuSettings() {
        try {
            startActivity(Intent("android.settings.DYNAMIC_SYSTEM_UPDATE_SETTINGS"))
        } catch (_: Exception) {
            try {
                startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
            } catch (e: Exception) {
                append("Could not open DSU settings: ${e.message}")
            }
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(1024 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val REQ_GSI = 1001
        private const val DEFAULT_USERDATA = 8L * 1024 * 1024 * 1024
    }
}

private object Root {
    data class Result(val code: Int, val output: String)

    fun quote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    fun exec(command: String): Result {
        return try {
            val process = ProcessBuilder("su", "-c", command).redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            Result(process.waitFor(), output)
        } catch (e: Exception) {
            Result(127, e.toString())
        }
    }
}
