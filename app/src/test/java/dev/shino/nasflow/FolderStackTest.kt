package dev.shino.nasflow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderStackTest {
    private val photos = listOf(Photo("1.jpg", 10L, 100L))
    private val root = Listing(listOf("旅行", "周末"), photos, PhotoOrder())
    private val trip = Listing(listOf("京都"), emptyList(), PhotoOrder())

    @Test fun backRestoresEachParentWithoutReloadingOrCrossingTheRoot() {
        val stack = FolderStack()
        stack.current.loaded(root)
        assertTrue(stack.enter("旅行"))
        val parent = stack.current
        parent.loaded(trip)
        assertTrue(stack.enter("京都"))
        assertEquals(Folder("旅行/京都"), stack.current.folder)
        stack.current.failed("无法读取")

        assertTrue(stack.pop())
        assertSame(parent, stack.current)
        assertSame(trip, stack.current.listing)
        assertNull(stack.current.error)
        assertTrue(stack.pop())
        assertSame(root, stack.current.listing)
        assertFalse(stack.pop())
        assertTrue(stack.current.folder.isRoot)
    }

    @Test fun allPhotosUsesAnIndependentPageAtTheSamePath() {
        val stack = FolderStack()
        val parent = stack.current
        assertFalse(stack.enterAllPhotos())
        parent.loaded(trip)
        assertTrue(stack.enterAllPhotos())
        val result = stack.current
        assertEquals(parent.folder, result.folder)
        assertFalse(parent.stateKey == result.stateKey)
        assertTrue(result.recursive)
        result.loaded(Listing(emptyList(), photos, PhotoOrder()))
        assertFalse(result.showFolders)
        assertFalse(stack.enterAllPhotos())
        assertTrue(stack.pop())
        assertSame(parent, stack.current)
        assertSame(trip, parent.listing)
        assertTrue(parent.showFolders)
    }

    @Test fun pendingOrPoppedPageCannotReplaceTheCurrentBranch() {
        val stack = FolderStack()
        stack.current.loaded(root)
        assertFalse(stack.enter("不存在"))
        assertTrue(stack.enter("旅行"))
        val pending = stack.current
        assertFalse(stack.enter("旅行"))
        assertTrue(stack.pop())
        assertFalse(pending in stack)
        assertTrue(stack.enter("周末"))
        pending.loaded(trip)
        assertEquals(Folder("周末"), stack.current.folder)
        assertNull(stack.current.listing)
        assertTrue(stack.pop())
        assertTrue(stack.enter("旅行"))
        assertNotSame(pending, stack.current)
        assertNull(stack.current.listing)
    }

    @Test fun refreshPreservesModeWhenAvailableAndLeavesAncestorsAlone() {
        val stack = FolderStack()
        stack.current.loaded(root)
        assertTrue(stack.enter("旅行"))
        val page = stack.current
        val mixed = trip.copy(photos = photos)
        page.loaded(mixed)
        assertTrue(page.showFolders)
        page.showFolders = false
        page.startLoading()
        assertNull(page.listing)
        page.failed("连接失败")
        page.startLoading()
        assertNull(page.error)
        page.loaded(mixed)
        assertFalse(page.showFolders)
        page.loaded(trip)
        assertTrue(page.showFolders)
        page.loaded(mixed.copy(folders = emptyList()))
        assertFalse(page.showFolders)
        assertTrue(stack.pop())
        assertSame(root, stack.current.listing)
        assertTrue(stack.current.showFolders)
    }
}
