package com.luma.vpn.data

import android.content.Context
import com.luma.vpn.core.LinkParser
import com.luma.vpn.core.LinkParseException
import com.luma.vpn.core.SingBoxConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * Single source of truth. Stores profiles, subscriptions and UI settings in one JSON file.
 * All subscription update paths (startup, network, periodic worker, manual button) go through here.
 */
class AppRepository(context: Context, private val fetcher: SubscriptionFetcher = SubscriptionFetcher()) {
    private val appContext = context.applicationContext
    private val stateFile = File(appContext.filesDir, "app_state.json")
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
    }
    private val mutex = Mutex()
    private val refreshAllMutex = Mutex()

    private val _state = MutableStateFlow(loadState())
    val state: StateFlow<AppState> = _state.asStateFlow()

    // ------------------------------------------------------------------
    // Simple settings
    // ------------------------------------------------------------------

    suspend fun setTheme(theme: ThemeMode) {
        mutex.withLock {
            val next = _state.value.copy(theme = theme)
            _state.value = next
            persist(next)
        }
    }

    suspend fun selectProfile(id: String) {
        mutex.withLock {
            if (_state.value.profiles.none { it.id == id }) return@withLock
            val next = _state.value.copy(selectedProfileId = id)
            _state.value = next
            persist(next)
        }
    }

    suspend fun setAppRouting(mode: AppRoutingMode, packages: List<String>) {
        mutex.withLock {
            val next = _state.value.copy(
                appRoutingMode = mode,
                appRoutingPackages = packages.distinct(),
            )
            _state.value = next
            persist(next)
        }
    }

    // ------------------------------------------------------------------
    // Import: link, raw config, QR/clipboard text, subscription URL
    // ------------------------------------------------------------------

    suspend fun importText(input: String): ImportOutcome {
        val trimmed = input.trim().removePrefix("\uFEFF")
        if (trimmed.isEmpty()) return ImportOutcome(false, "Текст пустой")

        return try {
            if (LinkParser.isSubscriptionUrl(trimmed)) {
                val url = SubscriptionCodec.normalizeSubscriptionUrl(trimmed)
                addOrUpdateSubscription(url)
            } else {
                addStandaloneLinks(trimmed)
            }
        } catch (e: LinkParseException) {
            ImportOutcome(false, e.message ?: "Не удалось распознать ссылку")
        } catch (e: Exception) {
            ImportOutcome(false, e.message?.ifBlank { "Не удалось добавить профиль" } ?: "Не удалось добавить профиль")
        }
    }

    private suspend fun addStandaloneLinks(text: String): ImportOutcome {
        val links = LinkParser.extractLinks(text).distinct()
        if (links.isEmpty()) return ImportOutcome(false, "В тексте нет ссылок на профили")

        val added = mutableListOf<VpnProfile>()
        val errors = mutableListOf<String>()
        var duplicate = false

        mutex.withLock {
            val current = _state.value
            val standaloneByRaw = current.profiles.filter { it.subscriptionId == null }.associateBy { it.rawLink }
            val newProfiles = current.profiles.toMutableList()
            for (link in links) {
                if (standaloneByRaw.containsKey(link)) {
                    duplicate = true
                    continue
                }
                try {
                    val profile = LinkParser.parseLink(link, UUID.randomUUID().toString())
                    newProfiles.add(profile)
                    added.add(profile)
                } catch (e: LinkParseException) {
                    errors.add(e.message ?: "Ссылка не поддерживается")
                }
            }
            if (added.isNotEmpty()) {
                val next = current.copy(
                    profiles = newProfiles,
                    selectedProfileId = added.first().id,
                )
                _state.value = next
                persist(next)
            }
        }

        if (added.isEmpty()) {
            if (duplicate) return ImportOutcome(false, "Такой профиль уже есть в списке")
            return ImportOutcome(false, errors.firstOrNull() ?: "Не удалось добавить профиль")
        }

        val first = added.first().id
        val message = buildString {
            append(if (added.size == 1) "Профиль добавлен" else "Добавлено профилей: ${added.size}")
            if (errors.isNotEmpty()) append(". Не поддержано: ${errors.size} (${errors.first()})")
            else if (duplicate) append(". Дубликаты пропущены")
        }
        return ImportOutcome(true, message, firstProfileId = first)
    }

    // ------------------------------------------------------------------
    // Subscriptions
    // ------------------------------------------------------------------

    suspend fun addOrUpdateSubscription(urlInput: String): ImportOutcome {
        val url = try {
            SubscriptionCodec.normalizeSubscriptionUrl(urlInput)
        } catch (e: LinkParseException) {
            return ImportOutcome(false, e.message ?: "Некорректная ссылка подписки")
        }

        val existing = _state.value.subscriptions.firstOrNull { it.url == url }
        val fetched: FetchedSubscription = try {
            withContext(Dispatchers.IO) { fetcher.fetch(url) }
        } catch (e: Exception) {
            val message = SubscriptionFetcher.describeError(e)
            if (existing == null) {
                val sub = Subscription(
                    id = UUID.randomUUID().toString(),
                    name = SubscriptionCodec.initialSubscriptionName(url),
                    url = url,
                    lastError = message,
                )
                mutex.withLock {
                    val current = _state.value
                    if (current.subscriptions.any { it.url == url }) return@withLock
                    val next = current.copy(subscriptions = current.subscriptions + sub)
                    _state.value = next
                    persist(next)
                }
                return ImportOutcome(false, "Подписка сохранена, но не загрузилась: $message", subscriptionId = sub.id)
            }
            setSubscriptionError(existing.id, message)
            return ImportOutcome(false, "Не удалось обновить подписку: $message", subscriptionId = existing.id)
        }

        return mutex.withLock {
            val current = _state.value
            val sub = current.subscription(existing?.id) ?: current.subscriptions.firstOrNull { it.url == url }
            val subId = sub?.id ?: UUID.randomUUID().toString()
            val initialName = sub?.name?.takeIf { sub.lastUpdated == 0L && sub.lastError != null }
                ?: fetched.meta.title
                ?: existing?.name
                ?: SubscriptionCodec.initialSubscriptionName(url)
            val merge = mergeFetchedLocked(current, subId, initialName, url, fetched)
            if (!merge.ok) {
                _state.value = merge.state
                persist(merge.state)
                return@withLock ImportOutcome(false, merge.message, subscriptionId = subId)
            }
            // Newly added or explicitly re-imported subscription becomes active.
            val selected = merge.addedOrUpdatedProfiles.firstOrNull()?.id ?: merge.state.selectedProfileId
            val next = merge.state.copy(selectedProfileId = selected)
            _state.value = next
            persist(next)
            ImportOutcome(
                ok = true,
                message = "Подписка «${next.subscription(subId)?.name ?: initialName}»: ${merge.message}",
                firstProfileId = selected,
                subscriptionId = subId,
            )
        }
    }

    suspend fun refreshSubscription(id: String, force: Boolean = true): RefreshOutcome {
        val sub = _state.value.subscription(id)
            ?: return RefreshOutcome(false, "Подписка не найдена")
        if (!force && !isStale(sub)) {
            return RefreshOutcome(true, "Подписка ещё свежая", changed = false, subscriptionId = id)
        }

        val fetched = try {
            withContext(Dispatchers.IO) { fetcher.fetch(sub.url) }
        } catch (e: Exception) {
            val message = SubscriptionFetcher.describeError(e)
            setSubscriptionError(id, message)
            return RefreshOutcome(false, "Не удалось обновить: $message", subscriptionId = id)
        }

        return mutex.withLock {
            val current = _state.value
            val actual = current.subscription(id) ?: return@withLock RefreshOutcome(false, "Подписка удалена", subscriptionId = id)
            val initialName = fetched.meta.title ?: actual.name
            val merge = mergeFetchedLocked(current, id, initialName, actual.url, fetched)
            if (!merge.ok) {
                val failed = merge.state.subscriptions.map {
                    if (it.id == id) it.copy(lastError = merge.message) else it
                }
                val next = merge.state.copy(subscriptions = failed)
                _state.value = next
                persist(next)
                return@withLock RefreshOutcome(false, merge.message, subscriptionId = id)
            }
            _state.value = merge.state
            persist(merge.state)
            RefreshOutcome(true, merge.message, changed = merge.changed, subscriptionId = id)
        }
    }

    /** Updates subscriptions that are due (interval passed), never loaded, or failed last time. */
    suspend fun refreshStale(): RefreshSummary = refreshAllMutex.withLock {
        val now = System.currentTimeMillis()
        val candidates = _state.value.subscriptions.filter { sub ->
            sub.lastError != null || sub.lastUpdated == 0L || isStaleAt(sub, now)
        }
        var updated = 0
        var failed = 0
        val changed = mutableSetOf<String>()
        val messages = mutableListOf<String>()
        for (sub in candidates) {
            val outcome = refreshSubscription(sub.id, force = true)
            if (outcome.ok) {
                updated++
                if (outcome.changed) changed.add(sub.id)
                messages.add("${sub.name}: ${outcome.message}")
            } else {
                failed++
                messages.add("${sub.name}: ${outcome.message}")
            }
        }
        return RefreshSummary(updated, failed, changed, messages)
    }

    private fun isStale(sub: Subscription): Boolean = isStaleAt(sub, System.currentTimeMillis())

    private fun isStaleAt(sub: Subscription, now: Long): Boolean {
        if (sub.lastUpdated <= 0L) return true
        val intervalMs = sub.updateIntervalHours.coerceIn(1, 168) * 60L * 60L * 1000L
        return now - sub.lastUpdated >= intervalMs
    }

    private suspend fun setSubscriptionError(id: String, message: String) {
        mutex.withLock {
            val current = _state.value
            if (current.subscription(id) == null) return@withLock
            val next = current.copy(
                subscriptions = current.subscriptions.map {
                    if (it.id == id) it.copy(lastError = message) else it
                },
            )
            _state.value = next
            persist(next)
        }
    }

    private data class MergeResult(
        val ok: Boolean,
        val state: AppState,
        val message: String,
        val changed: Boolean,
        val addedOrUpdatedProfiles: List<VpnProfile>,
    )

    private fun mergeFetchedLocked(
        current: AppState,
        subId: String,
        name: String,
        url: String,
        fetched: FetchedSubscription,
    ): MergeResult {
        val meta = fetched.meta
        val existingSub = current.subscription(subId)
        val oldProfiles = current.profiles.filter { it.subscriptionId == subId }
        val oldByRaw = oldProfiles.associateBy { it.rawLink }
        val parsed = mutableListOf<VpnProfile>()
        val errors = mutableListOf<String>()
        val seen = mutableSetOf<String>()

        fetched.links.distinct().forEachIndexed { index, rawLink ->
            val link = rawLink.trim()
            if (!seen.add(link)) return@forEachIndexed
            try {
                val existing = oldByRaw[link]
                val id = existing?.id ?: UUID.randomUUID().toString()
                parsed += LinkParser.parseLink(
                    link = link,
                    id = id,
                    subscriptionId = subId,
                    subscriptionName = name,
                    sortIndex = index,
                    fallbackName = existing?.name,
                )
            } catch (e: LinkParseException) {
                errors.add(e.message ?: "Ссылка не поддерживается")
            }
        }

        if (parsed.isEmpty()) {
            val message = if (errors.isNotEmpty()) {
                "В подписке нет поддерживаемых профилей: ${errors.first()}"
            } else {
                "В подписке нет профилей"
            }
            val updatedSub = (existingSub ?: Subscription(id = subId, name = name, url = url)).copy(
                name = name,
                lastError = message,
            )
            val subs = if (existingSub == null) current.subscriptions + updatedSub
            else current.subscriptions.map { if (it.id == subId) updatedSub else it }
            return MergeResult(false, current.copy(subscriptions = subs), message, false, emptyList())
        }

        val oldLinks = oldProfiles.map { it.rawLink }.sorted()
        val newLinks = parsed.map { it.rawLink }.sorted()
        val changed = oldLinks != newLinks || oldProfiles.map { it.name } != parsed.map { it.name } ||
            oldProfiles.map { it.sortIndex } != parsed.map { it.sortIndex }

        val now = System.currentTimeMillis()
        val sub = (existingSub ?: Subscription(id = subId, name = name, url = url)).copy(
            name = name,
            url = url,
            profileIds = parsed.map { it.id },
            lastUpdated = now,
            updateIntervalHours = meta.updateIntervalHours ?: existingSub?.updateIntervalHours ?: 12,
            uploadBytes = meta.uploadBytes ?: existingSub?.uploadBytes ?: 0L,
            downloadBytes = meta.downloadBytes ?: existingSub?.downloadBytes ?: 0L,
            totalBytes = meta.totalBytes ?: existingSub?.totalBytes ?: 0L,
            expireAt = meta.expireAt ?: existingSub?.expireAt ?: 0L,
            supportUrl = meta.supportUrl ?: existingSub?.supportUrl ?: "",
            webPageUrl = meta.webPageUrl ?: existingSub?.webPageUrl ?: "",
            announce = meta.announce ?: existingSub?.announce ?: "",
            lastError = null,
        )

        val subs = if (existingSub == null) current.subscriptions + sub
        else current.subscriptions.map { if (it.id == subId) sub else it }

        val otherProfiles = current.profiles.filter { it.subscriptionId != subId }
        val allProfiles = otherProfiles + parsed

        val selected = current.selectedProfileId
        val selectedWasInThisSub = selected != null && oldProfiles.any { it.id == selected }
        val selectedStillExists = selected != null && allProfiles.any { it.id == selected }
        val newSelected = when {
            selected == null -> parsed.first().id
            !selectedStillExists && selectedWasInThisSub -> parsed.first().id
            !selectedStillExists -> allProfiles.firstOrNull()?.id
            else -> selected
        }

        val message = buildString {
            append(if (parsed.size == 1) "1 профиль" else "профилей: ${parsed.size}")
            if (errors.isNotEmpty()) append(", не поддержано: ${errors.size} (${errors.first()})")
        }
        val next = current.copy(
            profiles = allProfiles,
            subscriptions = subs,
            selectedProfileId = newSelected,
        )
        return MergeResult(true, next, message, changed, parsed)
    }

    // ------------------------------------------------------------------
    // Deletion
    // ------------------------------------------------------------------

    suspend fun deleteProfile(id: String) {
        mutex.withLock {
            val current = _state.value
            val target = current.profiles.firstOrNull { it.id == id } ?: return@withLock
            val profiles = current.profiles.filterNot { it.id == id }
            val subs = current.subscriptions.map { sub ->
                if (sub.id == target.subscriptionId) sub.copy(profileIds = sub.profileIds.filterNot { it == id }) else sub
            }
            val selected = if (current.selectedProfileId == id) profiles.firstOrNull()?.id else current.selectedProfileId
            val next = current.copy(profiles = profiles, subscriptions = subs, selectedProfileId = selected)
            _state.value = next
            persist(next)
        }
    }

    suspend fun deleteSubscription(id: String) {
        mutex.withLock {
            val current = _state.value
            val profiles = current.profiles.filterNot { it.subscriptionId == id }
            val subs = current.subscriptions.filterNot { it.id == id }
            val selected = current.selectedProfileId?.takeIf { sel -> profiles.any { it.id == sel } }
                ?: profiles.firstOrNull()?.id
            val next = current.copy(profiles = profiles, subscriptions = subs, selectedProfileId = selected)
            _state.value = next
            persist(next)
        }
    }

    // ------------------------------------------------------------------
    // VPN config
    // ------------------------------------------------------------------

    suspend fun selectedProfile(): VpnProfile? = _state.value.profile(_state.value.selectedProfileId)

    fun configFor(profile: VpnProfile): String {
        val current = _state.value
        return SingBoxConfig.build(profile, current.appRoutingMode, current.appRoutingPackages)
    }

    fun selectedSubscriptionId(): String? = _state.value.profile(_state.value.selectedProfileId)?.subscriptionId

    // ------------------------------------------------------------------
    // Persistence
    // ------------------------------------------------------------------

    private fun loadState(): AppState {
        return try {
            if (!stateFile.exists()) AppState()
            else json.decodeFromString<AppState>(stateFile.readText())
        } catch (_: Exception) {
            AppState()
        }
    }

    private suspend fun persist(state: AppState) = withContext(Dispatchers.IO) {
        try {
            val tmp = File(stateFile.parentFile, stateFile.name + ".tmp")
            tmp.writeText(json.encodeToString(state))
            if (!tmp.renameTo(stateFile)) {
                stateFile.writeText(json.encodeToString(state))
                tmp.delete()
            }
        } catch (_: Exception) {
            // State is still in memory; next successful save retries.
        }
    }
}
