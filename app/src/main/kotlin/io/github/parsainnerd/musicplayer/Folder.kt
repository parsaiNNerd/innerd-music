package io.github.parsainnerd.musicplayer

/** The folder of one song: what is shown, and the path that identifies it. */
data class Folder(val name: String, val path: String)

private const val PRIMARY_VOLUME = "external_primary"
private val primaryRoots = listOf("/storage/emulated/0/", "/storage/sdcard0/", "/mnt/sdcard/", "/sdcard/")

/**
 * The folder from MediaStore's volume and relative path (Android 10+). Folders off
 * the main storage are prefixed with the volume id, so equal paths stay apart.
 * [rootName] names the root of the main storage. Pure function.
 */
fun folderOf(volume: String?, relativePath: String?, rootName: String): Folder {
    val card = volume.orEmpty().takeUnless { it == PRIMARY_VOLUME }.orEmpty().uppercase()
    val relative = relativePath.orEmpty().trim('/')
    val path = listOf(card, relative).filter { it.isNotEmpty() }.joinToString("/")
    return Folder(path.substringAfterLast('/').ifEmpty { rootName }, path)
}

/** The folder from a file path, for Android 9 and older. Pure function. */
fun folderOfFile(file: String?, rootName: String): Folder {
    val directory = file.orEmpty().substringBeforeLast('/', "") + "/"
    val primary = primaryRoots.firstOrNull(directory::startsWith)
    return when {
        primary != null -> folderOf(PRIMARY_VOLUME, directory.removePrefix(primary), rootName)
        directory.startsWith("/storage/") -> {
            val rest = directory.removePrefix("/storage/")
            folderOf(rest.substringBefore('/'), rest.substringAfter('/', ""), rootName)
        }
        else -> folderOf(PRIMARY_VOLUME, directory, rootName)
    }
}
