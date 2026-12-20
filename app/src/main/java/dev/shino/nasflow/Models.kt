package dev.shino.nasflow

import java.util.UUID

internal data class Server(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val host: String = "",
    val port: Int = 445,
    val share: String = "",
    val root: String = "",
    val user: String = "",
    val password: String = "",
    val domain: String = "",
) {
    override fun toString() = "Server($id)"

    fun atShare(name: String): Server {
        require(validName(name))
        return copy(share = name, root = if (share == name) root else "")
    }

    fun validationError(): String? = when {
        host.isBlank() || host.any { it.isWhitespace() || it in "/\\@\u0000" } ||
            host.count { it == ':' } == 1 -> "请单独填写主机名或 IP，不含协议、端口和目录"
        port !in 1..65535 -> "端口应在 1 到 65535 之间"
        share.isEmpty() && root.isNotEmpty() -> "指定起始目录时，请先填写共享名"
        share.isNotEmpty() && !validName(share) -> "共享名只填一层，子目录单独填在起始目录中"
        root.isNotEmpty() && !root.split('/').all(::validName) -> "起始目录不能包含 . 或 .. 等非法路径"
        user.isBlank() && password.isNotEmpty() -> "使用密码时请填写用户名"
        else -> null
    }
}

internal fun validName(name: String) = name.isNotBlank() && name != "." && name != ".." &&
    name.none { it in "/\\\u0000:*?\"<>|" }

internal fun normalizeRoot(input: String): String = input.trim().split('/', '\\')
    .filter(String::isNotEmpty).joinToString("/")

// Browser paths are always relative to the saved root, never to the host or share.
internal data class Folder(val relative: String = "") {
    init { require(relative.isEmpty() || relative.split('/').all(::validName)) }
    val isRoot get() = relative.isEmpty()
    val name get() = relative.substringAfterLast('/')
    fun parent() = Folder(relative.substringBeforeLast('/', ""))
    fun child(name: String): Folder {
        require(validName(name))
        return Folder(if (isRoot) name else "$relative/$name")
    }
    fun remotePath(root: String) = listOf(root, relative).filter(String::isNotEmpty)
        .joinToString("/").replace('/', '\\')
}

private val extensions = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif")
internal fun isPhoto(name: String) = name.substringAfterLast('.', "").lowercase() in extensions

internal data class Photo(val path: String, val bytes: Long, val modified: Long, val created: Long? = null) {
    val name = path.substringAfterLast('\\')
    // SMB has no portable 'added to this folder' timestamp. Ignore missing/zero FILETIME values.
    val added = created?.takeIf { it > 0 } ?: modified
    fun key(serverId: String, share: String) = "$serverId:$share:$modified:$bytes:$path"
}

internal data class Listing(val folders: List<String>, val photos: List<Photo>, val order: PhotoOrder)

// SRVSVC: the low 16 bits identify the resource type (0 = file share).
internal fun visibleDiskShare(name: String, type: Int) =
    (type and 0xffff) == 0 && !name.endsWith('$') && validName(name)

internal val columnRange = 1..6
internal const val defaultColumns = 2
