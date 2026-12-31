package com.tetherlut.app.drive

import org.junit.Assert.assertEquals
import org.junit.Test

class MediaStoreBodyTest {
    @Test
    fun contentTypeKeepsImageAndVideoOnly() {
        assertEquals("video/mp4", MediaStoreBody.contentType("video/mp4"))
        assertEquals("image/png", MediaStoreBody.contentType("image/png"))
        assertEquals("image/jpeg", MediaStoreBody.contentType(null))
        assertEquals("image/jpeg", MediaStoreBody.contentType("application/octet-stream"))
    }
}
