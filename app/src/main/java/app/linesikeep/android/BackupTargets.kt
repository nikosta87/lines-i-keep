package app.linesikeep.android

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Safe for the settings screen. Secrets stay in the encrypted catalog and the transport. */
internal class BackupTarget(
    val id: String, val revision: String, val name: String, val provider: BackupProvider,
    val folder: String, val user: String, val owner: String?,
    access: FolderAccess = FolderAccess(),
    val browseRoot: String? = null,
) {
    val capabilities = provider.capabilities.filter {
        when (it) {
            BackupCapability.WRITE -> access.canCreate
            BackupCapability.DELETE -> access.canDelete
            else -> true
        }
    }.toSet()
    val detail get() = if (provider.isDav) "$user · $folder" else folder.toUri().lastPathSegment.orEmpty()
    fun accepts(selectionOwner: String?) = owner == null || owner == selectionOwner
}

internal class ReadOnlyDestination : IllegalStateException()

/** Transient input only. Never save passwords in activity state or include them in diagnostics. */
internal class TargetInput(
    val provider: BackupProvider, val name: String, val folder: String, val user: String, val password: String,
    private val installation: String = "",
    private val picked: FolderPath? = null,
) {
    fun location(previous: BackupTarget?): FolderPath = picked ?: requireNotNull(provider.directories)
        .locate(folder, previous?.takeIf { it.folder == folder && it.user == user }?.browseRoot)

    fun canReuse(previous: BackupTarget?): Boolean {
        if (previous == null || previous.provider != provider || previous.user != user) return false
        val selected = picked ?: return previous.folder == folder
        val directories = provider.directories ?: return false
        return runCatching {
            directories.address(selected) == folder &&
                selected.base == directories.locate(previous.folder, previous.browseRoot).base
        }.getOrDefault(false)
    }

    fun settings(previous: JSONObject?): JSONObject {
        if (provider.setup == BackupSetup.Folder) {
            require(folder.toUri().scheme == "content" && android.provider.DocumentsContract.isTreeUri(folder.toUri()))
            return JSONObject().put("tree", folder)
        }
        if (provider.setup == BackupSetup.Nextcloud) require(nextcloudFolderMatches(installation, folder))
        val same = previous?.textOrNull("url") == folder && previous.textOrNull("user") == user
        val directories = provider.directories
        // A picker selection is a path under a fixed base, never a server-provided URL.
        if (picked != null) {
            requireNotNull(directories)
            require(directories.address(picked) == folder)
            require(directories.locate(folder, picked.base) == picked)
        }
        val credential = password.ifEmpty {
            requireNotNull(previous)
            require(previous.getString("user") == user)
            if (picked == null) require(same) else {
                val original = requireNotNull(directories).locate(previous.getString("url"), previous.textOrNull("browseRoot"))
                require(original.base == picked.base)
            }
            previous.getString("password")
        }
        val base = picked?.base ?: previous?.takeIf { same }?.textOrNull("browseRoot")
        return BackupDav(folder, user, credential).settings().put("browseRoot", base)
    }
}

/**
 * Catalog and plans share a monitor. Do not hold it during network or document provider IO.
 * The catalog commits before migration removes the old inline credentials from each plan.
 */
internal object BackupTargets {
    private fun file(context: Context) =
        EncryptedFile(File(context.filesDir, "backup-destinations"), "lines-i-keep-backup-destinations")

    private fun records(context: Context): List<JSONObject> {
        val data = file(context).read() ?: return emptyList()
        require(data.getInt("version") == 1)
        return data.getJSONArray("targets").objects().also { rows ->
            require(rows.map { it.getString("id") }.distinct().size == rows.size)
        }
    }

    private fun write(context: Context, rows: List<JSONObject>) {
        file(context).writeBackupSettings(JSONObject().put("version", 1).put("targets", JSONArray(rows)))
        BackupPlan.changed()
    }

    private fun JSONObject.summary(): BackupTarget {
        val provider = BackupProviders.find(getString("provider"))
        val values = getJSONObject("settings")
        return BackupTarget(getString("id"), getString("revision"), getString("name"), provider,
            values.getString(if (provider.isDav) "url" else "tree"), values.optString("user"), textOrNull("owner"),
            FolderAccess(optBoolean("canCreate", true), optBoolean("canDelete", true)), values.textOrNull("browseRoot"))
    }

    private fun row(provider: BackupProvider, name: String, settings: JSONObject, owner: String?, id: String) =
        JSONObject().put("id", id).put("revision", UUID.randomUUID().toString()).put("provider", provider.id)
            .put("name", name).put("owner", owner).put("settings", settings)

    fun list(context: Context, owner: String?): List<BackupTarget> = synchronized(BackupPlan) {
        records(context).map { it.summary() }.filter { it.accepts(owner) }
    }

    fun forPlan(context: Context, plan: JSONObject): BackupTarget = synchronized(BackupPlan) {
        val target = records(context).single { it.getString("id") == plan.getString("target") }.summary()
        check(target.accepts(plan.textOrNull("owner")))
        target
    }

    private fun List<JSONObject>.current(target: BackupTarget) = single {
        it.getString("id") == target.id && it.getString("revision") == target.revision
    }

    fun checkRevision(context: Context, target: BackupTarget) {
        synchronized(BackupPlan) { records(context).current(target) }
    }

    fun storage(context: Context, target: BackupTarget): BackupStorage {
        val row = synchronized(BackupPlan) { records(context).current(target) }
        if (target.owner != null) check(Outbox.repository(context).owner == target.owner)
        return row.summary().provider.open(context, row.getJSONObject("settings"))
    }

    fun usesTree(context: Context, uri: Uri): Boolean = synchronized(BackupPlan) {
        records(context).any { it.getJSONObject("settings").textOrNull("tree") == uri.toString() }
    }

    private fun previousSettings(context: Context, previous: BackupTarget?, input: TargetInput): JSONObject? {
        check(previous == null || previous.provider == input.provider)
        if (previous == null) return null
        val row = synchronized(BackupPlan) { records(context).current(previous) }
        val owner = row.textOrNull("owner")
        if (owner != null) check(Outbox.repository(context).owner == owner)
        return row.getJSONObject("settings")
    }

    fun folders(context: Context, previous: BackupTarget?, input: TargetInput, path: FolderPath): List<String> {
        val values = input.settings(previousSettings(context, previous, input))
        val names = requireNotNull(input.provider.directories).children(values, path)
        if (previous != null) checkRevision(context, previous)
        return names.sortedWith(String.CASE_INSENSITIVE_ORDER)
    }

    /** Test first. Failed checks, cancelled screens and stale editors leave the old destination intact. */
    suspend fun submit(context: Context, previous: BackupTarget?, input: TargetInput, save: Boolean): BackupTarget? {
        val old = previousSettings(context, previous, input)
        val values = input.settings(old)
        val tree = values.textOrNull("tree")?.toUri()
        try {
            if (tree != null) context.contentResolver.takePersistableUriPermission(tree, BackupPlan.GRANT)
            val access = if (BackupCapability.CHECK in input.provider.capabilities) {
                input.provider.open(context, values).checkFolder()
            } else FolderAccess()
            if (!save && !access.canCreate) throw ReadOnlyDestination()
            if (!save) return null
            val label = input.name.trim().ifEmpty {
                if (tree == null) input.folder.toHttpUrl().host else safFolderName(context, tree)
            }
            require(label.isNotBlank())
            val task = currentCoroutineContext()
            return synchronized(BackupPlan) {
                task.ensureActive()
                if (!access.canCreate && previous != null && BackupPlan.references(context, previous.id)) {
                    throw ReadOnlyDestination()
                }
                val rows = records(context)
                if (previous != null) {
                    rows.current(previous)
                    if (previous.owner != null) check(Outbox.repository(context).owner == previous.owner)
                }
                val record = row(input.provider, label, values, previous?.owner, previous?.id ?: UUID.randomUUID().toString())
                    .put("canCreate", access.canCreate).put("canDelete", access.canDelete)
                val target = record.summary()
                write(context, if (previous == null) rows + record else rows.map {
                    if (it.getString("id") == previous.id) record else it
                })
                old?.textOrNull("tree")?.let { BackupPlan.releaseUnused(context, it.toUri()) }
                target
            }
        } finally {
            if (tree != null) BackupPlan.releaseUnused(context, tree)
        }
    }

    fun remove(context: Context, target: BackupTarget) = synchronized(BackupPlan) {
        // Checking references may import another legacy plan into the catalog.
        check(!BackupPlan.references(context, target.id))
        val rows = records(context)
        val record = rows.current(target)
        if (target.owner != null) check(Outbox.repository(context).owner == target.owner)
        write(context, rows.filterNot { it === record })
        record.getJSONObject("settings").textOrNull("tree")?.let { BackupPlan.releaseUnused(context, it.toUri()) }
        Unit
    }

    /** Repeating a migration after interruption reuses the same row. Never merge different secrets. */
    fun adopt(context: Context, plan: JSONObject): BackupTarget = synchronized(BackupPlan) {
        val dav = plan.optJSONObject("dav")
        val owner = plan.textOrNull("owner")
        require((dav == null) != plan.isNull("tree"))
        val values = dav ?: JSONObject().put("tree", plan.getString("tree"))
        val rows = records(context)
        val same = rows.firstOrNull {
            val existing = it.getJSONObject("settings")
            (it.isNull("owner") || it.textOrNull("owner") == owner) &&
                if (dav == null) existing.textOrNull("tree") == values.getString("tree")
                else listOf("url", "user", "password").all { field -> existing.textOrNull(field) == dav.getString(field) }
        }
        if (same != null) return@synchronized same.summary()
        val provider = when {
            dav == null -> BackupProviders.folder
            "/remote.php/dav/files/" in dav.getString("url").toHttpUrl().encodedPath -> BackupProviders.nextcloud
            else -> BackupProviders.webDav
        }
        val label = dav?.let { BackupDav.from(it).root.host } ?: values.getString("tree").toUri().let {
            it.lastPathSegment?.substringAfterLast(':')?.takeIf(String::isNotBlank) ?: it.authority.orEmpty()
        }
        val record = row(provider, label, values, owner, UUID.randomUUID().toString())
        write(context, rows + record)
        record.summary()
    }
}
