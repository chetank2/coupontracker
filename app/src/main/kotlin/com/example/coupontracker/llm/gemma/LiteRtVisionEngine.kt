package com.example.coupontracker.llm.gemma

import java.io.File

/** Exact LiteRT-LM 0.18.1 JVM signatures. Its Java 21 AAR is runtime-only in our Java 17 build. */
internal class LiteRtVisionEngine(model: File, cache: File) : LiteRtImageSession {
    private fun type(name: String) = Class.forName("com.google.ai.edge.litertlm.$name")

    private val engineType = type("Engine")
    private val contentsType = type("Contents")
    private val textType = type("Content\$Text")
    private val conversationType = type("ConversationConfig")
    private val engine: AutoCloseable

    init {
        val severity = type("LogSeverity")
        val companion = engineType.getField("Companion").get(null)
        companion.javaClass.getMethod("setNativeMinLogSeverity", severity)
            .invoke(companion, severity.getField("INFINITY").get(null))
        val backend = type("Backend")
        val cpu = type("Backend\$CPU").getConstructor().newInstance()
        val configType = type("EngineConfig")
        val config = configType.getConstructor(
            String::class.java, backend, backend, backend, Int::class.javaObjectType,
            Int::class.javaObjectType, String::class.java
        ).newInstance(model.absolutePath, cpu, cpu, null, 2048, 1, cache.absolutePath)
        engine = engineType.getConstructor(configType).newInstance(config) as AutoCloseable
        try {
            engineType.getMethod("initialize").invoke(engine)
        } catch (error: Throwable) {
            runCatching { engine.close() }
            throw error
        }
    }

    override fun generate(png: ByteArray, prompt: String, outputTokens: Int): String {
        val parts = listOf(
            type("Content\$ImageBytes").getConstructor(ByteArray::class.java).newInstance(png),
            textType.getConstructor(String::class.java).newInstance(prompt)
        )
        val companion = contentsType.getField("Companion").get(null)
        val data = companion.javaClass.getMethod("of", List::class.java).invoke(companion, parts)
        val samplerType = type("SamplerConfig")
        val sampler = samplerType.getConstructor(
            Int::class.java, Double::class.java, Double::class.java, Int::class.java
        ).newInstance(1, 1.0, 0.1, 1)
        val config = conversationType.getConstructor(
            contentsType, List::class.java, List::class.java, samplerType
        ).newInstance(null, emptyList<Any>(), emptyList<Any>(), sampler)
        val conversation = engineType.getMethod("createConversation", conversationType)
            .invoke(engine, config) as AutoCloseable
        return conversation.use {
            val message = it.javaClass.getMethod(
                "sendMessage", contentsType, Map::class.java, type("RepetitionPenaltyConfig"),
                type("NoRepeatNgramConfig"), type("SuppressTokensConfig"), Int::class.javaObjectType
            ).invoke(it, data, emptyMap<String, Any>(), null, null, null, outputTokens)
            val messageType = type("Message")
            require(messageType.getMethod("getRole").invoke(message) == type("Role").getField("MODEL").get(null))
            require((messageType.getMethod("getToolCalls").invoke(message) as List<*>).isEmpty())
            require((messageType.getMethod("getChannels").invoke(message) as Map<*, *>).isEmpty())
            val contents = messageType.getMethod("getContents").invoke(message)
            val part = (contentsType.getMethod("getContents").invoke(contents) as List<*>).single()
            require(textType.isInstance(part))
            textType.getMethod("getText").invoke(part) as String
        }
    }

    override fun close() = engine.close()
}
