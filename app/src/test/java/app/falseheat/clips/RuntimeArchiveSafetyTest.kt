package app.falseheat.clips

import com.yausername.youtubedl_android.RuntimeArchive
import org.junit.Assert.*
import org.junit.Test

class RuntimeArchiveSafetyTest {
    @Test fun archivePathsStayInsideRuntime() {
        assertTrue(RuntimeArchive.safePath("usr/"))
        assertTrue(RuntimeArchive.safePath("usr/lib/libssl.so.3"))
        for (path in listOf("../x", "/usr/lib/x", "usr/../x", "usr/lib/../../x", "usr//x", "usr/a\\b", "usr/./b", "usr/a\u0000b")) {
            assertFalse(path, RuntimeArchive.safePath(path))
        }
    }

    @Test fun aliasTargetsAreRelativeRegularNames() {
        assertTrue(RuntimeArchive.safeAlias("libavformat.so.61.7.100"))
        for (path in listOf("/lib/x", "../x", "a/../x", "a//b", ".", "a\\b", "")) {
            assertFalse(path, RuntimeArchive.safeAlias(path))
        }
    }
}
