package toolkit.shell

import kotlin.test.Test
import kotlin.test.assertEquals

/** Windows native ShellExec_RunDLL command lines for URLs and file paths. */
class FileManagerMingwTest {
    @Test
    fun webLinksAreUnquotedWithSpacesAndQuotesEncoded() {
        assertEquals(
            "rundll32.exe shell32.dll,ShellExec_RunDLL https://example.com/docs?a=1&b=2#top",
            openCommand("https://example.com/docs?a=1&b=2#top", isLink = true),
        )
        assertEquals(
            "rundll32.exe shell32.dll,ShellExec_RunDLL https://example.com/my%20page?q=%22hi%22",
            openCommand("https://example.com/my page?q=\"hi\"", isLink = true),
        )
    }

    @Test
    fun filePathsNormaliseSlashesAndQuoteOnlyWhenNeeded() {
        assertEquals(
            "rundll32.exe shell32.dll,ShellExec_RunDLL C:\\docs\\readme.md",
            openCommand("C:/docs/readme.md", isLink = false),
        )
        assertEquals(
            "rundll32.exe shell32.dll,ShellExec_RunDLL \"C:\\My Docs\\readme.md\"",
            openCommand("C:/My Docs/readme.md", isLink = false),
        )
    }
}
