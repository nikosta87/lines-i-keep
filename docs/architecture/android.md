# Android architecture

Lines I Keep uses the namespace and release application ID `app.linesikeep.android`. The development build adds `.debug`. Derive Android actions and file provider authorities from the installed application ID. Keep existing private storage keys and pending media identifiers stable. The Journiv transport, API headers, server import formats and identifiers belong to the optional integration.

| Responsibility | Implementation |
| --- | --- |
| App window, tabs, overlays, back navigation and context-dependent primary actions | [MainActivity.kt](../../app/src/main/java/app/linesikeep/android/MainActivity.kt) |
| Active operations, workspace, editor session, errors and recovery | [JournalModel.kt](../../app/src/main/java/app/linesikeep/android/JournalModel.kt) |
| Domain models, JSON mapping, API calls, local files and device diary | [JournalData.kt](../../app/src/main/java/app/linesikeep/android/JournalData.kt) |
| HTTP connections, timeouts and local network destinations | [JournalTransport.kt](../../app/src/main/java/app/linesikeep/android/JournalTransport.kt) |
| Account session lifecycle and token refresh | [AccountSessions.kt](../../app/src/main/java/app/linesikeep/android/AccountSessions.kt) |
| Encrypted read cache, additional associations used by search, and drafts | [ReadCache.kt](../../app/src/main/java/app/linesikeep/android/ReadCache.kt) · [OfflineMemberships.kt](../../app/src/main/java/app/linesikeep/android/OfflineMemberships.kt) · [DraftShelf.kt](../../app/src/main/java/app/linesikeep/android/DraftShelf.kt) |

## Storage boundaries

The device diary, draft and recovery records, reading cache, account session, voice recovery metadata and transfer receipts use AES-GCM through Android Keystore. The [device diary tests](../../app/src/androidTest/java/app/linesikeep/android/DeviceDiaryTest.kt) cover reopen, nonce changes and authenticated decryption failure after a modified write. Device authentication gates the UI when enabled. The keys remain usable for background work.

[Private media](../../app/src/main/java/app/linesikeep/android/PrivateMedia.kt) uses authenticated streaming encryption with a per-file key wrapped by Android Keystore. [Voice recovery](../../app/src/main/java/app/linesikeep/android/VoiceCheckpoint.kt) encrypts periodic checkpoints. The recorder, playback and decoder use anonymous descriptors. External camera apps write to a scoped cache file until the result is imported or cancelled. See [backup and recovery](../features/backups.md). The [manifest](../../app/src/main/AndroidManifest.xml) disables Auto Backup and [extraction rules](../../app/src/main/res/xml/data_extraction_rules.xml) exclude private files and preferences from cloud backup and device transfer. A copy of the encrypted diary file alone cannot restore the diary on a different device.

## Accounts and network

Switching accounts invalidates the previous session. Keep related reads in the same account context. When changing this code, check whether a late response could update the UI or a local file after sign-out or a new sign-in.

If a create or upload request ends without a clear response, the server may already have processed it. The app records the pending operation and reconciles it with the server. Preserve this recovery path across process restarts. Explicit HTTP connections on a LAN go through the shared transport's local address check. [Pending transfers](../../app/src/main/java/app/linesikeep/android/PendingPost.kt) · [Transport tests](../../app/src/test/java/app/linesikeep/android/JournalTransportTest.kt)

[Local network access](../../app/src/main/java/app/linesikeep/android/LocalNetworkAccess.kt) checks Android 17’s runtime permission at the point of use. Check mDNS names before lookup, IP literals even when OkHttp skips DNS, and hostnames against their current DNS answers. Same-device loopback stays usable. The system network policy still denies cleartext by default. Only the internal routing name is exempt. For HTTP, require explicit opt-in, validate every address and pin the results to a single direct call with the original Host header. Keep HTTPS hostnames, certificate checks and SNI intact.

A missing permission is a recoverable connection failure. The read cache carries that reason in memory only. Only a user action can launch the system dialog. On a successful refresh after restoring access, retry waiting sends under the same lock, account and ticket checks as the durable worker. Keep the existing worker scheduled in case the app exits. Never enqueue private drafts.

[Server addresses](../../app/src/main/java/app/linesikeep/android/ServerAddresses.kt) belong to the encrypted account session. Older sessions contain only the original server base. Keep the saved owner unchanged when editing a rule so pending work, drafts and the read cache retain their identity. Use the same lock order as token rotation. Public share links use the external address.

[Wi-Fi routing](../../app/src/main/java/app/linesikeep/android/WifiRouting.kt) checks the active default network on each request. Internal requests require an exact SSID match on a non-VPN Wi-Fi network. Bind DNS and sockets to that network and recheck the route before sending. Keep the original API suffix, including signed queries, when the two bases have different paths. Never replay a failed request against the other address. An unknown SSID selects the external HTTPS address. Do not retain the last SSID for background jobs. [Android Wi-Fi information](https://developer.android.com/reference/android/net/wifi/WifiInfo) · [Routing tests](../../app/src/test/java/app/linesikeep/android/ServerAddressesTest.kt)

When changing an API call, check the route the client actually uses and the server logic behind it. The upstream project also documents architecture, API contracts and test procedures separately. [Server routes](https://github.com/journiv/journiv-app/tree/c5ea6b171db2b9cc5f97c353766adea5801f43d2/app/api/v1/endpoints) · [Upstream architecture](https://github.com/journiv/journiv-app/blob/c5ea6b171db2b9cc5f97c353766adea5801f43d2/frontend/docs/architecture/frontend.md)

Connection errors identify the failing hop when the response provides enough evidence. An HTTP redirect or HTML page returned to an Android API call points to the configured Journiv address. A nested Immich status reported by Journiv describes the server-to-Immich request instead. The UI can suggest checking proxy authentication in either case. It does not display redirect URLs, raw integration errors or submitted credentials. Upload diagnostics show the server's reported size limit when available and otherwise point to both the instance and proxy limits. [Connection diagnostics](../../app/src/main/java/app/linesikeep/android/ConnectionDiagnostics.kt) · [Regression tests](../../app/src/test/java/app/linesikeep/android/ConnectionDiagnosticsTest.kt)

## Delivery after connectivity changes

[Outbox](../../app/src/main/java/app/linesikeep/android/Outbox.kt) stores the worker ticket before the draft commit under one lock. Android 9 and newer use a network request that can match a VPN or private Wi-Fi without requiring internet validation. Android 12 and newer request expedited work with normal scheduling when quota is exhausted. An offline save queues without opening a socket. Network availability alone does not establish that the server is reachable.

Reconcile an uncertain POST using its stored fingerprint and known IDs. A wrapped socket EOF can be retried. Certificate validation failures and ambiguous Immich imports require review. Recheck the read cache after a worker delivery or a new default network, even when both networks select the same address. On cold start or refresh, resubmit only current waiting tickets under the worker lock.
