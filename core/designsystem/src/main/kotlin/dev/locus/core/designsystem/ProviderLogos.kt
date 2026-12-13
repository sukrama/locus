package dev.locus.core.designsystem

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Provider and model-family marks, converted from LobeHub Icons (MIT). See core/designsystem/NOTICE.md
 * for the source, licence and trademark note. [mono] marks are single-colour in the source and get
 * tinted with the theme's content colour, so black marks (OpenAI, Anthropic, Ollama…) invert in dark mode.
 */
enum class BrandLogo(@DrawableRes val res: Int, val mono: Boolean) {
    OpenAI(R.drawable.logo_openai, mono = true),
    Anthropic(R.drawable.logo_anthropic, mono = true),
    Claude(R.drawable.logo_claude, mono = false),
    Gemini(R.drawable.logo_gemini, mono = false),
    Gemma(R.drawable.logo_gemma, mono = false),
    OpenRouter(R.drawable.logo_openrouter, mono = true),
    Groq(R.drawable.logo_groq, mono = true),
    Ollama(R.drawable.logo_ollama, mono = true),
    LmStudio(R.drawable.logo_lmstudio, mono = true),
    Mistral(R.drawable.logo_mistral, mono = false),
    DeepSeek(R.drawable.logo_deepseek, mono = false),
    Meta(R.drawable.logo_meta, mono = false),
    Qwen(R.drawable.logo_qwen, mono = false),
    XAI(R.drawable.logo_xai, mono = true),
    Grok(R.drawable.logo_grok, mono = true),
    Muse(R.drawable.logo_muse, mono = false),
    Glm(R.drawable.logo_glm, mono = false),
    MiMo(R.drawable.logo_mimo, mono = true),
    MiniMax(R.drawable.logo_minimax, mono = false),
    Kimi(R.drawable.logo_kimi, mono = true),
    Nemotron(R.drawable.logo_nemotron, mono = false),
    Cohere(R.drawable.logo_cohere, mono = false),
    Ai21(R.drawable.logo_ai21, mono = true),
    Perplexity(R.drawable.logo_perplexity, mono = false),
    Stability(R.drawable.logo_stability, mono = false),
    Flux(R.drawable.logo_flux, mono = true),
    Ideogram(R.drawable.logo_ideogram, mono = true),
    Recraft(R.drawable.logo_recraft, mono = true),
    Runway(R.drawable.logo_runway, mono = true),
    Luma(R.drawable.logo_luma, mono = true),
    Pika(R.drawable.logo_pika, mono = true),
    Kling(R.drawable.logo_kling, mono = false),
    Hailuo(R.drawable.logo_hailuo, mono = false),
    ElevenLabs(R.drawable.logo_elevenlabs, mono = true),
    Suno(R.drawable.logo_suno, mono = true),
    Midjourney(R.drawable.logo_midjourney, mono = true),
    Doubao(R.drawable.logo_doubao, mono = false),
    Hunyuan(R.drawable.logo_hunyuan, mono = false),
    Baichuan(R.drawable.logo_baichuan, mono = false),
    Yi(R.drawable.logo_yi, mono = true),
    InternLm(R.drawable.logo_internlm, mono = false),
    StepFun(R.drawable.logo_stepfun, mono = false),
    SenseNova(R.drawable.logo_sensenova, mono = false),
    Wenxin(R.drawable.logo_wenxin, mono = false),
    Spark(R.drawable.logo_spark, mono = false),
    Nova(R.drawable.logo_nova, mono = true),
    Dbrx(R.drawable.logo_dbrx, mono = false),
    Arcee(R.drawable.logo_arcee, mono = false),
    Liquid(R.drawable.logo_liquid, mono = true),
    Inception(R.drawable.logo_inception, mono = true),
    NousResearch(R.drawable.logo_nousresearch, mono = true),
    Tii(R.drawable.logo_tii, mono = false),
    Reka(R.drawable.logo_reka, mono = true),
    Inflection(R.drawable.logo_inflection, mono = true),
    DeepMind(R.drawable.logo_deepmind, mono = false),
    Together(R.drawable.logo_together, mono = false),
    Fireworks(R.drawable.logo_fireworks, mono = false),
    Cerebras(R.drawable.logo_cerebras, mono = true),
    SambaNova(R.drawable.logo_sambanova, mono = false),
    Hyperbolic(R.drawable.logo_hyperbolic, mono = false),
    DeepInfra(R.drawable.logo_deepinfra, mono = false),
    Novita(R.drawable.logo_novita, mono = false),
    SiliconCloud(R.drawable.logo_siliconcloud, mono = false),
    Chutes(R.drawable.logo_chutes, mono = true),
    Venice(R.drawable.logo_venice, mono = false),
    Replicate(R.drawable.logo_replicate, mono = true),
    Fal(R.drawable.logo_fal, mono = false),
    Baseten(R.drawable.logo_baseten, mono = true),
    Lambda(R.drawable.logo_lambda, mono = true),
    Nebius(R.drawable.logo_nebius, mono = true),
    Azure(R.drawable.logo_azure, mono = false),
    Bedrock(R.drawable.logo_bedrock, mono = false),
    VertexAi(R.drawable.logo_vertexai, mono = false),
    AlibabaCloud(R.drawable.logo_alibabacloud, mono = false),
    VolcEngine(R.drawable.logo_volcengine, mono = false),
    Baidu(R.drawable.logo_baidu, mono = false),
    Tencent(R.drawable.logo_tencent, mono = false),
    Huawei(R.drawable.logo_huawei, mono = false),
    WorkersAi(R.drawable.logo_workersai, mono = false),
    ModelScope(R.drawable.logo_modelscope, mono = false),
    ZenMux(R.drawable.logo_zenmux, mono = true),
    AiHubMix(R.drawable.logo_aihubmix, mono = false),
    GmiCloud(R.drawable.logo_gmicloud, mono = true),
    Anyscale(R.drawable.logo_anyscale, mono = false),
    Friendli(R.drawable.logo_friendli, mono = true),
    Kluster(R.drawable.logo_kluster, mono = true),
    Parasail(R.drawable.logo_parasail, mono = true),
    Featherless(R.drawable.logo_featherless, mono = false),
    IoNet(R.drawable.logo_ionet, mono = true),

    // Services the agent can use (Settings → Integrations). Netlify's mark is from Material Icon Theme (MIT).
    Firecrawl(R.drawable.logo_firecrawl, mono = false),
    Tavily(R.drawable.logo_tavily, mono = false),
    Brave(R.drawable.logo_brave, mono = false),
    Exa(R.drawable.logo_exa, mono = true),
    GitHub(R.drawable.logo_github, mono = true),
    Vercel(R.drawable.logo_vercel, mono = true),
    Netlify(R.drawable.logo_netlify, mono = false),
    Cloudflare(R.drawable.logo_cloudflare, mono = false),

    // Simple Icons (CC0), for services LobeHub Icons doesn't cover.
    Telegram(R.drawable.logo_telegram, mono = false),
    Supabase(R.drawable.logo_supabase, mono = false),
    Render(R.drawable.logo_render, mono = true),
    Ntfy(R.drawable.logo_ntfy, mono = false),

    // MCP server templates (Library → Connectors). Simple Icons (CC0) unless noted.
    GitLab(R.drawable.logo_gitlab, mono = false),
    Sentry(R.drawable.logo_sentry, mono = true),
    Linear(R.drawable.logo_linear, mono = false),
    Notion(R.drawable.logo_notion, mono = true),
    Atlassian(R.drawable.logo_atlassian, mono = false),
    Stripe(R.drawable.logo_stripe, mono = false),
    Neon(R.drawable.logo_neon, mono = false),
    Prisma(R.drawable.logo_prisma, mono = true),
    HuggingFace(R.drawable.logo_huggingface, mono = false),
    Postman(R.drawable.logo_postman, mono = false),
    PostHog(R.drawable.logo_posthog, mono = true),
    Grafana(R.drawable.logo_grafana, mono = false),
    Railway(R.drawable.logo_railway, mono = true),
    MongoDB(R.drawable.logo_mongodb, mono = false),

    // LobeHub Icons (MIT): Google (for Stitch), Microsoft (Learn) and AWS (Knowledge).
    Google(R.drawable.logo_google, mono = false),
    Microsoft(R.drawable.logo_microsoft, mono = false),
    Aws(R.drawable.logo_aws, mono = true),

    // External coding agents (Agents screen), from the ACP registry's icon.svg per agent (Apache-2.0).
    AgentClaude(R.drawable.logo_agent_claude, mono = true),
    AgentCodex(R.drawable.logo_agent_codex, mono = true),
    AgentGemini(R.drawable.logo_agent_gemini, mono = true),
    AgentOpenCode(R.drawable.logo_agent_opencode, mono = true),
    AgentKiro(R.drawable.logo_agent_kiro, mono = true),
    AgentCopilot(R.drawable.logo_agent_copilot, mono = true),
    AgentAntigravity(R.drawable.logo_agent_antigravity, mono = true),
}

/** An integration's logo by its id ("github", "vercel"…), or null for ones without a brand mark (email). */
fun integrationLogo(id: String): BrandLogo? = when (id.lowercase()) {
    "firecrawl" -> BrandLogo.Firecrawl
    "tavily" -> BrandLogo.Tavily
    "brave" -> BrandLogo.Brave
    "exa" -> BrandLogo.Exa
    "github" -> BrandLogo.GitHub
    "vercel" -> BrandLogo.Vercel
    "netlify" -> BrandLogo.Netlify
    "cloudflare" -> BrandLogo.Cloudflare
    "telegram" -> BrandLogo.Telegram
    "supabase" -> BrandLogo.Supabase
    "render" -> BrandLogo.Render
    "ntfy" -> BrandLogo.Ntfy
    else -> null
}

/** An integration's leading tile: its logo, or a plain icon for ones without a brand mark (email, Gotify, Matrix, webhook). */
@Composable
fun IntegrationIcon(id: String, modifier: Modifier = Modifier, size: Dp = 36.dp) {
    val logo = integrationLogo(id)
    if (logo != null) LogoTile(logo, modifier, size = size)
    // Round like the logo tiles beside it.
    else Box(
        modifier.size(size).background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape).border(0.5.dp, Locus.colors.hairline, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            when (id.lowercase()) {
                "email" -> LocusIcons.Mail
                // Gotify is the user's own server; a webhook posts to a URL.
                "gotify" -> LocusIcons.Server
                "webhook" -> LocusIcons.Globe
                // A Matrix bot posts into a chat room.
                "matrix" -> LocusIcons.Chats
                else -> LocusIcons.Plug
            },
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(size * 0.56f),
        )
    }
}

/**
 * An MCP template's logo by its id (see McpTemplates in core/data): the integration marks, plus the
 * developer services only offered as MCP servers. Null for ones drawn with a plain icon.
 */
fun connectorLogo(id: String): BrandLogo? = integrationLogo(id) ?: when (id.lowercase()) {
    "gitlab" -> BrandLogo.GitLab
    "sentry" -> BrandLogo.Sentry
    "linear" -> BrandLogo.Linear
    "notion" -> BrandLogo.Notion
    "atlassian" -> BrandLogo.Atlassian
    "stripe" -> BrandLogo.Stripe
    "neon" -> BrandLogo.Neon
    "prisma" -> BrandLogo.Prisma
    "huggingface" -> BrandLogo.HuggingFace
    "postman" -> BrandLogo.Postman
    "posthog" -> BrandLogo.PostHog
    "grafana" -> BrandLogo.Grafana
    "railway" -> BrandLogo.Railway
    "mongodb" -> BrandLogo.MongoDB
    "stitch" -> BrandLogo.Google
    "microsoft-learn" -> BrandLogo.Microsoft
    "aws-knowledge" -> BrandLogo.Aws
    "cloudflare-docs" -> BrandLogo.Cloudflare
    "brave-local" -> BrandLogo.Brave
    else -> null
}

/** Ids drawn with a plain icon because they have no brand mark here. */
val CONNECTOR_PLAIN_ICONS = setOf("custom", "context7", "deepwiki", "filesystem", "git", "fetch", "memory", "home-assistant", "todoist", "nextcloud")

/** The plain icon for a connector without a brand mark. */
private fun connectorFallbackIcon(id: String) = when (id.lowercase()) {
    "home-assistant" -> LocusIcons.Home
    "todoist" -> LocusIcons.Check
    "nextcloud" -> LocusIcons.Layers
    "filesystem" -> LocusIcons.Folder
    "git" -> LocusIcons.Branch
    "fetch" -> LocusIcons.Globe
    "memory" -> LocusIcons.Note
    "context7", "deepwiki" -> LocusIcons.Library
    else -> LocusIcons.Server
}

/**
 * A connector or template's leading tile, by its template or integration [id]: its logo, or a plain
 * icon on the same round tile. With a [name] and no logo or plain icon for [id] (a custom server,
 * where [id] is usually null), the name's first letter instead. [contentDescription] is what TalkBack
 * reads for the tile; leave it null where the name is read right beside it anyway.
 */
@Composable
fun ConnectorIcon(id: String?, modifier: Modifier = Modifier, size: Dp = 36.dp, name: String? = null, contentDescription: String? = null) {
    val described = if (contentDescription == null) modifier else modifier.semantics { this.contentDescription = contentDescription }
    Box(described) {
        val logo = id?.let(::connectorLogo)
        val plain = id != null && id.lowercase() in CONNECTOR_PLAIN_ICONS
        when {
            logo != null -> LogoTile(logo, size = size)
            !plain && name != null -> MonogramTile(name, size)
            else -> Box(
                Modifier.size(size).background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape).border(0.5.dp, Locus.colors.hairline, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(connectorFallbackIcon(id.orEmpty()), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(size * 0.56f))
            }
        }
    }
}

/** [text]'s first letter or digit on the neutral round tile the logos use. Decorative. */
@Composable
private fun MonogramTile(text: String, size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(size)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape)
            .border(0.5.dp, Locus.colors.hairline, CircleShape)
            .clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        Text(
            monogram(text),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.Bold,
            fontSize = (size.value * 0.45f).sp,
        )
    }
}

/** The letter a monogram shows: the first letter or digit of [text], upper-cased; "?" when it has none. */
fun monogram(text: String): String = text.trim().firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?"

/**
 * The provider's logo from its name and base URL, or null (callers fall back to the monogram).
 * Hosts that serve an OpenAI-compatible path ("…/openai/…": Gemini, Groq) are checked before OpenAI.
 */
fun providerLogo(name: String, baseUrl: String, onDevice: Boolean): BrandLogo? {
    if (onDevice) return null
    val n = (name + " " + baseUrl).lowercase()
    return when {
        "generativelanguage" in n || "gemini" in n -> BrandLogo.Gemini
        "anthropic" in n || "claude" in n -> BrandLogo.Anthropic
        "openrouter" in n -> BrandLogo.OpenRouter
        "groq" in n -> BrandLogo.Groq
        "deepseek" in n -> BrandLogo.DeepSeek
        "mistral" in n -> BrandLogo.Mistral
        "x.ai" in n || "xai" in n || "grok" in n -> BrandLogo.XAI
        "dashscope" in n || "qwen" in n -> BrandLogo.Qwen
        "muse" in n -> BrandLogo.Muse
        "zhipu" in n || "chatglm" in n || "glm" in n -> BrandLogo.Glm
        "mimo" in n || "xiaomi" in n -> BrandLogo.MiMo
        "minimax" in n -> BrandLogo.MiniMax
        "moonshot" in n || "kimi" in n -> BrandLogo.Kimi
        "nvidia" in n || "nemotron" in n -> BrandLogo.Nemotron
        "ollama" in n || ":11434" in n -> BrandLogo.Ollama
        "lm studio" in n || "lmstudio" in n || ":1234" in n -> BrandLogo.LmStudio
        "openai" in n || "chatgpt" in n -> BrandLogo.OpenAI
        else -> null
    }
}

private val OPENAI_REASONING = Regex("""(^|[/:])o\d""")

/**
 * The model family's logo from a model id ("claude-opus-4-6-thinking", "openai/gpt-4o",
 * "meta-llama/llama-4-scout", "gemma-4-e2b"…), or null when the family isn't known.
 * DeepSeek comes before Qwen/Llama because its distills are named "deepseek-r1-distill-qwen-…".
 */
fun modelLogo(model: String): BrandLogo? {
    val m = model.trim().lowercase()
    if (m.isEmpty()) return null
    return when {
        "muse" in m -> BrandLogo.Muse
        "claude" in m -> BrandLogo.Claude
        "deepseek" in m -> BrandLogo.DeepSeek
        "gemma" in m -> BrandLogo.Gemma
        "gemini" in m -> BrandLogo.Gemini
        "grok" in m -> BrandLogo.Grok
        listOf("mistral", "mixtral", "codestral", "ministral", "pixtral", "magistral", "devstral").any { it in m } -> BrandLogo.Mistral
        "qwen" in m || "qwq" in m -> BrandLogo.Qwen
        "glm" in m || "chatglm" in m -> BrandLogo.Glm
        "mimo" in m -> BrandLogo.MiMo
        "hailuo" in m -> BrandLogo.Hailuo
        "minimax" in m || "abab" in m -> BrandLogo.MiniMax
        "kimi" in m || "moonshot" in m -> BrandLogo.Kimi
        "nemotron" in m -> BrandLogo.Nemotron
        "llama" in m -> BrandLogo.Meta
        "gpt" in m || m.startsWith("openai/") || OPENAI_REASONING.containsMatchIn(m) ||
            m.startsWith("dall-e") || m.startsWith("text-embedding") || m.startsWith("whisper") -> BrandLogo.OpenAI
        else -> null
    }
}

/**
 * The "Continue with ChatGPT" button from OpenAI's Sign in with ChatGPT guidelines
 * (developers.openai.com/siwc/ui-ux-guidelines): the approved label with the ChatGPT mark, black on
 * light themes and white on dark ones (both approved formats).
 */
@Composable
fun ContinueWithChatGptButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, busy: Boolean = false) {
    val dark = Locus.isDark
    val container = if (dark) Color.White else Color.Black // design-exception: OpenAI brand rules, black or white button
    val content = if (dark) Color.Black else Color.White // design-exception: OpenAI brand rules, black or white button
    Button(
        onClick = onClick,
        enabled = enabled && !busy,
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = container,
            contentColor = content,
            disabledContainerColor = container.copy(alpha = 0.6f),
            disabledContentColor = content.copy(alpha = 0.8f),
        ),
    ) {
        Icon(painterResource(BrandLogo.OpenAI.res), contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(Spacing.sm))
        Text(stringResource(if (busy) R.string.designsystem_chatgpt_waiting else R.string.designsystem_chatgpt_continue), style = MaterialTheme.typography.labelLarge)
    }
}

/** A logo on a neutral circular tile with a hairline edge, so it reads in light and dark. Decorative. */
@Composable
fun LogoTile(logo: BrandLogo, modifier: Modifier = Modifier, size: Dp = 32.dp) {
    Box(
        modifier
            .size(size)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape)
            .border(0.5.dp, Locus.colors.hairline, CircleShape)
            .clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        // A logo that fails to load must never take the screen down with it.
        val painter = runCatching { painterResource(logo.res) }.getOrNull()
        if (painter != null) Icon(
            painter,
            contentDescription = null,
            tint = if (logo.mono) MaterialTheme.colorScheme.onSurface else Color.Unspecified,
            modifier = Modifier.size(size * 0.58f),
        )
    }
}

/**
 * A model's family logo for model lists; unknown families get the first letter on the same neutral
 * tile. Decorative: the model id is shown next to it.
 */
@Composable
fun ModelLogo(model: String, modifier: Modifier = Modifier, size: Dp = 24.dp) {
    val logo = modelLogo(model)
    if (logo != null) {
        LogoTile(logo, modifier, size)
        return
    }
    MonogramTile(model.substringAfterLast('/'), size, modifier)
}
