package com.expenses.app.groups.auth

import android.content.Context
import android.graphics.Bitmap
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import com.expenses.app.R
import java.io.ByteArrayOutputStream
import okhttp3.OkHttpClient

/**
 * Debug builds only: the address of the made-up profile picture that "Dev sign-in" can give the session, so the
 * picture can be tried without Google (v0.3.3, 07). The `.invalid` name never resolves: [profilePhotoSource] draws the
 * picture itself and nothing is fetched.
 */
const val DEV_PICTURE_URL: String = "https://baanto-dev-picture.invalid/portrait=s96-c"

/**
 * Debug builds: the profile picture from Google's address, as in release builds, except [DEV_PICTURE_URL], which is
 * the made-up portrait drawn on the phone (`dev_profile_picture`, an illustration like the design's Avatar Photo).
 */
fun profilePhotoSource(context: Context, client: OkHttpClient): PhotoSource {
    val appContext = context.applicationContext
    val http = HttpPhotoSource(client)
    return PhotoSource { url ->
        if (url == DEV_PICTURE_URL) PhotoFetch.Bytes(devPicturePng(appContext)) else http.fetch(url)
    }
}

/** The made-up portrait at [sizePx] square: what Dev sign-in's picture and the previews show. */
fun devPictureBitmap(context: Context, sizePx: Int = PICTURE_PX): Bitmap =
    requireNotNull(ContextCompat.getDrawable(context, R.drawable.dev_profile_picture)).toBitmap(sizePx, sizePx)

private fun devPicturePng(context: Context): ByteArray =
    ByteArrayOutputStream().use { out ->
        devPictureBitmap(context).compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, out)
        out.toByteArray()
    }

private const val PNG_QUALITY = 100
