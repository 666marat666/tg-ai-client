package com.tgaiclient.ai

import com.tgaiclient.data.prefs.AiProvider

data class AiModelOption(
    val id: String,
    val subtitle: String
)

object AiModelCatalog {
    val geminiPresets: List<AiModelOption> = listOf(
        AiModelOption("gemini-4-hydrogen", "Gemini 4 · Рекомендуемый баланс скорости и ума"),
        AiModelOption("gemini-4-neon", "Gemini 4 Flagship · Глубокие рассуждения, 1M контекст"),
        AiModelOption("gemini-4-carbon", "Gemini 4 · Сложная логика и структурный анализ"),
        AiModelOption("gemini-3.8-flash", "Gemini 3.8 Flash · Быстрая модель поколения 3.8"),
        AiModelOption("gemini-3.5-flash", "Gemini 3.5 Flash · Высокая скорость, мультимодальность"),
        AiModelOption("gemini-3.5-flash-lite", "Gemini 3.5 Flash-Lite · Сверхбыстрая и экономная"),
        AiModelOption("gemini-3-pro", "Gemini 3 Pro · Продвинутый анализ"),
        AiModelOption("gemini-2.5-flash", "Gemini 2.5 Flash · Классическая стабильная версия")
    )

    val openAiPresets: List<AiModelOption> = listOf(
        AiModelOption("gpt-6.2-sol", "GPT-6.2 Sol · Рекомендуемая основная модель OpenAI"),
        AiModelOption("gpt-6.3-astra", "GPT-6.3 Astra · Флагман для самого глубокого анализа"),
        AiModelOption("gpt-6.1-terra", "GPT-6.1 Terra · Быстрая модель для живого текста и фото"),
        AiModelOption("gpt-6-luna", "GPT-6 Luna · Лёгкая и сверхбыстрая модель"),
        AiModelOption("gpt-5", "GPT-5 · Поколение GPT-5"),
        AiModelOption("gpt-5-mini", "GPT-5 Mini · Быстрая и недорогая GPT-5")
    )

    fun presetsFor(provider: AiProvider): List<AiModelOption> {
        return when (provider) {
            AiProvider.GEMINI -> geminiPresets
            AiProvider.OPENAI -> openAiPresets
        }
    }
}
