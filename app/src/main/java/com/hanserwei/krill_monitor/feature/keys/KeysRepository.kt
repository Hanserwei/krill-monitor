package com.hanserwei.krill_monitor.feature.keys

import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillResult
import com.hanserwei.krill_monitor.core.network.AccountClient
import com.hanserwei.krill_monitor.core.network.RequestCache
import com.hanserwei.krill_monitor.core.network.asObject
import com.hanserwei.krill_monitor.core.network.text
import com.hanserwei.krill_monitor.core.security.LocalKeyVault
import com.hanserwei.krill_monitor.core.security.PendingKey
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal data class IssuedKey(val key: ApiKey, val created: Boolean)

internal sealed interface Issuance {
    data object Idle : Issuance
    data object Sending : Issuance
    data object Uncertain : Issuance
    data class RetrySave(val issued: IssuedKey) : Issuance
}

private const val TOKENS = "/api/tokens"
private class Received(val item: ApiKey, val token: String)

private fun nameBody(name: String?) = buildJsonObject { put("name", nullableText(name)) }

internal fun KrillError.definiteRejection() =
    this is KrillError.RateLimited || this is KrillError.Http && status in 400..499 && status != 408

/** One instance per verified login. Reads share endpoint cooldowns with the analytics filter. */
internal class KeysRepository(private val account: AccountClient, clock: TimeSource) {
    private val catalog = RequestCache<List<ApiKey>>(5.minutes, clock)
    private val usage = RequestCache<Map<Long, KeyUsage>>(Duration.ZERO, clock)
    private val providers = RequestCache<List<KeyChannel>>(5.minutes, clock)
    private val selections = RequestCache<Set<Long>>(Duration.ZERO, clock)
    private val daily = RequestCache<List<SubscriptionDay>>(Duration.ZERO, clock)
    private val creation = RequestCache<IssuedKey>(Duration.ZERO, clock)
    private val rotation = RequestCache<IssuedKey>(Duration.ZERO, clock)
    private val writes = Mutex()
    private val operation = MutableStateFlow<Issuance>(Issuance.Idle)
    val issuance = operation.asStateFlow()
    @Volatile private var closed = false
    private var pending: PendingKey? = null
    private val current get() = !closed && account.isCurrent
    private val changed = MutableStateFlow(0)
    val revision = changed.asStateFlow()

    @Synchronized
    fun clear() {
        closed = true
        listOf(catalog, usage, providers, selections, daily, creation, rotation).forEach { it.clear() }
        pending?.close()
        pending = null
        operation.value = Issuance.Idle
    }

    suspend fun list(refresh: Boolean = false, manual: Boolean = false): KrillResult<List<ApiKey>> {
        if (!current) return KrillResult.Failure(KrillError.Unauthorized)
        val confirm = manual && operation.value == Issuance.Uncertain
        val result = catalog.get(refresh || manual) { account.get(TOKENS, decode = ::keyList) }
        if (confirm && result is KrillResult.Success) operation.compareAndSet(Issuance.Uncertain, Issuance.Idle)
        return result
    }

    suspend fun usage(window: KeyWindow) = usage.get(key = window) {
        account.postOnce("/api/request-logs/token-usage", buildJsonObject { put("window", window.wire) }, decode = ::keyUsage)
    }

    suspend fun dailyConsumption() = daily.get {
        account.get("/api/subscription/daily-quota/active", decode = ::subscriptionDays)
    }

    suspend fun settings(item: ApiKey, new: Boolean, refresh: Boolean = false): KrillResult<KeySettings> = coroutineScope {
        val channels = async { providers.get(refresh) { account.get("/api/my/channels", decode = ::channels) } }
        val selection = if (new) KrillResult.Success(emptySet()) else selections.get(key = item.id) {
            account.get("$TOKENS/${item.id}/channels", decode = ::channelIds)
        }
        val options = channels.await()
        if (!current) return@coroutineScope KrillResult.Failure(KrillError.Unauthorized)
        if (options is KrillResult.Failure) return@coroutineScope options
        if (selection is KrillResult.Failure) return@coroutineScope selection
        val directory = (options as KrillResult.Success).value
        KrillResult.Success(KeySettings(item, directory, (selection as KrillResult.Success).value))
    }

    suspend fun save(draft: KeyDraft, saveDefaults: Boolean) = write {
        if (draft.settings.key.revoked || !draft.valid) return@write KrillResult.Failure(KrillError.InvalidInput)
        for ((path, body) in draft.updates(saveDefaults)) {
            val result = account.put(path, body)
            if (result is KrillResult.Failure) return@write result
        }
        KrillResult.Success(Unit)
    }

    suspend fun rename(item: ApiKey, name: String) = write {
        account.put("$TOKENS/${item.id}", nameBody(name))
    }

    suspend fun delete(item: ApiKey, permanent: Boolean, vault: LocalKeyVault) = write {
        val path = "$TOKENS/${item.id}" + if (permanent) "/destroy" else ""
        when (val result = account.delete(path)) {
            is KrillResult.Failure -> result
            is KrillResult.Success -> {
                synchronized(this) {
                    if ((operation.value as? Issuance.RetrySave)?.issued?.key?.id == item.id) {
                        pending?.close()
                        pending = null
                        operation.value = Issuance.Idle
                    }
                }
                vault.remove(item.id, account.boundSession)
            }
        }
    }

    suspend fun create(name: String, vault: LocalKeyVault) = write(issuing = true) { creation.get { issue(name, null, vault) } }
    suspend fun rotate(item: ApiKey, vault: LocalKeyVault) = write(issuing = true) { rotation.get { issue(null, item, vault) } }

    private suspend fun issue(name: String?, old: ApiKey?, vault: LocalKeyVault): KrillResult<IssuedKey> {
        if (old?.revoked == true || !operation.compareAndSet(Issuance.Idle, Issuance.Sending)) {
            return KrillResult.Failure(KrillError.InvalidInput)
        }
        val owner = account.boundSession
        val moved = if (old == null) false else when (val move = vault.beginRotation(old.id, owner)) {
            is KrillResult.Success -> move.value
            is KrillResult.Failure -> {
                operation.value = Issuance.Idle
                return move
            }
        }
        val path = if (old == null) TOKENS else "$TOKENS/${old.id}/rotate"
        val response = account.postOnce(path, if (old == null) nameBody(name) else null) { data ->
            val root = data.asObject()
            val item = requireNotNull(root["item"]).asObject().apiKey()
            require(old == null || item.id == old.id)
            Received(item, requireNotNull(root.text("token")))
        }
        return when (response) {
            is KrillResult.Failure -> {
                if (response.error.definiteRejection()) {
                    if (moved && old != null) vault.undoRotation(old.id, owner)
                    operation.value = Issuance.Idle
                } else if (current) operation.value = Issuance.Uncertain
                response
            }
            is KrillResult.Success -> {
                val received = response.value
                val issued = IssuedKey(received.item, old == null)
                val buffer = withContext(Dispatchers.Default) {
                    PendingKey(owner, issued.key.id, received.token)
                }
                synchronized(this) {
                    if (!current) {
                        buffer.close()
                        return KrillResult.Failure(KrillError.Unauthorized)
                    }
                    pending = buffer
                }
                persist(issued, vault)
            }
        }
    }

    suspend fun retrySave(vault: LocalKeyVault): KrillResult<IssuedKey> = write {
        val retry = operation.value as? Issuance.RetrySave ?: return@write KrillResult.Failure(KrillError.InvalidInput)
        operation.value = Issuance.Sending
        persist(retry.issued, vault)
    }

    private suspend fun persist(issued: IssuedKey, vault: LocalKeyVault): KrillResult<IssuedKey> {
        val buffer = synchronized(this) { pending } ?: return KrillResult.Failure(KrillError.Unauthorized)
        val result = try {
            buffer.saveTo(vault)
        } catch (_: CancellationException) {
            // The activity may have locked while the one-time response was in flight.
            KrillResult.Failure(KrillError.VaultUnavailable)
        }
        return synchronized(this) {
            if (buffer !== pending || !current) return KrillResult.Failure(KrillError.Unauthorized)
            when (result) {
                is KrillResult.Success -> {
                    buffer.close()
                    pending = null
                    operation.value = Issuance.Idle
                    KrillResult.Success(issued)
                }
                is KrillResult.Failure -> {
                    operation.value = Issuance.RetrySave(issued)
                    result
                }
            }
        }
    }

    private suspend fun <T> write(issuing: Boolean = false, submit: suspend () -> KrillResult<T>): KrillResult<T> {
        currentCoroutineContext().ensureActive()
        if (!current) return KrillResult.Failure(KrillError.Unauthorized)
        if (!writes.tryLock()) return KrillResult.Failure(KrillError.InvalidInput)
        try {
            if (operation.value == Issuance.Uncertain || issuing && operation.value != Issuance.Idle) {
                return KrillResult.Failure(KrillError.InvalidInput)
            }
            // Navigation must not discard a one-time response. AccountClient still verifies the
            // login snapshot and the transport timeout still applies. Never launch a second POST.
            return withContext(NonCancellable) {
                try {
                    submit()
                } finally {
                    catalog.invalidate()
                    changed.update { it + 1 }
                }
            }
        } finally {
            writes.unlock()
        }
    }
}
