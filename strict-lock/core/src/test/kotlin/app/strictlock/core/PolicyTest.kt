package app.strictlock.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PolicyTest {
    private val policy = AllowPolicy(ROLES, setOf(NOTES, SETTINGS, INSTALLER, HOME)) { it == "com.example.photopicker" }

    private var saved: Loaded<Set<String>> = Loaded.Missing
    private var running = false
    private val apps = AllowedApps({ ROLES }, { running }, { saved }, { saved = Loaded.Found(it) })

    @Test fun `phone contacts and messages are allowed with nothing chosen`() {
        assertEquals(setOf(PHONE, CONTACTS, SMS), apps.effective())
        val bare = AllowPolicy(ROLES, emptySet())
        listOf(PHONE, CONTACTS, SMS).forEach { assertEquals(Verdict.ALLOWED, bare.classify(ref(it))) }
    }

    @Test fun `phone contacts and messages cannot be removed`() {
        listOf(PHONE, CONTACTS, SMS).forEach { assertFalse(apps.set(it, false)) }
        assertEquals(setOf(PHONE, CONTACTS, SMS), apps.effective())
    }

    @Test fun `a damaged list falls back to phone contacts and messages`() {
        saved = Loaded.Damaged("test")
        assertEquals(setOf(PHONE, CONTACTS, SMS), apps.effective())
    }

    @Test fun `the list cannot change during a lock`() {
        assertTrue(apps.set(NOTES, true))
        running = true
        assertFalse(apps.set(VIDEO, true))
        assertFalse(apps.set(NOTES, false))
        assertEquals(setOf(NOTES), apps.chosen())
    }

    @Test fun `settings uninstaller and home can never be put on the list`() {
        listOf(SETTINGS, INSTALLER, HOME, OWN).forEach { assertFalse(apps.set(it, true)) }
        saved = Loaded.Found(setOf(SETTINGS, NOTES))
        assertEquals(setOf(NOTES), apps.chosen())
    }

    @Test fun `settings and uninstall stay blocked even if listed`() {
        assertEquals(Verdict.PROTECTED, policy.classify(ref(SETTINGS)))
        assertEquals(Verdict.PROTECTED, policy.classify(ref(SETTINGS, "applications.InstalledAppDetails")))
        assertEquals(Verdict.PROTECTED, policy.classify(ref(INSTALLER, "UninstallerActivity")))
        assertEquals(Verdict.HOME, policy.classify(ref(HOME)))
    }

    @Test fun `safety screens are never blocked`() {
        val safe = listOf(
            ref("com.example.incall", "InCallActivity"),
            ref(PHONE, "InCallActivity"),
            ref("com.example.clock", "AlarmActivity"),
            ref("com.example.keyboard"),
            ref("com.example.sos"),
            ref("com.android.systemui"),
            ref("android", "ResolverActivity"),
            ref("com.example.permissions", "GrantPermissionsActivity"),
            ScreenRef(SETTINGS, "com.example.settings.MedicalInfo"),
            ref(SETTINGS, "password.ConfirmDeviceCredentialActivity"),
        )
        safe.forEach { assertEquals(it.toString(), Verdict.SAFETY, policy.classify(it)) }
    }

    @Test fun `permission management pages are not permission prompts`() {
        assertEquals(Verdict.PROTECTED, policy.classify(ref("com.example.permissions", "ManagePermissionsActivity")))
    }

    @Test fun `installer that also shows prompts keeps only the prompts`() {
        val both = AllowPolicy(ROLES.copy(permissionPrompts = setOf(INSTALLER)), emptySet())
        assertEquals(Verdict.SAFETY, both.classify(ref(INSTALLER, "permission.ui.GrantPermissionsActivity")))
        assertEquals(Verdict.PROTECTED, both.classify(ref(INSTALLER, "UninstallerActivity")))
    }

    @Test fun `everything else follows the list`() {
        assertEquals(Verdict.ALLOWED, policy.classify(ref(NOTES)))
        assertEquals(Verdict.ALLOWED, policy.classify(ref("com.example.photopicker")))
        assertEquals(Verdict.BLOCKED, policy.classify(ref(VIDEO)))
        assertEquals(Verdict.OWN, policy.classify(ref(OWN)))
    }
}
