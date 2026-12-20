package dev.shino.nasflow

import com.hierynomus.mserref.NtStatus
import com.hierynomus.mssmb2.SMB2MessageCommandCode
import com.hierynomus.mssmb2.SMBApiException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class PhotoScanTest {
    private val root = Folder("旅行")
    private val order = PhotoOrder()
    private fun listing(vararg children: String, photos: List<Photo> = emptyList()) =
        Listing(children.toList(), photos, order)

    @Test fun includesRootAndDeepPhotosWithTheSameNameInGlobalOrder() = runBlocking {
        val local = Photo("旅行\\1.jpg", 1, 20)
        val child = Photo("旅行\\A\\1.jpg", 1, 10)
        val deep = Photo("旅行\\A\\B\\1.jpg", 1, 30)
        val tree = mapOf(
            root to listing("A", "Empty", photos = listOf(local)),
            root.child("A") to listing("B", photos = listOf(child)),
            root.child("A").child("B") to listing(photos = listOf(deep)),
            root.child("Empty") to listing(),
        )
        val progress = mutableListOf<ScanProgress>()
        val result = scanPhotos(root, order, { progress.add(it) }) { folder, _ -> tree.getValue(folder) }
        assertTrue(result.folders.isEmpty())
        assertEquals(listOf(deep, local, child), result.photos)
        assertEquals(ScanProgress(4, 3, 0), progress.last())
    }

    @Test fun deniedBranchDoesNotHideReadableSiblings() = runBlocking {
        val photo = Photo("旅行\\B\\2.jpg", 1, 10)
        var last = ScanProgress()
        val result = scanPhotos(root, order, { last = it }) { folder, _ ->
            when (folder) {
                root -> listing("A", "B")
                root.child("A") -> throw denied()
                else -> listing(photos = listOf(photo))
            }
        }
        assertEquals(listOf(photo), result.photos)
        assertEquals(ScanProgress(3, 1, 1), last)
    }

    @Test fun rootAndConnectionFailuresAreNotReportedAsEmptyAlbums() {
        assertThrows(SMBApiException::class.java) {
            runBlocking { scanPhotos(root, order, {}) { _, _ -> throw denied() } }
        }
        assertThrows(SMBApiException::class.java) {
            runBlocking {
                scanPhotos(root, order, {}) { folder, _ ->
                    if (folder == root) listing("A") else throw denied(SMB2MessageCommandCode.SMB2_TREE_CONNECT)
                }
            }
        }
        assertThrows(IOException::class.java) {
            runBlocking {
                scanPhotos(root, order, {}) { folder, _ ->
                    if (folder == root) listing("A") else throw IOException()
                }
            }
        }
    }

    @Test fun cancellationStopsBeforeAnotherDirectoryIsRead() {
        val visited = mutableListOf<Folder>()
        assertThrows(CancellationException::class.java) {
            runBlocking {
                scanPhotos(root, order, {}) { folder, _ ->
                    visited.add(folder)
                    if (folder == root) listing("A", "B") else throw CancellationException()
                }
            }
        }
        assertEquals(listOf(root, root.child("A")), visited)
    }

    private fun denied(command: SMB2MessageCommandCode = SMB2MessageCommandCode.SMB2_CREATE) =
        SMBApiException(NtStatus.STATUS_ACCESS_DENIED.value, command, IOException())
}
