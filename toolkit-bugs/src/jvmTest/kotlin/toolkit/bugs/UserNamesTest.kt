package toolkit.bugs

import kotlin.test.Test
import kotlin.test.assertEquals

/** No one's name is left in the path of a home directory sent online. */
class UserNamesTest {
    private fun check(said: String, sent: String, home: String? = null) = assertEquals(sent, withoutUserNames(said, home))

    @Test
    fun homesOnEverySystemLoseTheirNames() {
        check("/Users/ada/notes/a.note", "/Users/[user]/notes/a.note")
        check("/home/ada/notes", "/home/[user]/notes")
        check("""C:\Users\Ada Lovelace\notes\a.note""", """C:\Users\[user]\notes\a.note""")
        check("c:/users/ada/notes", "c:/users/[user]/notes")
        check("""{"path":"C:\\Users\\ada\\x"}""", """{"path":"C:\\Users\\[user]\\x"}""")
        check("file:///home/ada/x and /mnt/c/Users/ada", "file:///home/[user]/x and /mnt/c/Users/[user]")
        check("/Volumes/Work/Users/ada/x", "/Volumes/Work/Users/[user]/x")
        check("""D:\home\ada\x, C:\Users\ISABEL~1\x""", """D:\home\[user]\x, C:\Users\[user]\x""")
    }

    @Test
    fun theWordsAroundAPathStay() {
        check("""could not open C:\Users\ada: it is a directory""", """could not open C:\Users\[user]: it is a directory""")
        check("""no C:\Users\ada in D:\w\x""", """no C:\Users\[user] in D:\w\x""")
        check("in (/home/ada) or '/Users/ada', then", "in (/home/[user]) or '/Users/[user]', then")
        check("D:\\w\\ditto\\src\\Main.kt com/acme/home/Page.kt /usr/lib/x", "D:\\w\\ditto\\src\\Main.kt com/acme/home/Page.kt /usr/lib/x")
        check("/home/ada/a\n/home/bea/b", "/home/[user]/a\n/home/[user]/b")
    }

    @Test
    fun thePersonsOwnHomeLosesItWhereverItStands() {
        check("""E:\Profiles\Ada L\x E:/profiles/ada l/y""", """E:\Profiles\[user]\x E:/profiles/[user]/y""", """E:\Profiles\Ada L""")
        check("/var/home/ada/x /c/Users/Ada L/x", "/var/home/[user]/x /c/Users/[user] L/x", "/var/home/ada")
        check("/c/Users/Ada L/x", "/c/Users/[user]/x", """C:\Users\Ada L""")
        check("/root/x lib/root/x /rooted", "/[user]/x lib/root/x /rooted", "/root")
    }

    @Test
    fun doneTwiceItSaysTheSame() {
        val once = withoutUserNames("""C:\Users\Ada L\x /home/ada/y""", "/home/ada")
        assertEquals(once, withoutUserNames(once, "/home/ada"))
    }
}
