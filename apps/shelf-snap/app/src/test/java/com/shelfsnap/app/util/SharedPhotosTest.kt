package com.shelfsnap.app.util

import android.content.Intent
import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SharedPhotosTest {
    private val own = "com.shelfsnap.app"

    private fun share(vararg uris: String): Intent =
        Intent(Intent.ACTION_SEND_MULTIPLE)
            .setType("image/jpeg")
            .putExtra(Intent.EXTRA_SUBJECT, "Kind of Blue\nsecond line")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris.map(Uri::parse)))

    @Test
    fun `only content addresses from other apps are taken, with the first line as the title`() {
        val shared =
            sharedPhotosOf(
                share(
                    "content://com.twobits.hoardr.fileprovider/files/a.jpg",
                    "file:///data/data/com.shelfsnap.app/databases/items.db",
                    "content://com.shelfsnap.app.fileprovider/internal_exports/x",
                ),
                own,
            )!!
        assertEquals(listOf("content://com.twobits.hoardr.fileprovider/files/a.jpg"), shared.uris.map { it.toString() })
        assertEquals("Kind of Blue", shared.title)
    }

    @Test
    fun `a share of only Shelf Snap's own files, or of something that isn't an image, is ignored`() {
        assertNull(sharedPhotosOf(share("content://com.shelfsnap.app.fileprovider/files/items.db"), own))
        // A user prefix on the authority is dropped when opened, so it's still Shelf Snap's own provider.
        assertNull(sharedPhotosOf(share("content://0@com.shelfsnap.app.fileprovider/files/items.db"), own))
        // A provider Shelf Snap owns under another name is refused too.
        assertNull(sharedPhotosOf(share("content://media.cache.other/files/x.jpg"), own) { if (it == "media.cache.other") own else null })
        assertNull(sharedPhotosOf(Intent(Intent.ACTION_SEND).setType("text/plain"), own))
        assertNull(sharedPhotosOf(Intent(Intent.ACTION_VIEW).setType("image/jpeg"), own))
    }
}
