package app.linesikeep.android

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BackupDirectoryTest {
    private val web = BackupProviders.find("webdav")
    private val cloud = BackupProviders.find("nextcloud")
    private val dav = checkNotNull(web.directories)
    private val nextcloud = checkNotNull(cloud.directories)
    private val host = "https://cloud.example.test:8443"
    private val installation = "$host/My%20cloud"
    private val files = "$installation/remote.php/dav/files/uid+42"
    private val login = "mia@example.test"
    private val base = "$host/shared/private"

    private fun target(provider: BackupProvider, settings: JSONObject) =
        BackupTarget("chosen", "version", "Diary", provider, settings.getString("url"), settings.getString("user"),
            null, browseRoot = settings.textOrNull("browseRoot"))

    private fun input(
        provider: BackupProvider, url: String, path: FolderPath? = null, user: String = login, password: String = "",
    ) = TargetInput(provider, "Diary", url, user, password, installation, path)

    @Test fun androidUsesTheSystemPickerAndOnlyGenericDavAcceptsAHostAsItsRoot() {
        assertNull(BackupProviders.find("folder").directories)
        val root = dav.locate(host, null)
        assertNull(root.parent())
        assertEquals("$host/", dav.address(root))
        assertEquals("$host/Diary/", dav.address(root.child("Diary")))
        assertEquals(root, dav.locate("$host/", null))
        for (invalid in listOf(host, installation, "$installation/remote.php/dav/files/", "$installation/remote.php/dav/trashbin/me/")) {
            assertThrows(IllegalArgumentException::class.java) { nextcloud.locate(invalid, null) }
        }
    }

    @Test fun folderNamesRoundTripWithOneLayerOfPathEncoding() {
        val root = dav.locate("$base/", null)
        val month = root.child("März + 日記")
        val selected = month.child("100% #1?")
        val url = "$base/M%C3%A4rz%20+%20%E6%97%A5%E8%A8%98/100%25%20%231%3F/"
        assertEquals(url, dav.address(selected))
        assertEquals(month, dav.locate("$base/März + 日記/", root.base))
        assertEquals(selected, dav.locate(url, root.base))
        assertEquals(month, selected.parent())
        assertEquals(root, month.parent())
        assertNull(root.parent())
        assertEquals(emptyList<String>(), root.segments)
    }

    @Test fun nextcloudKeepsTheFileUidInsteadOfRebuildingItFromTheLoginName() {
        val original = BackupDav("$files/Archive/2026/", login, "stored").settings()
        val saved = target(cloud, original)
        val current = input(cloud, saved.folder).location(saved)
        assertEquals(FolderPath(files, listOf("Archive", "2026")), current)
        val root = checkNotNull(current.parent()?.parent())
        assertNull(root.parent())
        assertEquals("$files/", nextcloud.address(root))
        val sibling = root.child("Tagebücher")
        val change = input(cloud, nextcloud.address(sibling), sibling)
        assertTrue(change.canReuse(saved))
        val updated = change.settings(original)
        assertEquals("$files/Tageb%C3%BCcher/", updated.getString("url"))
        assertEquals(login, updated.getString("user"))
        assertEquals("stored", updated.getString("password"))
        assertEquals(files, updated.getString("browseRoot"))
        assertEquals(sibling, nextcloud.locate(updated.getString("url"), updated.getString("browseRoot")))
    }

    @Test fun legacyNextcloudWebdavEndpointKeepsItsOwnRootAndCredentials() {
        val legacy = "$installation/remote.php/webdav"
        val old = BackupDav("$legacy/Diary/", login, "stored").settings()
        val current = nextcloud.locate(old.getString("url"), null)
        val root = checkNotNull(current.parent())
        assertNull(root.parent())
        assertEquals("$legacy/", nextcloud.address(root))
        assertEquals("stored", input(cloud, nextcloud.address(root), root).settings(old).getString("password"))
        val other = nextcloud.locate("$files/Diary/", null)
        assertThrows(IllegalArgumentException::class.java) { input(cloud, nextcloud.address(other), other).settings(old) }
    }

    @Test fun olderGenericDestinationBecomesTheBoundaryAndSurvivesEditsAndSiblingSelection() {
        val old = BackupDav("$base/", login, "stored").settings()
        val previous = target(web, old)
        val root = input(web, previous.folder).location(previous)
        assertNull(root.parent())
        assertEquals(base, root.base)
        val nested = root.child("Archive").child("2025")
        val picked = input(web, dav.address(nested), nested)
        assertTrue(picked.canReuse(previous))
        val saved = JSONObject(picked.settings(old).toString())
        assertEquals(base, saved.getString("browseRoot"))
        val edit = input(web, saved.getString("url"), password = "replacement")
        val updated = edit.settings(saved)
        assertEquals(base, updated.getString("browseRoot"))
        assertEquals("stored", saved.getString("password"))
        val reopened = target(web, JSONObject(updated.toString()))
        assertEquals(nested, edit.location(reopened))
        val sibling = checkNotNull(nested.parent()).child("2026")
        val changed = input(web, dav.address(sibling), sibling).settings(updated)
        assertEquals("$base/Archive/2026/", changed.getString("url"))
        assertEquals(base, changed.getString("browseRoot"))
        assertEquals("replacement", changed.getString("password"))
    }

    @Test fun manuallyEditingTheUrlOrUserCannotBorrowAPickerCredential() {
        val old = BackupDav("$base/old/", login, "stored").settings().put("browseRoot", base)
        val saved = target(web, old)
        val path = dav.locate("$base/new/", base)
        val typed = input(web, dav.address(path))
        val changedUser = input(web, dav.address(path), path, user = "different")
        for (edit in listOf(typed, changedUser)) {
            assertFalse(edit.canReuse(saved))
            assertThrows(IllegalArgumentException::class.java) { edit.settings(old) }
        }
        assertFalse(input(cloud, saved.folder).canReuse(saved))
        assertNull(typed.location(saved).parent())
        val fresh = input(web, dav.address(path), password = "fresh").settings(old)
        assertEquals("fresh", fresh.getString("password"))
        assertNull(fresh.textOrNull("browseRoot"))
        val renamed = input(web, saved.folder, user = "different", password = "new").settings(old)
        assertEquals("different", renamed.getString("user"))
        assertNull(renamed.textOrNull("browseRoot"))
        assertEquals("stored", old.getString("password"))
    }

    @Test fun identicalFinalUrlDoesNotAuthorizeAWiderBrowsingRoot() {
        val old = BackupDav("$base/Diary/", login, "stored").settings().put("browseRoot", base)
        val wider = dav.locate(old.getString("url"), "$host/shared")
        assertEquals(old.getString("url"), dav.address(wider))
        val forged = input(web, dav.address(wider), wider)
        assertFalse(forged.canReuse(target(web, old)))
        assertThrows(IllegalArgumentException::class.java) { forged.settings(old) }
        val scope = JSONObject().put("url", old.getString("url")).put("browseRoot", base)
        assertThrows(IllegalArgumentException::class.java) { dav.children(scope, wider) }
        assertEquals(base, old.getString("browseRoot"))
    }

    @Test fun forgedPathCannotSubstituteAnotherFolderOrNextcloudAccount() {
        val old = BackupDav("$files/Diary/", login, "stored").settings()
        val selected = nextcloud.locate("$files/Chosen/", null)
        assertFalse(input(cloud, "$files/Other/", selected).canReuse(target(cloud, old)))
        assertThrows(IllegalArgumentException::class.java) { input(cloud, "$files/Other/", selected).settings(old) }
        for (other in listOf(files + "0", files.replace("8443", "9443"), files.replace("cloud.example", "other.example"),
            files.replace("My%20cloud", "My%20cloud2"))) {
            val path = nextcloud.locate("$other/Diary/", null)
            val forged = input(cloud, nextcloud.address(path), path)
            assertFalse(forged.canReuse(target(cloud, old)))
            assertThrows(IllegalArgumentException::class.java) { forged.settings(old) }
        }
    }

    @Test fun navigationRejectsAmbiguousSegmentsAndLookalikeRootsBeforeMakingRequests() {
        val root = dav.locate(base, null)
        for (name in listOf("", " ", ".", "..", "a/b", "a\\b", "a%2fb", "%2e%2e", "%252F", "a\u0000b", "x\u202ey")) {
            assertThrows(IllegalArgumentException::class.java) { dav.address(root.child(name)) }
        }
        for (url in listOf("${base}2/", "$base/../elsewhere", "$base/%2e%2E/", "$base/%252e%252e/",
            "$base/a%2Fb/", "$base/a%5cb/", "$base/dir?query", "$base/dir#fragment",
            base.replace("cloud.example", "other.example"), base.replace("8443", "443"), base.replace("https:", "http:"))) {
            assertThrows(IllegalArgumentException::class.java) { dav.locate(url, base) }
        }
    }
}
