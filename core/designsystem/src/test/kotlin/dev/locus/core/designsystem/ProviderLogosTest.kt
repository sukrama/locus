package dev.locus.core.designsystem

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ProviderLogosTest {
    @Test
    fun modelFamilies() {
        assertEquals(BrandLogo.Claude, modelLogo("claude-opus-4-6-thinking"))
        assertEquals(BrandLogo.Claude, modelLogo("anthropic/claude-sonnet-4.5"))
        assertEquals(BrandLogo.OpenAI, modelLogo("gpt-4o-mini"))
        assertEquals(BrandLogo.OpenAI, modelLogo("o3-mini"))
        assertEquals(BrandLogo.OpenAI, modelLogo("openai/o1"))
        assertEquals(BrandLogo.OpenAI, modelLogo("openai/gpt-oss-120b"))
        assertEquals(BrandLogo.Gemini, modelLogo("models/gemini-2.5-flash"))
        assertEquals(BrandLogo.Gemma, modelLogo("gemma-4-e2b"))
        assertEquals(BrandLogo.Meta, modelLogo("meta-llama/llama-4-scout-17b-16e-instruct"))
        assertEquals(BrandLogo.Qwen, modelLogo("qwen/qwen3-32b"))
        assertEquals(BrandLogo.DeepSeek, modelLogo("deepseek-r1-distill-llama-70b"))
        assertEquals(BrandLogo.Mistral, modelLogo("mixtral-8x7b"))
        assertEquals(BrandLogo.Grok, modelLogo("grok-4"))
        assertEquals(BrandLogo.Muse, modelLogo("muse-spark-1.3"))
        assertEquals(BrandLogo.Glm, modelLogo("glm-4.6"))
        assertEquals(BrandLogo.MiMo, modelLogo("mimo-v2.6-flash-free"))
        assertEquals(BrandLogo.MiniMax, modelLogo("minimax-m2"))
        assertEquals(BrandLogo.Kimi, modelLogo("moonshotai/kimi-k2-instruct"))
        assertEquals(BrandLogo.Nemotron, modelLogo("nemotron-3.5-lightning-free"))
        assertEquals(BrandLogo.Cohere, modelLogo("command-r-plus"))
        assertEquals(BrandLogo.Perplexity, modelLogo("sonar-pro"))
        assertEquals(BrandLogo.Hailuo, modelLogo("minimax/hailuo-02"))
        assertEquals(BrandLogo.Spark, modelLogo("spark-max"))
        assertEquals(BrandLogo.Muse, modelLogo("muse-spark-1.3"))
        assertEquals(BrandLogo.NousResearch, modelLogo("nousresearch/hermes-4-405b"))
        assertEquals(BrandLogo.Tii, modelLogo("tiiuae/falcon-3-10b"))
        assertEquals(BrandLogo.Nova, modelLogo("amazon.nova-pro-v1:0"))
        assertNull(modelLogo(""))
    }

    @Test
    fun providers() {
        assertEquals(BrandLogo.Gemini, providerLogo("Gemini", "https://generativelanguage.googleapis.com/v1beta/openai/", false))
        assertEquals(BrandLogo.Groq, providerLogo("Groq", "https://api.groq.com/openai/v1", false))
        assertEquals(BrandLogo.OpenAI, providerLogo("OpenAI", "https://api.openai.com/v1", false))
        assertEquals(BrandLogo.OpenAI, providerLogo("ChatGPT (your plan)", "", false))
        assertEquals(BrandLogo.Anthropic, providerLogo("Anthropic", "https://api.anthropic.com", false))
        assertEquals(BrandLogo.OpenRouter, providerLogo("OpenRouter", "https://openrouter.ai/api/v1", false))
        assertEquals(BrandLogo.Ollama, providerLogo("Local", "http://192.168.1.5:11434/v1", false))
        assertEquals(BrandLogo.LmStudio, providerLogo("LM Studio", "http://localhost:1234/v1", false))
        assertEquals(BrandLogo.Kimi, providerLogo("Moonshot", "https://api.moonshot.ai/v1", false))
        assertEquals(BrandLogo.Glm, providerLogo("Zhipu", "https://open.bigmodel.cn/api/paas/v4", false))
        assertEquals(BrandLogo.Together, providerLogo("Together", "https://api.together.xyz/v1", false))
        assertEquals(BrandLogo.Cerebras, providerLogo("Cerebras", "https://api.cerebras.ai/v1", false))
        assertEquals(BrandLogo.SiliconCloud, providerLogo("SiliconFlow", "https://api.siliconflow.cn/v1", false))
        assertEquals(BrandLogo.Bedrock, providerLogo("Bedrock", "https://bedrock-runtime.us-east-1.amazonaws.com", false))
        assertNull(providerLogo("My box", "https://example.com/v1", false))
        assertNull(providerLogo("Gemma", "", true))
    }
}
