package ru.podl1z.fragment

import android.content.*
import android.graphics.Bitmap
import android.net.Uri
import android.os.PersistableBundle
import androidx.core.content.FileProvider
import androidx.work.*
import java.io.File
import java.util.concurrent.TimeUnit

private const val TTL = 3_600_000L
private val Context.directory get() = File(cacheDir, "clips")

class ClipCleanup(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        return if (applicationContext.cleanClips()) Result.success() else Result.retry()
    }
}

fun Context.cleanClips(): Boolean {
    val cutoff = System.currentTimeMillis() - TTL
    val expired = directory.listFiles()?.filter { it.lastModified() <= cutoff }.orEmpty()
    return expired.map { it.delete() || !it.exists() }.all { it }
}

// Called off the main thread. The full frame never leaves process memory.
fun Context.encodeClip(frame: Bitmap, box: Crop): Uri {
    directory.mkdirs()
    cleanClips()
    val file = File.createTempFile("fragment-", ".png", directory)
    val part = Bitmap.createBitmap(frame, box.x, box.y, box.w, box.h)
    try {
        file.outputStream().buffered().use { check(part.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        val job = OneTimeWorkRequestBuilder<ClipCleanup>()
            .setInitialDelay(TTL, TimeUnit.MILLISECONDS).build()
        WorkManager.getInstance(this).enqueue(job)
        return FileProvider.getUriForFile(this, "$packageName.clips", file)
    } catch (e: Exception) {
        file.delete()
        throw e
    } finally {
        if (part !== frame) part.recycle()
    }
}

fun Context.publishClip(uri: Uri) {
    val data = ClipData.newUri(contentResolver, "Фрагмент", uri)
    data.description.extras = PersistableBundle().apply {
        putBoolean("android.content.extra.IS_SENSITIVE", true)
    }
    getSystemService(ClipboardManager::class.java).setPrimaryClip(data)
}

@Suppress("DEPRECATION")
fun Context.vibrateTick() {
    getSystemService(android.os.Vibrator::class.java).vibrate(
        android.os.VibrationEffect.createPredefined(android.os.VibrationEffect.EFFECT_TICK))
}
