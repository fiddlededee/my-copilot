// Doc hint: my way to run is
// Doc hint: the best way is to use with some IDE and a hotkey
// Doc hint: my approach for Open-IDE, IntelliJ -- with external tools
// Doc hint: my approach for VS Code -- with VS Code tasks
// Doc hint: I usually place the copilot, Dockerfile and `.env` and dialogue files into project assistant folder
// Doc hint: standard LLM Providers are just for example, you may use any provider supported by Koog
@file:CompilerOptions("-jvm-target", "17")
@file:DependsOn("ru.fiddlededee.mycopilot:my-copilot-models:1.2.2")
@file:DependsOn("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
@file:DependsOn("ai.koog:prompt-executor-dashscope-client-jvm:1.3.0-beta")
@file:DependsOn("ai.koog:prompt-executor-openrouter-client-jvm:1.3.0")
@file:DependsOn("ai.koog:prompt-executor-openai-client-jvm:1.3.0")
@file:DependsOn("ai.koog:agents-core-jvm:1.3.0")
@file:DependsOn("ai.koog:prompt-executor-model-jvm:1.3.0")
@file:DependsOn("ai.koog:prompt-model-jvm:1.3.0")
@file:DependsOn("ai.koog:http-client-ktor-jvm:1.3.0")
@file:DependsOn("ai.koog:agents-features-event-handler-jvm:1.3.0")
@file:DependsOn("org.jsoup:jsoup:1.18.1")
@file:DependsOn("org.angryscan:core-jvm:1.5.1")
@file:DependsOn("io.github.cdimascio:dotenv-kotlin:6.4.1")
@file:DependsOn("org.angryscan:core-jvm:1.5.1")
@file:DependsOn("ai.koog:agents-mcp-jvm:1.3.0-beta")

@file:OptIn(kotlin.time.ExperimentalTime::class)

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.agent.context.AIAgentLLMContext
import ai.koog.agents.core.agent.functionalStrategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.clients.dashscope.DashscopeLLMClient
import ai.koog.prompt.executor.model.PromptExecutor
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpRequestRetry
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.engine.cio.CIO
import ai.koog.http.client.ktor.KtorKoogHttpClient
import ai.koog.prompt.Prompt
import ai.koog.prompt.executor.clients.dashscope.DashscopeClientSettings
import ai.koog.prompt.executor.clients.dashscope.DashscopeModels
import ai.koog.prompt.executor.clients.openai.base.AbstractOpenAILLMClient
import ai.koog.prompt.executor.clients.openai.base.models.OpenAIBaseLLMResponse
import ai.koog.prompt.executor.clients.openai.base.models.OpenAIBaseLLMStreamResponse
import ai.koog.prompt.executor.clients.openrouter.OpenRouterClientSettings
import ai.koog.prompt.executor.clients.openrouter.OpenRouterLLMClient
import ai.koog.prompt.message.Message
import ai.koog.prompt.message.MessagePart
import ai.koog.prompt.streaming.toMessageResponse
import io.github.cdimascio.dotenv.dotenv
import io.ktor.client.plugins.HttpClientPlugin
import io.ktor.client.plugins.sse.SSESession
import io.ktor.client.request.HttpRequestPipeline
import io.ktor.client.statement.HttpResponseContainer
import io.ktor.client.statement.HttpResponsePipeline
import ai.koog.prompt.llm.LLModel

import io.ktor.sse.ServerSentEvent
import io.ktor.util.AttributeKey
import io.ktor.utils.io.InternalAPI
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.angryscan.common.engine.kotlin.IKotlinMatcher
import org.angryscan.common.engine.kotlin.KotlinEngine
import org.angryscan.common.matchers.*
import java.io.File
import kotlin.collections.set
import kotlin.reflect.KClass
import kotlin.reflect.KFunction
import kotlin.reflect.KParameter
import ai.koog.agents.features.eventHandler.feature.EventHandler
import ai.koog.prompt.executor.clients.openrouter.OpenRouterModels
import ai.koog.prompt.llm.LLMCapability
import kotlinx.io.files.Path as KPath
import ai.koog.agents.mcp.McpToolRegistryProvider
import ai.koog.agents.mcp.metadata.McpServerInfo


import ru.fiddlededee.mycopilot.models.ModificationType
import ru.fiddlededee.mycopilot.models.Modification
import ru.fiddlededee.mycopilot.models.ModificationList
import ru.fiddlededee.mycopilot.models.generateSchema
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

val version = "v1.3.1"

data class ProviderTuning(
    val clientClass: KClass<out AbstractOpenAILLMClient<*, *>>,
    val baseUrl: String? = null,
    val chatCompletionsPath: String? = null,
    val requestModifier: (MutableMap<String, JsonElement>) -> Unit = {},
)

data class LLMs(
    val general: String,
    val search: String? = null,
    val vision: String? = null,
    val thinking: Boolean = false
)


// ========== Provider Configuration =============

class ProviderConfig(
    val tuning: ProviderTuning,
    val searchTuning: ProviderTuning = tuning,
    val model: () -> LLModel,
    val searchModel: () -> LLModel = model,
    val imageModel: () -> LLModel = model,
)

// ========== Provider instances =============

val kodikConfig = ProviderConfig(
    tuning = ProviderTuning(
        clientClass = OpenRouterLLMClient::class,
        baseUrl = "https://api.kodikrouter.ru",
        chatCompletionsPath = "v1/chat/completions",
        requestModifier = { map ->
            if (llms().thinking) {
                map["enable_thinking"] = JsonPrimitive(true)
            }
        }
    ),
    searchTuning = ProviderTuning(
        clientClass = OpenRouterLLMClient::class,
        baseUrl = "https://api.kodikrouter.ru",
        chatCompletionsPath = "v1/chat/completions",
        requestModifier = { map ->
            if (llms().thinking) {
                map["enable_thinking"] = JsonPrimitive(true)
            }
            map["plugins"] = JsonArray(
                listOf(JsonObject(mapOf("id" to JsonPrimitive("web"))))
            )
        }
    ),
    model = {
        OpenRouterModels.Qwen2_5.copy(
            id = llms().general,
            capabilities = CModels().standardCapabilities
        )
    },
    searchModel = {
        OpenRouterModels.Qwen2_5.copy(
            id = llms().search ?: llms().general,
            capabilities = CModels().standardCapabilities
        )
    },
    imageModel = {
        OpenRouterModels.Qwen2_5.copy(
            id = llms().vision ?: llms().general,
            capabilities = CModels().standardCapabilities
        )
    }
)

val dashscopeConfig = ProviderConfig(
    tuning = ProviderTuning(
        clientClass = DashscopeLLMClient::class,
        requestModifier = { map ->
            if (llms().thinking) {
                map["enable_thinking"] = JsonPrimitive(true)
            }
        }
    ),
    searchTuning = ProviderTuning(
        clientClass = DashscopeLLMClient::class,
        requestModifier = { map ->
            map["enable_thinking"] = JsonPrimitive(true)
            map["enable_search"] = JsonPrimitive(true)
            map["search_options"] = JsonObject(
                mapOf(
                    "search_strategy" to JsonPrimitive("agent"),
                    "forced_search" to JsonPrimitive(true)
                )
            )
        }
    ),
    model = {
        DashscopeModels.QWEN3_MAX.copy(
            id = llms().general,
            capabilities = CModels().standardCapabilities
        )
    },
    searchModel = {
        DashscopeModels.QWEN3_MAX.copy(
            id = llms().search ?: llms().general,
            capabilities = CModels().standardCapabilities
        )
    },
    imageModel = {
        DashscopeModels.QWEN3_MAX.copy(
            id = llms().vision ?: llms().general,
            capabilities = CModels().standardCapabilities
        )
    }
)

// ========== Active configuration =============

val providerConfigs = mapOf(
    "kodik" to kodikConfig,
    "dashscope" to dashscopeConfig
)

fun currentConfig(): ProviderConfig {
    val envConfig = dotenv()["LLM_PROVIDER_CONFIG"] ?: "kodik"
    return providerConfigs[envConfig] ?: run {
        println("Warning: Unknown provider config '$envConfig', using default 'kodik'")
        providerConfigs["kodik"]!!
    }
}

val llmCommon = LlmCommon()

class LlmCommon {
    fun executor(providerTuning: ProviderTuning): PromptExecutor {
        return PromptExecutor.builder().addClient(createClient(providerTuning)).build()
    }

    fun createClient(tuning: ProviderTuning): AbstractOpenAILLMClient<out OpenAIBaseLLMResponse, out OpenAIBaseLLMStreamResponse> {
        val factory = HttpClient(CIO) {
            install(RequestModifierPlugin(tuning.requestModifier))
            install(ResponseChunkLoggerPlugin())
            install(HttpRequestRetry) {
                retryOnServerErrors(maxRetries = 3)
                retryOnException(maxRetries = 3, retryOnTimeout = true)
                exponentialDelay(base = 2.0, maxDelayMs = 10_000)
            }
            install(HttpTimeout) {
                requestTimeoutMillis = 120_000
                connectTimeoutMillis = 15_000
                socketTimeoutMillis = 60_000
            }
        }.let { KtorKoogHttpClient.Factory(it) }

        return when (tuning.clientClass) {
            OpenRouterLLMClient::class -> {
                val default = OpenRouterClientSettings()
                OpenRouterLLMClient(
                    settings = OpenRouterClientSettings(
                        baseUrl = tuning.baseUrl ?: default.baseUrl,
                        chatCompletionsPath = tuning.chatCompletionsPath ?: default.chatCompletionsPath,
                    ),
                    // Doc hint: ORKEY because Open Router Koog adapter is used, but it is a key of any provider
                    apiKey = dotenv()["ORKEY"],
                    httpClientFactory = factory
                )
            }

            DashscopeLLMClient::class -> {
                DashscopeLLMClient(
                    settings = DashscopeClientSettings(
                        baseUrl = tuning.baseUrl ?: "https://token-plan.ap-southeast-1.maas.aliyuncs.com"
                    ),
                    apiKey = dotenv()["DSKEY"],
                    httpClientFactory = factory
                )
            }

            else -> error("Unsupported client: ${tuning.clientClass}")
        }
    }


    fun saveCurrentPrompt(promptFilePath: String, iteration: Int, messages: List<Message>) {
        val nonSystemMessages = messages.filter { it.role != Message.Role.System }
        if (nonSystemMessages.isEmpty()) return

        val promptDir = File(promptFilePath).parent
        val promptFileName = File(promptFilePath).nameWithoutExtension
        val currentPromptFile = File(promptDir, "$promptFileName.current.md")

        fun String.unescape() = arrayOf("""\n""" to "\n", """\t""" to "\t", """\"""" to "\"")
            .fold(this) { acc, (from, to) -> acc.replace(from, to) }

        val formattedMessages = buildString {
            nonSystemMessages.forEach { message ->
                when (message) {
                    is Message.User -> {
                        message.parts.forEach { part ->
                            append("# Us\n\n")
                            when (part) {
                                is MessagePart.Tool.Result ->
                                    append("## ToolResult: ${part.tool}\n\n${part.output.unescape()}\n\n")

                                is MessagePart.Text -> append("${part.text.trim()}\n\n")
                                else -> {}
                            }
                        }
                    }

                    is Message.Assistant -> {
                        message.parts.forEach { part ->
                            append("# As\n\n")
                            when (part) {
                                is MessagePart.Tool.Call ->
                                    append("ToolCall: ${part.tool}\n\n${part.args.unescape()}\n\n")

                                is MessagePart.Text -> append("${part.text.trim()}\n\n")
                                else -> {}
                            }
                        }
                    }

                    else -> {}
                }
            }
        }

        currentPromptFile.writeText(formattedMessages)
        info("Saved current prompt to ${currentPromptFile.absolutePath} (iteration $iteration)")
    }

    fun parsePromptWithMarkers(prompt: String): List<Pair<Message.Role, String>> {
        val messages = mutableListOf<Pair<Message.Role, String>>()
        val lines = prompt.lines()
        var currentRole: Message.Role = Message.Role.User
        val currentContent = StringBuilder()
        var isMarkerMode = false
        for (line in lines) {
            if (line.startsWith("# As") || line.startsWith("# Us")) {
                if (currentContent.isNotEmpty()) {
                    messages.add(Pair(currentRole, currentContent.toString()))
                    currentContent.clear()
                }
                currentRole = if (line.startsWith("# As")) {
                    Message.Role.Assistant
                } else {
                    Message.Role.User
                }
                isMarkerMode = true
            } else {
                if (currentContent.isNotEmpty() && isMarkerMode) {
                    currentContent.append("\n")
                }
                currentContent.append(line)
            }
        }
        if (currentContent.isNotEmpty())
            messages.add(Pair(currentRole, currentContent.toString()))
        return messages
    }

    fun outputAnswer(response: String, file: File) {
        val hasFirstLevelHeading = Regex("^# ").containsMatchIn(response)

        val processedResponse = if (hasFirstLevelHeading) {
            response.replace(Regex("^#+ ")) { match ->
                val hashCount = match.value.count { it == '#' }
                "${"#".repeat(hashCount + 1)} "
            }
        } else {
            response
        }

        val content = file.readText().trimEnd()
        val updatedContent = content + "\n\n# As\n\n$processedResponse\n\n# Us"

        file.writeText(updatedContent)
    }

    inline fun <reified T> correctJson(jsonString: String): T? = runBlocking {
        // Release hint 1.3.1 LLM fallback didn't work without generic
        ru.fiddlededee.mycopilot.models.correctJson<T>(
            jsonString = jsonString,
            executor = executor(currentConfig().tuning),
            model = currentConfig().model(),
            logger = { info("correctJson: $it") }
        )
    }

    inner class RequestModifierPlugin(val requestModifier: (MutableMap<String, JsonElement>) -> Unit) :
        HttpClientPlugin<Unit, Unit> {
        override val key = AttributeKey<Unit>("RequestLoggerPlugin")
        override fun prepare(block: Unit.() -> Unit) = Unit

        @OptIn(InternalAPI::class)
        override fun install(plugin: Unit, scope: HttpClient) {
            scope.requestPipeline.intercept(HttpRequestPipeline.Transform) {
                val body = context.body as? String
                if (body != null) {
                    val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
                    val tree = json.parseToJsonElement(body).jsonObject.toMutableMap()
                    requestModifier(tree)
                    val modifiedBody = json.encodeToString(JsonElement.serializer(), JsonObject(tree))
//                    info("Modified request body:\n$modifiedBody")
                    proceedWith(modifiedBody)
                } else {
                    proceed()
                }
            }
        }
    }

    inner class ResponseChunkLoggerPlugin : HttpClientPlugin<Unit, Unit> {
        override val key = AttributeKey<Unit>("ResponseChunkLoggerPlugin")

        override fun prepare(block: Unit.() -> Unit): Unit = Unit

        @OptIn(InternalAPI::class)
        override fun install(plugin: Unit, scope: HttpClient) {
            scope.responsePipeline.intercept(HttpResponsePipeline.Receive) { container ->
                val session = container.response as? SSESession ?: return@intercept

                val loggingSession = object : SSESession by session {
                    override val incoming: Flow<ServerSentEvent> =
                        session.incoming.map { event ->
                            // Doc hint: Koog Adapter and LLM Providers have different view on OpenAI API
                            event.copy(
                                data = event.data
                                    ?.replace("\"content\":\"\"", "\"content\":null")
                                    ?.replace("\"content\": \"\"", "\"content\":null")
                                    ?.replace("\"reasoning\":\"\"", "\"reasoning\":null")
                            )
                        }.onEach { /* println("sse: ${it.data}"); */  monitoring.processEvent(it.data) }
                            .onCompletion { monitoring.flushAll() }
                }
                proceedWith(HttpResponseContainer(container.expectedType, loggingSession))
            }
        }
    }


    fun getToolCallParam(toolCall: MessagePart.Tool.Call, paramName: String): String? {
        val json = Json { ignoreUnknownKeys = true }
        val argsJson = json.parseToJsonElement(toolCall.args).jsonObject
        val paramElement = argsJson[paramName] ?: return null
        return when (paramElement) {
            is JsonPrimitive -> paramElement.content
            else -> paramElement.toString()
        }
    }

    suspend fun getToolCallArgs(
        context: AIAgentLLMContext,
        toolName: String,
        paramName: String
    ): List<Pair<Int, String>> =
        context.readSession { prompt.messages }
            .withIndex()
            .filter { it.value is Message.Assistant }
            .flatMap { (index, message) ->
                (message as Message.Assistant).parts
                    .filterIsInstance<MessagePart.Tool.Call>()
                    .filter { it.tool == toolName }
                    .mapNotNull { toolCall ->
                        getToolCallParam(toolCall, paramName)?.let { index to it }
                    }
            }

}

val monitoring = Monitoring()

class Monitoring {
    private val json = Json { ignoreUnknownKeys = true }
    private val progressMap = mutableMapOf<String, ResponseProgress>()
    private val outputDir = File("monitoring-output").also { it.mkdirs() }


    data class ResponseProgress(
        private var reasoningContent: String = "",
        private var textContent: String = "",
        private var savedLength: Int = 0,
        private var toolCallsInitiated: Boolean = false
    ) {
        fun appendReasoning(text: String) = apply { if (text.isNotEmpty()) reasoningContent += text }
        fun appendText(text: String) = apply { if (text.isNotEmpty()) textContent += text }
        fun markToolCallInititaion() = apply { toolCallsInitiated = true }

        fun shouldSerialize(threshold: Int = 200): Boolean {
            val currentTotal = reasoningContent.length + textContent.length
            return currentTotal - savedLength >= threshold
        }

        fun toMarkdown(): String = arrayOf(
            reasoningContent.takeIf { it.isNotEmpty() }?.let { "# Reasoning Content\n\n${it.trim()}" },
            textContent.takeIf { it.isNotEmpty() }?.let { "# Text Content\n\n${it.trim()}" },
            toolCallsInitiated.takeIf { it }?.let { "# Tool Calling Log\n\nTools were called" }
        ).filterNotNull().joinToString("\n\n")

        fun resetCounter() {
            savedLength = reasoningContent.length + textContent.length
        }
    }

    fun flushAll() {
        progressMap.forEach { (id, progress) ->
            progress.toMarkdown()
                .takeIf { it.isNotBlank() }
                ?.let { saveToFile(id, it) }
        }
        progressMap.clear()
    }

    private fun saveToFile(id: String, content: String) {
        val file = File(outputDir, "$id.md")
        val isFirstWrite = !file.exists()
        file.writeText(content)
        if (isFirstWrite) info("Session log: ${file.toURI()}")
    }

    fun processEvent(eventData: String?) {
        if (eventData.isNullOrBlank() || eventData == "[DONE]") return

        val root = runCatching {
            json.parseToJsonElement(eventData).jsonObject
        }.getOrNull() ?: return

        val delta = root["choices"]?.jsonArray?.firstOrNull()
            ?.jsonObject?.get("delta")?.jsonObject ?: return

        val id = root["id"]?.jsonPrimitive?.content ?: return
        val reasoning = delta["reasoning_content"]?.jsonPrimitive?.contentOrNull
            ?: delta["reasoning"]?.jsonPrimitive?.contentOrNull
        val content = delta["content"]?.jsonPrimitive?.contentOrNull
        val hasTcDelta = delta["tool_calls"]?.let { it is JsonArray && it.isNotEmpty() } ?: false

        val progress = progressMap.getOrPut(id) { ResponseProgress() }
        reasoning?.let(progress::appendReasoning)
        content?.let(progress::appendText)
        if (hasTcDelta) apply { progress.markToolCallInititaion() }
        if (progress.shouldSerialize()) {
            saveToFile(id, progress.toMarkdown())
            progress.resetCounter()
        }
    }
}

fun info(message: String) {
    val datetime =
        java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(java.util.Date())
    val lines = message.lines()
    if (lines.size <= 1) println("$datetime $message") else {
        println(datetime)
        lines.forEach { println(it) }
    }
}

val redaction = Redaction()

class Redaction {
    val redactionMatchers = listOf<IKotlinMatcher>(
        Passport, SNILS, INN, OMS, Address, FullName, CardNumber(),
        DriverLicense, ResidencePermit, MilitaryID, Password,
        CryptoWallet, CryptoSeedPhrase, CVV, HashData
    )
    val redactionEngine = KotlinEngine(redactionMatchers)
    fun redactText(text: String): String {
        val apiKeyPatterns = listOf(
            "sk-or-v1-[a-fA-F0-9]{64}",
            "sk-sp-H\\.[A-Za-z0-9._-]+",
            "sk-kr_live_[A-Za-z0-9_-]+"
        ).map { it.toRegex() }
        var result = text
        for (pattern in apiKeyPatterns) {
            val matches = pattern.findAll(result).toList().sortedByDescending { it.range.first }
            for (match in matches) {
                result = result.replaceRange(match.range, "[REDACTED:OpenRouterKey]")
            }
        }
        val angryMatches = redactionEngine.scan(result).sortedByDescending { it.startPosition.toInt() }
        for (match in angryMatches) {
            result = result.replaceRange(
                match.startPosition.toInt()..match.endPosition.toInt(),
                "[REDACTED:${match.matcher.name}]"
            )
        }
        return result
    }
}

val prompts = Prompts()

class Prompts {
    private val toolPromptRegistry = mutableMapOf<KFunction<*>, String>()
    fun KFunction<*>.defineDescription(block: KFunction<*>.() -> String) {
        toolPromptRegistry[this] = "\n## ${this.name}\n\n${block()}"
    }

    fun KFunction<*>.description(): String? = toolPromptRegistry[this]

    fun getDescriptionByName(name: String): String? =
        toolPromptRegistry.entries.firstOrNull { it.key.name == name }?.value

    infix fun String.from(func: KFunction<*>): String {
        val validParams = func.parameters.asSequence()
            .filter { it.kind == KParameter.Kind.VALUE && it.name != null }
            .map { it.name!! }.toSet()
        if (this !in validParams)
            error("Prompt validation failed: parameter '$this' not found in ${func.name}(). Valid: $validParams")
        return this
    }

    init {
        MainAgentTools::readFile.defineDescription {
            """
            Gets file contents by path with numbered lines

            ### Params

            - ${"path" from this} -- absolute path to the file
            - ${"readLimit" from this} -- tool returns first maxSizeText characters
              recommended value to start with is ${startReadLimit()}

            IMPORTANT: If the file is truncated, call this tool again with a larger readLimit value to read more content.""".trimIndent()
        }

        MainAgentTools::readDirectory.defineDescription {
            """
            Lists directory contents as an ASCII tree with file sizes.
            Expands level by level (BFS); stops when cumulative entry count would exceed maxEntries.

            ### Params

            - ${"path" from this} -- absolute path to the directory
            - ${"maxEntries" from this} -- max total entries across all levels; tree stops expanding when next level would exceed this
              recommended value to start with is 50""".trimIndent()
        }

        MainAgentTools::modifyFile.defineDescription {
            val schema = generateSchema<ModificationList>()
            val allowedPaths = directModificationPathList()
            val pathRestriction = if (allowedPaths.isNotEmpty()) {
                val pathListText = allowedPaths.joinToString("\n") { "  - $it" }
                "\n- The file path must fall within one of the allowed directories:\n$pathListText"
            } else ""
            """
            Modifies a file by applying a list of modifications.
            The modifications are provided as a JSON string that must conform to the schema below.

            ### Params

            - ${"filePath" from this} -- absolute path to the file to modify

            - ${"modificationsJson" from this} -- JSON string containing the list of modifications.
              Must conform to the following JSON schema:

              ```
              ${schema.prependIndent("              ")}
              ```

            IMPORTANT:
            - Line numbers are 1-based
            - Modifications must NOT overlap (disjoint ranges/points)
            - Sort modifications by startLine in descending order (highest line numbers first)
            - Line numbers should refer to the ORIGINAL file state
            - Try to complete all analysis and file reading before making modifications
            - Prefer SMALL modifications per call rather than one huge diff
            - After modifying a file, you MUST read it to verify the changes
              and update your understanding of line numbers
            - The file must exist. To create a new file, use createFile.$pathRestriction
            """.trimIndent()
        }

        MainAgentTools::askForClarification.defineDescription {
            """
            Breaks the process and outputs a clarifying question to the user.
            Use this tool INSTEAD of guessing or generating multiple solution options
            when the task is ambiguous or requires user input.
            If the question implies a choice, format options as a numbered list in the text.

            ### Params

            - ${"question" from this} -- the clarifying question to ask the user
            """.trimIndent()
        }

        MainAgentTools::createFile.defineDescription {
            val pathListText = directModificationPathList().joinToString("\n") { "  - $it" }
            val rewriting = allowRewriting()
            if (rewriting) {
                """
                Creates a new file or rewrites an existing file with the specified content.

                ### Params
                - ${"filePath" from this} -- absolute path to the file to create
                - ${"content" from this} -- the full text content to write into the file (can be empty)

                IMPORTANT:
                - If the file exists, its content will be completely replaced.
                - Parent directory MUST exist, otherwise an error is returned.
                - The file path must fall within one of the allowed directories:
                $pathListText
                """.trimIndent()
            } else {
                """
                Creates a new file with the specified content.
                The file MUST NOT already exist — otherwise an error is returned.

                ### Params
                - ${"filePath" from this} -- absolute path to the file to create
                - ${"content" from this} -- the full text content to write into the file (can be empty)

                IMPORTANT:
                - The file must NOT exist yet. To modify an existing file, use modifyFile.
                - Parent directory MUST exist, otherwise an error is returned.
                - The file path must fall within one of the allowed directories:
                $pathListText
                """.trimIndent()
            }
        }

        MainAgentTools::searchInternet.defineDescription {
            """
            Searches the public internet and returns a synthesized answer with source URLs.
            The query is delegated to a separate web-research agent that has live internet access.
            Use it whenever the answer is not in the local filesystem: library versions and
            changelogs, API signatures that changed after your knowledge cutoff, error messages,
            current documentation, release notes, anything time-sensitive.

            ### Params

            - ${"query" from this} -- a self-contained search query or a precise question.
              It is handed to the research agent verbatim, without any conversation history,
              so put all the needed context into it yourself (exact library names, versions,
              OS, the error text). Prefer one precise query over several vague ones.
            """.trimIndent()
        }

        MainAgentTools::analyzeImage.defineDescription {
            """
            Analyzes an image file and answers a specific question about its contents.
            Supports only: .jpg, .jpeg, .png, .svg (images).
            Returns an error for unsupported types or files larger than 15MB.

            ### Params
            - ${"filePath" from this} -- absolute path to the image file
            - ${"question" from this} -- specific question to answer based on image contents

            ### Returns
            Detailed analysis result or error message.
            """.trimIndent()
        }

        MainAgentTools::runScript.defineDescription {
            val dockerfileContent = File("Dockerfile").takeIf { it.exists() }?.readText()
            val volumesInfo = dockerVolumes().entries.joinToString("\n") {
                "  - ${it.key.canonicalPath} → ${it.value}"
            }

            val dockerInfo = buildString {
                if (dockerfileContent != null) {
                    appendLine("### Dockerfile contents")
                    appendLine("```dockerfile")
                    appendLine(dockerfileContent.trim())
                    appendLine("```")
                    appendLine()
                }
                if (volumesInfo.isNotEmpty()) {
                    appendLine("### Mounted volumes")
                    appendLine(volumesInfo)
                    appendLine()
                    appendLine("IMPORTANT: When referencing files in your script, you MUST translate host paths to container paths using the volume mappings above.")
                    appendLine("Replace the host path prefix with the corresponding container path.")
                    appendLine()
                    appendLine("Example:")
                    appendLine("- User asks for: /my-home-dir/my-project/example.docx")
                    appendLine("- Volume mapping: /my-home-dir/my-project → /workspace")
                    appendLine("- You must use in script: /workspace/example.docx")
                    appendLine()
                }
            }

            """
            Executes a bash script inside a Docker container.
            The container is pre-started with mounted volumes and persists between calls.
            
            ${dockerInfo.trim()}
            
            ### Params
            - ${"scriptContent" from this} -- bash script to execute
            
            ### Returns
            Exit code, stdout, and stderr (each truncated to ${scriptOutputLimit()} chars).
            """.trimIndent()
        }

        MainAgentTools::runPredefinedCommand.defineDescription {
            """
            Используется для выполнения следующего предопределенного скрипта.

            Команда запуска:
            ```bash
            ${predefinedCommand()}
            ```

            ### Returns
            Exit code, stdout, and stderr (each truncated to ${scriptOutputLimit()} chars).
            """.trimIndent()
        }

    }
}

class MainAgentTools : ToolSet {

    @Tool
    fun readFile(path: String, readLimit: Int): String {
        val proposalFile = File("$path.proposal")
        val file = if (proposalFile.exists()) {
            info("readFile: proposal found")
            proposalFile
        } else File(path)
        if (!file.exists()) return "ERROR: File doesn't exist"
        if (file.isDirectory) return "ERROR: It is a path, not a file"
        val fullText = file.readText()
        val truncated = fullText.length > readLimit
        val rawText = fullText.take(readLimit)
        val lines = rawText.lines()
        val numberedContent = lines.mapIndexed { index, line ->
            "${index + 1}: $line"
        }.joinToString("\n")
        val lineNumberInstruction = "The returned file content includes line numbers. " +
                "Each line is prefixed with the line number followed by a colon. " +
                "For example, `1: println(\"first line\")` means line number one contains " +
                "the code `println(\"first line\")`.\n\n"
        val truncationMessage = if (truncated) "File was truncated. Total file size: ${fullText.length} characters. You requested $readLimit characters. To read more content, call this tool again with a larger readLimit value.\n\n" else ""
        return "$truncationMessage$lineNumberInstruction$numberedContent"
    }

    @Tool
    fun readDirectory(path: String, maxEntries: Int): String {
        val dir = File(path)
        if (!dir.exists()) return "ERROR: Directory doesn't exist"
        if (!dir.isDirectory) return "ERROR: It is a file, not a directory"

        var currentLevelDirs = listOf(dir)
        var totalEntries = 0
        var maxDepth = 0
        var truncated = false

        while (currentLevelDirs.isNotEmpty()) {
            var levelCount = 0
            val nextLevelDirs = mutableListOf<File>()

            for (d in currentLevelDirs) {
                val entries = d.listFiles()?.filter(::showFileWhileReadingDirectoryIf) ?: continue
                levelCount += entries.size
                for (entry in entries) {
                    if (entry.isDirectory) nextLevelDirs += entry
                }
            }

            if (totalEntries + levelCount > maxEntries) {
                truncated = true
                break
            }

            totalEntries += levelCount
            currentLevelDirs = nextLevelDirs
            maxDepth++
        }

        val sb = StringBuilder()
        sb.appendLine(dir.absolutePath)

        fun render(file: File, prefix: String, depth: Int) {
            if (depth >= maxDepth) return
            val entries = file.listFiles()?.filter(::showFileWhileReadingDirectoryIf)
                ?.sortedWith(compareBy({ !it.isDirectory }, { it.name }))
                ?: return

            entries.forEachIndexed { i, entry ->
                val last = i == entries.size - 1
                val connector = if (last) "└── " else "├── "
                val size = if (entry.isFile) " (${formatSize(entry.length())})" else ""
                val mark = if (entry.isDirectory) "/" else ""
                sb.appendLine("$prefix$connector${entry.name}$mark$size")
                if (entry.isDirectory) {
                    render(entry, prefix + if (last) "    " else "│   ", depth + 1)
                }
            }
        }

        render(dir, "", 0)

        if (truncated) {
            sb.appendLine("… (truncated — next level would exceed $maxEntries entries)")
        }

        return sb.toString().trimEnd()
    }

    private fun formatSize(bytes: Long): String = when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024 -> "${bytes / 1024} KB"
        bytes < 1024L * 1024 * 1024 -> "${bytes / (1024 * 1024)} MB"
        else -> "${bytes / (1024L * 1024 * 1024)} GB"
    }


    private val proposalSubAgent = ProposalSubAgent()

    @Tool
    fun modifyFile(filePath: String, modificationsJson: String): String {
        val canonicalPath = File(filePath).absolutePath
        val allowedPaths = directModificationPathList()

        if (allowedPaths.isEmpty()) {
            return proposalSubAgent.createProposal(filePath, modificationsJson)
        }

        val isAllowed = allowedPaths.any { path ->
            val absPath = File(path).absolutePath
            canonicalPath == absPath || canonicalPath.startsWith(absPath + File.separator)
        }

        return if (isAllowed) {
            proposalSubAgent.applyDirectly(filePath, modificationsJson)
        } else {
            "ERROR: Modification of file '$filePath' is not allowed. Allowed paths: ${allowedPaths.joinToString(", ")}"
        }
    }

    @Tool
    fun createFile(filePath: String, content: String): String {
        val canonicalPath = File(filePath).absolutePath
        val allowedPaths = directModificationPathList()

        if (allowedPaths.isEmpty()) {
            return "ERROR: Creation of file '$filePath' is not allowed. Direct modification path list is empty."
        }

        val isAllowed = allowedPaths.any { path ->
            val absPath = File(path).absolutePath
            canonicalPath == absPath || canonicalPath.startsWith(absPath + File.separator)
        }

        if (!isAllowed) {
            return "ERROR: Creation of file '$filePath' is not allowed. Allowed paths: ${allowedPaths.joinToString(", ")}"
        }

        val file = File(filePath)

        val parentDir = file.parentFile
        if (parentDir != null && !parentDir.exists()) {
            return "ERROR: Parent directory '${parentDir.absolutePath}' does not exist."
        }

        if (file.exists()) {
            if (allowRewriting()) {
                file.writeText(content)
                return "File ${file.absolutePath} was successfully overwritten"
            } else {
                return "ERROR: File '$filePath' already exists. Use modifyFile to modify existing files."
            }
        }

        file.writeText(content)
        return "File ${file.absolutePath} was successfully created"
    }

    @Tool
    fun askForClarification(question: String): String {
        return "CLARIFICATION_REQUESTED: $question"
    }

    private val searchSubAgent = SearchSubAgent()

    @Tool
    fun searchInternet(query: String): String {
        return try {
            searchSubAgent.search(query).trim()
                .ifEmpty { "ERROR: search agent returned an empty answer" }
        } catch (e: Exception) {
            "ERROR: internet search failed: ${e.message}"
        }
    }

    private val fileAnalysisSubAgent = FileAnalysisSubAgent()

    @Tool
    fun analyzeImage(filePath: String, question: String): String {
        info("Tool: analyzeFile -> $filePath")
        return fileAnalysisSubAgent.analyzeFile(filePath, question)
    }

    private val dockerSandbox = DockerSandbox()

    @Tool
    fun runScript(scriptContent: String): String {
        return dockerSandbox.exec(scriptContent)
    }

    @Tool
    fun runPredefinedCommand(): String {
        return runHostProcess(predefinedCommand())
    }

    private fun runHostProcess(command: String): String {
        info("buildProject: running '$command'")
        val isWindows = System.getProperty("os.name").lowercase().contains("win")
        val processBuilder = if (isWindows) {
            ProcessBuilder("cmd.exe", "/c", command)
        } else {
            ProcessBuilder("bash", "-c", command)
        }
        val process = processBuilder.start()

        val stdout = StringBuilder()
        val stderr = StringBuilder()

        val stdoutThread = thread(name = "host-stdout") {
            process.inputStream.bufferedReader().forEachLine { line ->
                stdout.appendLine(line)
            }
        }
        val stderrThread = thread(name = "host-stderr") {
            process.errorStream.bufferedReader().forEachLine { line ->
                stderr.appendLine(line)
            }
        }

        val timeoutSeconds = 120
        val maxOutputLength = scriptOutputLimit()
        val finished = process.waitFor(timeoutSeconds.toLong(), TimeUnit.SECONDS)
        if (!finished) {
            process.destroyForcibly()
            stdoutThread.join(2000)
            stderrThread.join(2000)
            return "ERROR: command timed out after ${timeoutSeconds}s\n" +
                    "stdout: ${stdout.toString().take(maxOutputLength)}\n" +
                    "stderr: ${stderr.toString().take(maxOutputLength)}"
        }

        stdoutThread.join(5000)
        stderrThread.join(5000)

        val exitCode = process.exitValue()
        val stdoutStr = stdout.toString().take(maxOutputLength)
        val stderrStr = stderr.toString().take(maxOutputLength)

        return buildString {
            appendLine("Exit code: $exitCode")
            if (stdoutStr.isNotBlank()) appendLine("\n--- stdout ---\n$stdoutStr")
            if (stderrStr.isNotBlank()) appendLine("\n--- stderr ---\n$stderrStr")
        }.trimEnd()
    }
}


fun matchesFilter(toolName: String, filter: String): Boolean {
    val entries = filter.split(Regex("[,;]")).map { it.trim() }.filter { it.isNotEmpty() }
    val lowerName = toolName.lowercase()
    val abbreviation = getToolAbbreviation(toolName)

    val includes = entries.filter { !it.startsWith("-") }
    val excludes = entries.filter { it.startsWith("-") }.map { it.removePrefix("-").lowercase() }

    if (excludes.any { it == lowerName || it == abbreviation }) return false

    if (includes.isEmpty()) return true

    return includes.any { entry ->
        val entryLower = entry.lowercase()
        entryLower == lowerName || entryLower == abbreviation
    }
}

fun getToolAbbreviation(toolName: String): String {
    val first = toolName.firstOrNull()?.lowercase() ?: return ""
    val upper = toolName.drop(1).filter { it.isUpperCase() }.lowercase()
    val camelCase = first + upper
    if (camelCase.length > 1) return camelCase

    val snakeCase = toolName.split("_").mapNotNull { it.firstOrNull() }.joinToString("").lowercase()
    if (snakeCase.length > 1) return snakeCase

    return camelCase
}

class ToolRegistryWrapper(
    val toolRegistry: ToolRegistry,
    val toolsOnly: String? = null
) {
    fun tools(): List<ai.koog.agents.core.tools.ToolBase<*, *>> {
        val all = toolRegistry.tools
        if (toolsOnly == null) return all
        return all.filter { tool -> matchesFilter(tool.name, toolsOnly) }
    }
}

enum class McpTransportType {
    SSE
}

fun parseMcpEnvValue(type: McpTransportType, urlAndTools: String): ToolRegistryWrapper {
    val parts = urlAndTools.split("::", limit = 2)
    val url = parts[0].trim()
    val toolsOnly = if (parts.size > 1) parts[1].trim().takeIf { it.isNotEmpty() } else null
    
    val toolRegistry = runBlocking { McpToolRegistryProvider.fromSseUrl(url) }
    
    return ToolRegistryWrapper(toolRegistry, toolsOnly)
}

fun mcpWrappersFromEnv(): List<ToolRegistryWrapper> {
    return dotenv().entries().mapNotNull { entry ->
        val key = entry.key
        val value = entry.value
        when {
            key.startsWith("MCP_SSE_") -> parseMcpEnvValue(McpTransportType.SSE, value)
            else -> null
        }
    }
}

fun mcpWrappers(): List<ToolRegistryWrapper> {
    val hardcoded = listOf<ToolRegistryWrapper>(
        // ToolRegistryWrapper(
        //     toolRegistry = McpToolRegistryProvider.fromSseUrl("http://127.0.0.1:64342/sse"),
        //     toolsOnly = "rf;mf;text_search"
        // )
    )
    val fromEnv = mcpWrappersFromEnv()
    return hardcoded + fromEnv
}

val activeTools = run {
    val mainTools = MainAgentTools().asTools()
    val filter = toolsOnly()
    val filteredMainTools = if (filter != null) {
        mainTools.filter { tool -> matchesFilter(tool.name, filter) }
    } else {
        mainTools
    }
    val mcpTools = mcpWrappers().flatMap { it.tools() }
    val allTools = filteredMainTools + mcpTools
    info("Using tools: ${allTools.joinToString(", ") { it.name }}")
    allTools
}


class ProposalSubAgent {

    fun validateModifications(modifications: List<Modification>, fileContent: String): String? {
        val lineCount = fileContent.lines().size
        for ((index, mod) in modifications.withIndex()) {
            val label = "Modification #${index + 1} (${mod.type})"
            mod.endLine?.let { end ->
                if (end > lineCount) {
                    return "$label: endLine=$end is out of bounds (file has $lineCount lines)"
                }
            }
            when (mod.type) {
                ModificationType.APPEND -> {
                    if (mod.startLine == null) return "$label: startLine is required"
                    if (mod.contents == null) return "$label: contents is required"
                    if (mod.endLine != null) return "$label: endLine must be null"
                    if (mod.searchText != null) return "$label: searchText must be null"
                    if (mod.replacementText != null) return "$label: replacementText must be null"
                }

                ModificationType.DELETE -> {
                    if (mod.startLine == null) return "$label: startLine is required"
                    if (mod.endLine == null) return "$label: endLine is required"
                    if (mod.contents != null) return "$label: contents must be null"
                    if (mod.searchText != null) return "$label: searchText must be null"
                    if (mod.replacementText != null) return "$label: replacementText must be null"
                }

                ModificationType.REPLACE -> {
                    if (mod.startLine == null) return "$label: startLine is required"
                    if (mod.endLine == null) return "$label: endLine is required"
                    if (mod.contents == null) return "$label: contents is required"
                    if (mod.searchText != null) return "$label: searchText must be null"
                    if (mod.replacementText != null) return "$label: replacementText must be null"
                }

                ModificationType.REPLACE_IN_LINE -> {
                    if (mod.startLine == null) return "$label: startLine is required"
                    if (mod.searchText == null) return "$label: searchText is required"
                    if (mod.replacementText == null) return "$label: replacementText is required"
                    if (mod.endLine != null) return "$label: endLine must be null"
                    if (mod.contents != null) return "$label: contents must be null"
                }
            }
        }
        return null
    }

    fun applyModifications(file: File, modifications: List<Modification>) {
        if (modifications.isEmpty()) return
        val lines = file.readLines().toMutableList()
        val sorted = modifications.sortedByDescending { it.startLine ?: 0 }

        for (mod in sorted) {
            when (mod.type) {
                ModificationType.APPEND -> {
                    val insertIndex = mod.startLine ?: continue
                    val safeIndex = insertIndex.coerceIn(0, lines.size)
                    val linesToInsert = mod.contents?.lines() ?: emptyList()
                    if (linesToInsert.isNotEmpty()) lines.addAll(safeIndex, linesToInsert)
                }

                ModificationType.DELETE -> {
                    val startLine = mod.startLine ?: continue
                    val endLine = mod.endLine ?: startLine
                    val si = startLine - 1
                    val ei = endLine - 1
                    if (si >= 0 && ei < lines.size && si <= ei)
                        lines.subList(si, ei + 1).clear()
                }

                ModificationType.REPLACE -> {
                    val startLine = mod.startLine ?: continue
                    val endLine = mod.endLine ?: startLine
                    val si = startLine - 1
                    val ei = endLine - 1
                    val newLines = mod.contents?.lines() ?: emptyList()
                    if (si >= 0 && ei < lines.size && si <= ei) {
                        lines.subList(si, ei + 1).clear()
                        lines.addAll(si, newLines)
                    }
                }

                ModificationType.REPLACE_IN_LINE -> {
                    val lineIndex = (mod.startLine ?: continue) - 1
                    val searchText = mod.searchText ?: continue
                    val replacementText = mod.replacementText ?: continue
                    if (lineIndex >= 0 && lineIndex < lines.size) {
                        lines[lineIndex] = lines[lineIndex].replace(searchText, replacementText)
                    }
                }
            }
        }
        file.writeText(lines.joinToString("\n"))
    }

    fun createProposal(originalFilePath: String, modificationsJson: String): String {
        val originalFile = File(originalFilePath)

        if (!originalFile.exists()) {
            return "ERROR: File '${originalFilePath}' does not exist. Use createFile to create new files."
        }

        val proposalFile = File(
            originalFile.parentFile,
            "${originalFile.name}.proposal"
        )
        if (!proposalFile.exists()) {
            originalFile.copyTo(proposalFile, overwrite = true)
        }

        val modificationList = llmCommon.correctJson<ModificationList>(modificationsJson)
            ?: return "ERROR: Couldn't parse modifications JSON even after LLM correction"

        val validationError = validateModifications(modificationList.modifications, originalFile.readText())
        if (validationError != null) return "ERROR: $validationError"

        applyModifications(proposalFile, modificationList.modifications)
        return "File ${originalFile.absolutePath} was successfully modified"
    }

    fun applyDirectly(originalFilePath: String, modificationsJson: String): String {
        val originalFile = File(originalFilePath)

        if (!originalFile.exists()) {
            return "ERROR: File '${originalFilePath}' does not exist. Use createFile to create new files."
        }

        val modificationList = llmCommon.correctJson<ModificationList>(modificationsJson)
            ?: return "ERROR: Couldn't parse modifications JSON even after LLM correction"

        val validationError = validateModifications(modificationList.modifications, originalFile.readText())
        if (validationError != null) return "ERROR: $validationError"

        applyModifications(originalFile, modificationList.modifications)
        return "File ${originalFile.absolutePath} was successfully modified (direct)"
    }
}

class SearchSubAgent {
    private val systemPrompt =
        """
        You are a web research agent with live internet access.
        For EVERY request you must search the web and answer only from what you find,
        never from prior knowledge.

        Rules:
        - Answer directly and concretely: versions, dates, names, parameter lists,
          short code snippets.
        - State explicitly when your sources disagree or when a fact is unverified.
        - Do not repeat the question back, do not pad the answer.
        - End with a 'Sources:' section, one URL per line, for everything you used.
        - If the search results do not answer the question, reply exactly: NOT FOUND
        """.trimIndent()

    fun search(query: String): String {
        val answer = runBlocking {
            AIAgent(
                promptExecutor = llmCommon.executor(currentConfig().searchTuning),
                strategy = functionalStrategy<String, String> { input ->
                    requestLLMStreaming(input).toList().toMessageResponse().parts
                        .filterIsInstance<MessagePart.Text>()
                        .joinToString("\n\n") { it.text }
                },
                agentConfig = AIAgentConfig(
                    prompt = Prompt.build(id = "web-search") { system(systemPrompt) },
                    model = currentConfig().searchModel(),
                    maxAgentIterations = 1
                )
            ).run(query)
        }
        info("searchInternet answer: ${answer.length} chars")
        return answer
    }
}

class FileAnalysisSubAgent {

    fun analyzeFile(filePath: String, question: String): String {
        val file = File(filePath)
        if (!file.exists()) return "ERROR: Файл не найден: $filePath"
        if (file.length() > 15_000_000) return "ERROR: Файл слишком большой (>15MB)"

        val ext = file.extension.lowercase()
        return when (ext) {
            "jpg", "jpeg", "png", "svg" -> analyzeImage(file, question)
            else -> "ERROR: Неподдерживаемый тип файла. Поддерживаются только: jpg, jpeg, png, svg"
        }
    }

    private fun analyzeImage(file: File, question: String): String {
        info("Analyzing image: ${file.name}")
        val prompt = Prompt.build(id = "image-analysis") {
            system("Ты эксперт по анализу изображений. Внимательно изучи изображение и ответь на вопрос пользователя максимально подробно.")
            user {
                text(question)
                image(KPath(file.absolutePath))
            }
        }
        return runBlocking {
            val executor = llmCommon.executor(currentConfig().tuning)
            val response = executor.execute(prompt, currentConfig().imageModel())
            response.parts
                .filterIsInstance<MessagePart.Text>()
                .joinToString("\n\n") { it.text }
        }
    }
}

class DockerSandbox {
    private val containerName = "my-copilot-sandbox-${ProcessHandle.current().pid()}"
    private val dockerImage = "my-copilot-sandbox"
    private val scriptTimeoutSeconds = 60
    private val maxScriptOutputLength = scriptOutputLimit()

    fun start() {
        val dockerfilePath = File("Dockerfile")
        info("DockerSandbox: building image '$dockerImage' from ${dockerfilePath.absoluteFile.parent}")
        val buildProcess = ProcessBuilder("docker", "build", "-t", dockerImage, dockerfilePath.absoluteFile.parent)
            .inheritIO()
            .start()
        val buildExitCode = buildProcess.waitFor()
        if (buildExitCode != 0) {
            error("DockerSandbox: docker build failed with exit code $buildExitCode")
        }

        val volumeArgs = dockerVolumes().flatMap { (hostFile, containerPath) ->
            listOf("-v", "${hostFile.absolutePath}:$containerPath")
        }

        info("DockerSandbox: starting container '$containerName'")
        val runResult = runProcess(
            listOf("docker", "run", "-d", "--name", containerName) +
                    volumeArgs +
                    listOf(dockerImage, "sleep", "infinity")
        )
        if (runResult.exitCode != 0) {
            error("DockerSandbox: docker run failed:\n${runResult.stderr}")
        }
        info("DockerSandbox: container '$containerName' started")
    }

    fun exec(script: String): String {
        info("DockerSandbox: exec in '$containerName'")

        val processBuilder = ProcessBuilder(
            "docker", "exec", containerName, "bash", "-c", script
        )
        val process = processBuilder.start()

        val stdout = StringBuilder()
        val stderr = StringBuilder()

        val stdoutThread = thread(name = "docker-stdout") {
            process.inputStream.bufferedReader().forEachLine { line ->
                stdout.appendLine(line)
            }
        }
        val stderrThread = thread(name = "docker-stderr") {
            process.errorStream.bufferedReader().forEachLine { line ->
                stderr.appendLine(line)
            }
        }

        val finished = process.waitFor(scriptTimeoutSeconds.toLong(), TimeUnit.SECONDS)
        if (!finished) {
            process.destroyForcibly()
            stdoutThread.join(2000)
            stderrThread.join(2000)
            return "ERROR: script timed out after ${scriptTimeoutSeconds}s\n" +
                    "stdout: ${stdout.toString().take(maxScriptOutputLength)}\n" +
                    "stderr: ${stderr.toString().take(maxScriptOutputLength)}"
        }

        stdoutThread.join(5000)
        stderrThread.join(5000)

        val exitCode = process.exitValue()
        val stdoutStr = stdout.toString().take(maxScriptOutputLength)
        val stderrStr = stderr.toString().take(maxScriptOutputLength)

        return buildString {
            appendLine("Exit code: $exitCode")
            if (stdoutStr.isNotBlank()) appendLine("\n--- stdout ---\n$stdoutStr")
            if (stderrStr.isNotBlank()) appendLine("\n--- stderr ---\n$stderrStr")
        }.trimEnd()
    }

    fun stop() {
        info("DockerSandbox: stopping container '$containerName'")
        runProcess("docker", "rm", "-f", containerName)
    }

    private data class ProcessResult(val exitCode: Int, val stdout: String, val stderr: String)

    private fun runProcess(vararg command: String): ProcessResult =
        runProcess(command.toList())

    private fun runProcess(command: List<String>): ProcessResult {
        val process = ProcessBuilder(command).start()

        val stdout = StringBuilder()
        val stderr = StringBuilder()

        val stdoutThread = thread(name = "process-stdout") {
            process.inputStream.bufferedReader().forEachLine { line ->
                stdout.appendLine(line)
            }
        }
        val stderrThread = thread(name = "process-stderr") {
            process.errorStream.bufferedReader().forEachLine { line ->
                stderr.appendLine(line)
            }
        }

        process.waitFor(300, TimeUnit.SECONDS)
        stdoutThread.join(5000)
        stderrThread.join(5000)

        return ProcessResult(process.exitValue(), stdout.toString(), stderr.toString())
    }
}

fun mainAgent() = AIAgent(
    promptExecutor = llmCommon.executor(currentConfig().tuning),
    strategy = functionalStrategy<String, String> { input ->
        llm().writeSession {
            for ((role, content) in llmCommon.run { parsePromptWithMarkers(input) }) {
                appendPrompt {
                    when (role) {
                        Message.Role.User -> user(content)
                        Message.Role.Assistant -> assistant(content)
                        else -> {}
                    }
                }
            }
        }

        data class CallResult(
            val response: Message.Assistant,
            val toolCalls: List<MessagePart.Tool.Call>,
            val shouldGoOn: Boolean,
            val tokenBarrierExceeded: Boolean = false
        )

        class Hooker(private val context: AIAgentLLMContext) {
            suspend fun beforeExecution(toolCalls: List<MessagePart.Tool.Call>): List<String> {
                val ruleReadBeforeModifyViolations = toolCalls
                    .filter { it.tool == "modifyFile" }
                    .filter { call ->
                        val filePath = llmCommon.getToolCallParam(call, "filePath")?.let { File(it).absolutePath }
                        val readFiles = llmCommon.getToolCallArgs(llm(), "readFile", "path")
                            .map { File(it.second).absolutePath }.toSet()
                        filePath != null && filePath !in readFiles
                    }
                    .map { call ->
                        val filePath = llmCommon.getToolCallParam(call, "filePath") ?: "unknown"
                        "File '$filePath' cannot be modified because it was not read first"
                            .apply { info(this) }
                    }
                val hasCurrentModify = toolCalls.any { it.tool == "modifyFile" }
                val ruleReadAfterModifyViolations = if (hasCurrentModify) {
                    emptyList()
                } else {
                    llmCommon.getToolCallArgs(llm(), "modifyFile", "filePath")
                        .filter { (msgNum, filePath) ->
                            val absFilePath = File(filePath).absolutePath
                            val laterReads = llmCommon.getToolCallArgs(llm(), "readFile", "path")
                                .filter { (readMsgNum, readPath) ->
                                    readMsgNum > msgNum && File(readPath).absolutePath == absFilePath
                                }
                            laterReads.isEmpty()
                        }
                        .map { (msgNum, filePath) ->
                            "File '$filePath' was modified at message $msgNum but not read afterwards"
                                .apply { info(this) }
                        }
                }

                return ruleReadBeforeModifyViolations + ruleReadAfterModifyViolations
            }


            suspend fun removeSupersededReadFileResults() {
                context.writeSession {
                    data class ReadResult(val msgIndex: Int, val partIndex: Int, val filePath: String)

                    val results = mutableListOf<ReadResult>()

                    prompt.messages.forEachIndexed { msgIdx, msg ->
                        if (msg is Message.User) {
                            msg.parts.forEachIndexed { partIdx, part ->
                                if (part is MessagePart.Tool.Result && part.tool == "readFile") {
                                    val call = prompt.messages.asSequence()
                                        .take(msgIdx)
                                        .filterIsInstance<Message.Assistant>()
                                        .flatMap { it.parts.asSequence() }
                                        .filterIsInstance<MessagePart.Tool.Call>()
                                        .find { it.tool == "readFile" && it.id == part.id }

                                    val filePath = call?.let { llmCommon.getToolCallParam(it, "path") }
                                        ?.let { File(it).absolutePath }
                                    if (filePath != null) {
                                        results.add(ReadResult(msgIdx, partIdx, filePath))
                                    }
                                }
                            }
                        }
                    }

                    val toReplace = results
                        .groupBy { it.filePath }
                        .values
                        .flatMap { it.sortedBy { r -> r.msgIndex }.dropLast(1) }

                    if (toReplace.isEmpty()) return@writeSession

                    val newMessages = prompt.messages.mapIndexed { msgIdx, msg ->
                        if (msg is Message.User) {
                            val newParts = msg.parts.mapIndexed { partIdx, part ->
                                if (part is MessagePart.Tool.Result && toReplace.any { it.msgIndex == msgIdx && it.partIndex == partIdx }) {
                                    MessagePart.Tool.Result(
                                        id = part.id,
                                        tool = part.tool,
                                        output = "[superseded - file was read again later]"
                                    )
                                } else part
                            }
                            msg.copy(parts = newParts)
                        } else msg
                    }

                    info("Replaced ${toReplace.size} superseded readFile results")
                    prompt = prompt.withMessages { newMessages }
                }
            }

            fun processResults(results: List<MessagePart.Tool.Result>): List<MessagePart.Tool.Result> {
                return results
            }

            suspend fun redactPrompt() {
                context.writeSession {
                    val newMessages = prompt.messages.map { msg ->
                        when (msg) {
                            is Message.User -> msg.copy(parts = msg.parts.map { redactRequestPart(it) })
                            is Message.Assistant -> msg.copy(parts = msg.parts.map { redactResponsePart(it) })
                            else -> msg
                        }
                    }
                    prompt = prompt.withMessages { newMessages }
                }
            }

            private fun redactRequestPart(part: MessagePart.RequestPart): MessagePart.RequestPart = when (part) {
                is MessagePart.Text -> part.copy(text = redaction.redactText(part.text))
                is MessagePart.Tool.Result -> part.copy(parts = part.parts.map { redactContentPart(it) })
                else -> part
            }

            private fun redactResponsePart(part: MessagePart.ResponsePart): MessagePart.ResponsePart = when (part) {
                is MessagePart.Text -> part.copy(text = redaction.redactText(part.text))
                else -> part
            }

            private fun redactContentPart(part: MessagePart.ContentPart): MessagePart.ContentPart = when (part) {
                is MessagePart.Text -> part.copy(text = redaction.redactText(part.text))
                else -> part
            }
        }

        val hooker = Hooker(llm())

        suspend fun callAndLog(iteration: Int): CallResult {
            hooker.redactPrompt()
            val response1 = llm().writeSession { requestLLMStreaming() }
            val response2 = response1.toList()
            val response = response2.toMessageResponse()
            llm().writeSession { appendPrompt { message(response) } }

            info(
                "Iteration: $iteration, Input: ${response.metaInfo.inputTokensCount}, " +
                        "Output: ${response.metaInfo.outputTokensCount}"
            )
            val barrier = tokenBarrier()
            val inputTokens = response.metaInfo.inputTokensCount ?: 0
            if (inputTokens > barrier) {
                info("ERROR: Token barrier exceeded (" + inputTokens + " > " + barrier + ")")
                return CallResult(response, emptyList(), false, tokenBarrierExceeded = true)
            }
            val toolCalls = response.parts.filterIsInstance<MessagePart.Tool.Call>()
            val violations = hooker.beforeExecution(toolCalls)
            if (violations.isNotEmpty()) {
                llm().writeSession {
                    appendPrompt { user("You've missed important step: ${violations.joinToString("; ")}") }
                }
                return CallResult(response, emptyList(), true)
            }
            return CallResult(response, toolCalls, toolCalls.isNotEmpty())
        }

        var iteration = 1
        var lastResponse: Message.Assistant? = null
        // Doc hint: <30 is of no interest to documentation, token barrier is of more importance
        while (iteration < 30) {
            val result = callAndLog(iteration)
            if (result.tokenBarrierExceeded) {
                val barrier = tokenBarrier()
                val textAnswer = result.response.parts
                    .filterIsInstance<MessagePart.Text>()
                    .joinToString("\n\n") { it.text }
                val errorMsg = "\n\n---\n\nERROR: Token barrier exceeded " +
                        "(" + (result.response.metaInfo.inputTokensCount ?: 0) + " > " + barrier + "). " +
                        "Please reduce the context size."
                return@functionalStrategy textAnswer + errorMsg
            }
            lastResponse = result.response
            if (result.toolCalls.isNotEmpty()) {
                executeTools(result.toolCalls).let { results ->
                    val processedResults = hooker.processResults(results.map { it.toMessagePart() })

                    val clarificationQuestion = processedResults.firstNotNullOfOrNull { result ->
                        result.output.removeSurrounding("\"")
                            .takeIf { it.startsWith("CLARIFICATION_REQUESTED:") }
                            ?.removePrefix("CLARIFICATION_REQUESTED:")?.trim()
                    }
                    if (clarificationQuestion != null)
                        return@functionalStrategy clarificationQuestion.replace("""\n""", "\n")
                    appendPrompt {
                        user { processedResults.forEach { toolResult(it) } }
                    }
                    hooker.removeSupersededReadFileResults()
                }
                llmCommon.saveCurrentPrompt(
                    promptFilePath(),
                    iteration,
                    llm().readSession { prompt.messages }
                )
            }

            if (!result.shouldGoOn) break

            iteration++
        }

        val finalText = lastResponse?.parts
            ?.filterIsInstance<MessagePart.Text>()
            ?.joinToString("\n\n") { it.text } ?: ""
        finalText
    },
    agentConfig = AIAgentConfig(
        prompt = Prompt.build(id = "agent-1") {
            val toolPrompts = activeTools.mapNotNull { tool ->
                prompts.getDescriptionByName(tool.name) // .apply {println(this)}
            }.ifEmpty { null }?.joinToString("\n\n------\n\n")
            system(
                "Ты агент-ассистент. Окажи максимальную поддержку" +
                        "У тебя есть следующие инструменты: \n\n$toolPrompts " +
                        "Если в вопросе указаны относительные пути, ищи эти файлы здесь: ${basePath()}"
            )
        },
        model = currentConfig().model(),
//        model = OpenAIModels.Chat.GPT5_4.copy(id = "qwen3.7-plus"),

        maxAgentIterations = 5
    ),
    toolRegistry = run {
        ToolRegistry {
            tools(activeTools)
        }
    },
    installFeatures = {
        install(EventHandler) {
            onToolCallStarting { eventContext ->
                val args = eventContext.toolArgs.entries.toList()
                    .joinToString("\n") { "${it.first}\n${it.second}" }
                info("Tool: ${eventContext.toolName}\n$args")
            }
        }
    }
)

if (mainCycle()) run {
    System.setProperty("org.slf4j.simpleLogger.defaultLogLevel", "error")
    System.setProperty("org.slf4j.simpleLogger.defaultLogLevel", "error")
    System.setProperty("org.slf4j.simpleLogger.log.ai.koog", "error")
    val promptFileObj = File(promptFilePath())
    if (!promptFileObj.exists()) {
        info("Prompt file not found: ${promptFileObj.absolutePath}")
        if (args.isEmpty()) {
            info("No command line argument provided, and 'prompt.md' doesn't exist in the current directory.")
        }
        kotlin.system.exitProcess(1)
    }
    info("start $version")
    val sandboxEnabled = activeTools.any { it.name == "runScript" }
    if (activeTools.any { it.name == "createFile" } && directModificationPathList().isEmpty()) {
        error("createFile tool is active but directModificationPathList is empty. Cannot proceed.")
    }
    val sandbox = if (sandboxEnabled) DockerSandbox().also { it.start() } else null
    try {
        val response =
            runBlocking { mainAgent().run(promptFileObj.readText()) }
        llmCommon.apply { outputAnswer(response, promptFileObj) }
    } finally {
        sandbox?.stop()
    }
    info("finish")
}

class CModels {
    val standardCapabilities: List<LLMCapability> = listOf(
        LLMCapability.Schema.JSON.Standard,
        LLMCapability.Completion,
        LLMCapability.Tools,
        LLMCapability.ToolChoice,
        LLMCapability.Vision.Image
    )
}

// ========== Tuning agent =============
// Doc hint: these providers are payed special attention, because they work from Russia
fun mainCycle() = true
fun promptFilePath() = args[0]

// Doc hint: Dashscope -- very cheap with their token plan, my preference
//Doc hint: settings are specific for Alibaba cloud provider
fun showFileWhileReadingDirectoryIf(file: File): Boolean =
    !file.name.startsWith(".") && file.extension != "proposal"

fun dockerVolumes() = mapOf(File("..").canonicalFile to "/workspace")
fun startReadLimit() = dotenv()["START_READ_LIMIT"]?.toIntOrNull() ?: 40000
fun scriptOutputLimit() = 100000
fun tokenBarrier(): Int = dotenv()["TOKEN_BARRIER"]?.toIntOrNull() ?: 100000

// Doc hint: the example contents, in this case used to build documentation for this copilot
fun predefinedCommand() = dotenv()["PREDEFINED_COMMAND"]
    ?: "echo Hello from process"

fun directModificationPathList(): List<String> {
    val hardcoded = listOf<String>(
    )
    val fromEnv = (dotenv()["DIRECT_MODIFICATION_PATH_LIST"] ?: "")
        .split(";")
        .map { it.trim() }
        .filter { it.isNotEmpty() }
    return (hardcoded + fromEnv).distinct()
}

fun allowRewriting(): Boolean {
    val hasDirectPaths = directModificationPathList().isNotEmpty()
    val filter = toolsOnly()
    val hasModifyFile = if (filter == null) {
        true
    } else {
        matchesFilter("modifyFile", filter)
    }
    return hasDirectPaths && !hasModifyFile
}

fun basePath() = File("..").absolutePath

fun toolsOnly(): String? = dotenv()["TOOLS_ONLY"]

fun llms(): LLMs =
    LLMs(
        general = dotenv()["LLM_GENERAL"] ?: "qwen/qwen3.7-plus",
        search = dotenv()["LLM_SEARCH"],
        vision = dotenv()["LLM_VISION"],
        thinking = dotenv()["LLM_THINKING"]?.toBoolean() ?: true
    )