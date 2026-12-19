package club.cloudless.helios.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ApkNameTest {

    @Test
    fun `the kept APK carries the version in its name`() {
        assertEquals("update-v0.2.2.apk", apkName("v0.2.2"))
        assertEquals("v0.2.2", versionOfApk(apkName("v0.2.2")))
    }

    @Test
    fun `another file in the directory is not read as an update`() {
        assertNull(versionOfApk("download.part"))
        assertNull(versionOfApk("helios-android-0.2.2.apk"))
        assertNull(versionOfApk("update-.apk"))
    }
}
