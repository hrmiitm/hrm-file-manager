package com.hrm.filemanager.mcp

import com.hrm.filemanager.data.repository.RecycleBinManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.locks.ReentrantLock

enum class FileAccess { OFF, READ, CHANGE }

/** When the user is asked on the phone before an agent does something. */
enum class AskMode { NEVER, RISKY, ALWAYS }

data class AgentSettings(
    val seeScreen: Boolean = false,
    val controlPhone: Boolean = false,
    val files: FileAccess = FileAccess.OFF,
    val ask: AskMode = AskMode.RISKY,
    /** The user's own choices; everything else follows [BlockedApps]. */
    val blockedApps: Set<String> = emptySet(),
    val allowedApps: Set<String> = emptySet()
)

/** An agent the user has added. Its token is only kept as a hash. A view-only agent can change nothing. */
data class Agent(val id: String, val name: String, val viewOnly: Boolean, val tokenHash: String, val created: Long)

/** Asks the user on the phone. Returns false when they refuse, do not answer in time, or cannot be asked. */
fun interface Approver {
    fun ask(question: String): Boolean
}

/**
 * The user's side of agent access: the on/off state, the switches, the agents and their tokens.
 * Access is never switched on by itself: [isOn] is false in every new process.
 */
class AgentAccess(
    private val dir: File,
    val phone: PhoneController,
    private val approver: Approver,
    val recycleBin: RecycleBinManager = RecycleBinManager(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val writeLog: (description: String, details: String, success: Boolean) -> Unit
) {
    /** [token] can only be read here. [setupCode] opens the setup page that shows it, for [SETUP_MINUTES] minutes. */
    class NewAgent(val agent: Agent, val token: String, val setupCode: String)

    sealed interface SignIn {
        data class Ok(val agent: Agent) : SignIn
        data object Wrong : SignIn
        data object LockedOut : SignIn
    }

    companion object {
        const val MAX_WRONG_TOKENS = 10
        const val LOCK_OUT_MS = 60_000L
        const val SETUP_MINUTES = 10
        private const val CODE_LETTERS = "abcdefghjkmnpqrstuvwxyz23456789"
        private const val FILE_NAME = "agent_access.json"
        /** About what a notification shows. */
        private const val MAX_QUESTION = 700
        /** Characters that move or reorder text, which could hide a part of a question. */
        private val LAYOUT = Regex("[\\s\\p{Z}\\p{Cc}\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069]+")
    }

    private val _settings = MutableStateFlow(AgentSettings())
    val settings: StateFlow<AgentSettings> = _settings.asStateFlow()

    private val _agents = MutableStateFlow<List<Agent>>(emptyList())
    val agents: StateFlow<List<Agent>> = _agents.asStateFlow()

    private val _isOn = MutableStateFlow(false)
    val isOn: StateFlow<Boolean> = _isOn.asStateFlow()

    /** The agent that made the latest call, and when. */
    private val _lastCall = MutableStateFlow<Pair<Agent, Long>?>(null)
    val lastCall: StateFlow<Pair<Agent, Long>?> = _lastCall.asStateFlow()

    /** Counts how often everything was stopped, so that what began before does not go on after the next start. */
    @Volatile
    var stops = 0
        private set

    private val stopListeners = CopyOnWriteArrayList<(agentId: String?) -> Unit>()
    private var setup: Pair<NewAgent, Long>? = null
    private val wrongTokens = HashMap<String, Pair<Int, Long>>() // address -> count, time of the last one

    // Writing the history rewrites a file, which the agent should not have to wait for.
    private val logWriter = Executors.newSingleThreadExecutor { Thread(it, "HrmAgentLog").apply { isDaemon = true } }

    /**
     * Held while an agent acts on the phone and while the user is being asked something, so that no agent
     * can touch the question.
     */
    val phoneLock = ReentrantLock(true)

    @Volatile
    var isAsking = false
        private set

    init {
        load()
    }

    /** Puts a question to the user on the phone and waits for the answer. */
    fun ask(question: String) {
        val shown = question.replace(LAYOUT, " ")
        if (shown.length > MAX_QUESTION) {
            throw ToolException("The user has to allow this, but it is too long for one question. Send fewer steps at once.")
        }
        phoneLock.lockInterruptibly()
        try {
            isAsking = true
            if (!approver.ask(shown)) {
                throw ToolException("The user did not allow this on the phone. Ask them before trying again.")
            }
        } finally {
            isAsking = false
            phoneLock.unlock()
        }
    }

    fun start() {
        _isOn.value = true
    }

    /** Ends every running call and link at once. */
    fun stop() {
        _isOn.value = false
        stops++
        endSetup()
        _lastCall.value = null
        stopListeners.forEach { it(null) }
        phone.release()
    }

    /** Called with the id of an agent that was removed, or null when all of them have to stop. */
    fun onStop(listener: (agentId: String?) -> Unit) {
        stopListeners.add(listener)
    }

    fun removeOnStop(listener: (agentId: String?) -> Unit) {
        stopListeners.remove(listener)
    }

    @Synchronized
    fun addAgent(name: String, viewOnly: Boolean): NewAgent {
        val token = randomToken()
        val agent = Agent(UUID.randomUUID().toString(), name.trim().take(40).ifEmpty { "Agent" }, viewOnly, sha256(token), clock())
        _agents.value += agent
        save()
        val random = SecureRandom()
        val code = String(CharArray(8) { CODE_LETTERS[random.nextInt(CODE_LETTERS.length)] })
        return NewAgent(agent, token, code).also { setup = it to clock() }
    }

    @Synchronized
    fun endSetup() {
        setup = null
    }

    /** The token of the agent that was just added, for someone who knows its code. Wrong codes count as wrong tokens. */
    @Synchronized
    fun setupToken(code: String, address: String): String? {
        val now = clock()
        if (wrongCount(address, now) >= MAX_WRONG_TOKENS) return null
        val new = setup?.takeIf { now - it.second < SETUP_MINUTES * 60_000L }?.first
        if (new != null && MessageDigest.isEqual(code.toByteArray(), new.setupCode.toByteArray())) return new.token
        wrongTokens[address] = wrongCount(address, now) + 1 to now
        return null
    }

    private fun wrongCount(address: String, now: Long): Int {
        wrongTokens.values.removeAll { now - it.second > LOCK_OUT_MS }
        return wrongTokens[address]?.first ?: 0
    }

    @Synchronized
    fun removeAgent(id: String) {
        _agents.value = _agents.value.filter { it.id != id }
        save()
        if (_lastCall.value?.first?.id == id) _lastCall.value = null
        stopListeners.forEach { it(id) }
    }

    @Synchronized
    fun update(change: (AgentSettings) -> AgentSettings) {
        val old = _settings.value
        var new = change(old)
        // Controlling needs seeing: turning control on turns seeing on, turning seeing off turns control off.
        if (new.controlPhone && !new.seeScreen) {
            new = if (old.controlPhone) new.copy(controlPhone = false) else new.copy(seeScreen = true)
        }
        _settings.value = new
        save()
    }

    fun isBlocked(packageName: String, label: String): Boolean = when {
        BlockedApps.isAlwaysBlocked(packageName) -> true
        packageName in settings.value.allowedApps -> false
        packageName in settings.value.blockedApps -> true
        else -> BlockedApps.isBlockedByDefault(packageName, label)
    }

    fun setBlocked(packageName: String, blocked: Boolean) = update {
        if (blocked) it.copy(blockedApps = it.blockedApps + packageName, allowedApps = it.allowedApps - packageName)
        else it.copy(allowedApps = it.allowedApps + packageName, blockedApps = it.blockedApps - packageName)
    }

    @Synchronized
    fun signIn(authorization: String?, address: String): SignIn {
        val now = clock()
        val wrong = wrongCount(address, now)
        if (wrong >= MAX_WRONG_TOKENS) return SignIn.LockedOut

        val given = authorization?.takeIf { it.startsWith("Bearer ", ignoreCase = true) }?.substring(7)?.trim()
            ?: return SignIn.Wrong // No token at all is not a guess.
        val hash = sha256(given).toByteArray()
        var found: Agent? = null
        for (agent in _agents.value) if (MessageDigest.isEqual(hash, agent.tokenHash.toByteArray())) found = agent
        if (found == null) {
            wrongTokens[address] = wrong + 1 to now
            return SignIn.Wrong
        }
        wrongTokens.remove(address)
        return SignIn.Ok(found)
    }

    fun seen(agent: Agent) {
        _lastCall.value = agent to clock()
    }

    fun log(description: String, details: String, success: Boolean) {
        logWriter.execute { writeLog(description, details, success) }
    }

    private fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun load() {
        try {
            val file = File(dir, FILE_NAME)
            if (!file.exists()) return
            val json = JSONObject(file.readText())
            _settings.value = AgentSettings(
                seeScreen = json.optBoolean("seeScreen"),
                controlPhone = json.optBoolean("controlPhone"),
                files = FileAccess.valueOf(json.optString("files", FileAccess.OFF.name)),
                ask = AskMode.valueOf(json.optString("ask", AskMode.RISKY.name)),
                blockedApps = json.optJSONArray("blockedApps").strings().toSet(),
                allowedApps = json.optJSONArray("allowedApps").strings().toSet()
            )
            _agents.value = json.optJSONArray("agents").objects().map {
                Agent(it.getString("id"), it.getString("name"), it.getBoolean("viewOnly"), it.getString("tokenHash"), it.optLong("created"))
            }
        } catch (e: Exception) {
            e.printStackTrace() // Falls back to everything off.
        }
    }

    private fun save() {
        val s = _settings.value
        val agents = JSONArray()
        for (a in _agents.value) {
            agents.put(
                JSONObject().put("id", a.id).put("name", a.name).put("viewOnly", a.viewOnly)
                    .put("tokenHash", a.tokenHash).put("created", a.created)
            )
        }
        val json = JSONObject()
            .put("agents", agents)
            .put("seeScreen", s.seeScreen)
            .put("controlPhone", s.controlPhone)
            .put("files", s.files.name)
            .put("ask", s.ask.name)
            .put("blockedApps", JSONArray(s.blockedApps))
            .put("allowedApps", JSONArray(s.allowedApps))
        try {
            val file = File(dir, FILE_NAME)
            val tmp = File(dir, "$FILE_NAME.tmp")
            tmp.writeText(json.toString())
            if (file.exists()) file.delete()
            tmp.renameTo(file)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}

/** 256 random bits in characters that are safe in headers, URLs and shells. */
internal fun randomToken(): String =
    Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32).also { SecureRandom().nextBytes(it) })
