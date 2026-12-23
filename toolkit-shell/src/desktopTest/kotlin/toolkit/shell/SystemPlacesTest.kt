package toolkit.shell

import toolkit.files.Disk
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.shownSeparator
import toolkit.files.userHome
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Linux's places as a file picker lists them: home's directories as the desktop names them in `user-dirs.dirs`, those not
 * there left out, and the volumes from the mounts' table, removable ones under /media and network ones by type,
 * with the desktop's own network mounts (GVFS) named as a person reads them.
 */
class SystemPlacesTest {
    private val root: FilePath = Disk.temporaryDirectory("sample-places")
    private val home = root.resolve("home").createDirectories()

    @AfterTest
    fun cleanUp() {
        delete(root)
    }

    private fun delete(path: FilePath) {
        if (Disk.kind(path) == FileKind.DIRECTORY) Disk.entries(path).forEach { delete(it.path) }
        Disk.delete(path)
    }

    private fun FilePath.createDirectories(): FilePath = also(Disk::makeDirectories)

    private fun FilePath.writeText(text: String) = Disk.write(this, text.encodeToByteArray())

    @Test
    fun thisSystemsPlacesAreThere() {
        val places = SystemPlaces.current
        val usual = places.usual()
        assertEquals(userHome()?.let(Disk::realPath), usual.firstOrNull { it.kind == SystemPlace.Kind.HOME }?.directory?.let(Disk::realPath), "$usual")
        for (place in usual) assertEquals(FileKind.DIRECTORY, Disk.kind(place.directory), "$place")
        val volumes = places.volumes()
        assertTrue(volumes.any { it.kind == SystemPlace.Kind.DRIVE && it.directory in Disk.roots() }, "$volumes")
        assertEquals(volumes.sortedBy { it.kind }, volumes, "drives, then removable, then network")
    }

    @Test
    fun homesDirectoriesAreTheOnesTheDesktopNames() {
        home.resolve("Bureau").createDirectories()
        home.resolve("Documents").createDirectories()
        home.resolve("Téléchargements").createDirectories()
        val config = root.resolve("config").createDirectories()
        config.resolve("user-dirs.dirs").writeText(
            """
            # Written by xdg-user-dirs-update
            XDG_DESKTOP_DIR="${'$'}HOME/Bureau"
            XDG_DOWNLOAD_DIR="${'$'}HOME/Téléchargements"
            XDG_MUSIC_DIR="${'$'}HOME/"
            """.trimIndent(),
        )
        val places = LinuxPlaces(home, config, root.resolve("none"), null).usual()
        assertEquals(
            listOf("Home" to home, "Bureau" to home.resolve("Bureau"), "Documents" to home.resolve("Documents"), "Téléchargements" to home.resolve("Téléchargements")),
            places.map { it.name to it.directory },
        )
        assertEquals(SystemPlace.Kind.DESKTOP, places[1].kind)
    }

    @Test
    fun volumesAreTheRootThenRemovableThenNetwork() {
        // GVFS' names hold ':', which Windows does not allow in a file's.
        if (shownSeparator == "\\") return
        val mounts = root.resolve("mounts")
        mounts.writeText(
            """
            /dev/nvme0n1p2 / ext4 rw,relatime 0 0
            proc /proc proc rw 0 0
            /dev/sdb1 /media/me/CARD\040READER vfat rw 0 0
            //nas/games /srv/games cifs rw 0 0
            nas:/export /net/export nfs4 rw 0 0
            tmpfs /run/user/1000 tmpfs rw 0 0
            """.trimIndent(),
        )
        val runtime = root.resolve("run").createDirectories()
        runtime.resolve("gvfs/smb-share:server=nas,share=music").createDirectories()
        val volumes = LinuxPlaces(home, root.resolve("config"), mounts, runtime).volumes()
        assertEquals(
            listOf(
                "File system" to SystemPlace.Kind.DRIVE, "CARD READER" to SystemPlace.Kind.REMOVABLE,
                "export" to SystemPlace.Kind.NETWORK, "games" to SystemPlace.Kind.NETWORK, "music on nas" to SystemPlace.Kind.NETWORK,
            ),
            volumes.map { it.name to it.kind },
        )
    }
}
