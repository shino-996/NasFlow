package dev.shino.nasflow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelsTest {
    private val server = Server(host = "nas.local", share = "Photos", root = "家庭/相册")

    @Test fun navigationDoesNotOverwriteOrEscapeTheSavedRoot() {
        val home = Folder()
        val first = home.child("旅行").child("京都")
        val other = first.parent().parent().child("周末")
        assertEquals("家庭\\相册\\旅行\\京都", first.remotePath(server.root))
        assertEquals("家庭\\相册\\周末", other.remotePath(server.root))
        assertEquals("家庭\\相册", home.parent().remotePath(server.root))
        assertEquals("", home.remotePath(""))
        assertEquals("家庭/相册", server.root)
    }

    @Test fun acceptsBothSeparatorsButRejectsTraversal() {
        assertEquals("2026/秋天", normalizeRoot(" /2026\\秋天// "))
        listOf("..", ".", "a/b", "a\\b", "", "x:y", "../private").forEach { invalid ->
            assertThrows(IllegalArgumentException::class.java) { Folder().child(invalid) }
        }
        assertNotNull(server.copy(root = "a/../private").validationError())
    }

    @Test fun hostAndShareAreSeparate() {
        assertNull(server.validationError())
        assertNotNull(server.copy(host = "smb://nas.local").validationError())
        assertNotNull(server.copy(host = "nas.local:445").validationError())
        assertNotNull(server.copy(share = "Photos/2026").validationError())
        assertNotNull(server.copy(port = 65536).validationError())
    }

    @Test fun canPickSharesWithoutChangingSavedSettings() {
        val automatic = server.copy(share = "", root = "")
        assertNull(automatic.validationError())
        assertNotNull(automatic.copy(root = "旅行").validationError())
        assertEquals("旅行", automatic.atShare("旅行").share)
        assertEquals("", automatic.share)
        assertEquals("", server.atShare("Other").root)
        assertEquals(server, server.atShare("Photos"))
        assertThrows(IllegalArgumentException::class.java) { automatic.atShare("Photos/subdir") }
        assertTrue(visibleDiskShare("Photos", 0))
        assertFalse(visibleDiskShare("IPC$", 3))
        assertFalse(visibleDiskShare("C$", Int.MIN_VALUE))
        assertFalse(visibleDiskShare("Printer", 1))
    }

    @Test fun immersiveScrollUsesThresholdAndRestoresAtTop() {
        val intent = ScrollIntent(24f)
        assertFalse(intent.onDrag(-10f, atTop = false, immersive = false))
        assertTrue(intent.onDrag(-16f, atTop = false, immersive = false))
        assertTrue(intent.onDrag(4f, atTop = false, immersive = true))
        assertFalse(intent.onDrag(21f, atTop = false, immersive = true))
        assertFalse(intent.onDrag(1f, atTop = true, immersive = true))
    }

    @Test fun everyPhotoOrderSupportsBothDirectionsAndNaturalNames() {
        val first = Photo("Album\\img_2.jpg", 1L, modified = 30L, created = 20L)
        val second = Photo("Album\\IMG_10.jpg", 1L, modified = 10L, created = 40L)
        val third = Photo("Album\\img_100000000000000000000.jpg", 1L, modified = 20L, created = 5L)
        val photos = listOf(second, first, third)
        val expected = mapOf(
            SortField.NAME to listOf(first, second, third),
            SortField.ADDED to listOf(third, first, second),
            SortField.MODIFIED to listOf(second, third, first),
        )
        for ((field, ascending) in expected) {
            assertEquals(ascending, photos.sortedWith(PhotoOrder(field, false).comparator()))
            assertEquals(ascending.reversed(), photos.sortedWith(PhotoOrder(field, true).comparator()))
        }
        assertEquals(30L, first.copy(created = null).added)
        assertEquals(30L, first.copy(created = 0L).added)
        assertEquals(30L, first.copy(created = -11644473600000L).added)
    }

    @Test fun shareDiagnosticsIncludeTheStageButNotConnectionDetails() {
        val failure = ShareFailure("连接 IPC$", java.io.IOException("private-account@nas"))
        val message = shareFailureMessage(failure)
        assertTrue(message.contains("连接 IPC$"))
        assertTrue(message.contains("IOException"))
        assertFalse(message.contains("private-account"))
    }

    @Test fun keysIncludeConnectionAndFileVersion() {
        val photo = Photo("旅行\\1.JPG", 123L, 456L)
        assertTrue(isPhoto(photo.name))
        assertFalse(isPhoto("movie.mp4"))
        val key = photo.key("a", "Photos")
        assertNotEquals(key, photo.key("b", "Photos"))
        assertNotEquals(key, photo.key("a", "Other"))
        assertNotEquals(key, photo.copy(modified = 457L).key("a", "Photos"))
        assertNotEquals(key, photo.copy(bytes = 200L).key("a", "Photos"))
        assertFalse(server.copy(password = "private-password").toString().contains("private-password"))
    }
}
