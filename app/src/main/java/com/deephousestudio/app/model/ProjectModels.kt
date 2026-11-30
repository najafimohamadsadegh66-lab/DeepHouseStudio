package com.deephousestudio.app.model

enum class DeepHousePreset(
    val titleFa: String,
    val descriptionFa: String,
    val defaultBpm: Int
) {
    DEEP_HOUSE_GROOVE(
        titleFa = "گروو دیپ هاوس (Deep House Groove)",
        descriptionFa = "ریتم کوبنده چهارضربی، بیس عمیق و آکوردهای ملایم برای شروع سریع",
        defaultBpm = 122
    ),
    MELODIC_DEEP_HOUSE(
        titleFa = "دیپ هاوس ملودیک (Melodic Deep House)",
        descriptionFa = "ملودی احساسی با پیانو الکتریک و حرکت آکورد گرم",
        defaultBpm = 120
    ),
    ATMOSPHERIC_DEEP_HOUSE(
        titleFa = "دیپ هاوس اتمسفریک (Atmospheric Deep House)",
        descriptionFa = "پدهای فضایی و حال‌وهوای آرام و عمیق",
        defaultBpm = 118
    ),
    CLASSIC_DEEP_HOUSE(
        titleFa = "دیپ هاوس کلاسیک (Classic Deep House)",
        descriptionFa = "ریتم کلاسیک کلاب با بیس پرانرژی و آکوردهای کوتاه",
        defaultBpm = 124
    )
}

data class StudioProject(
    val id: String,
    val name: String,
    val bpm: Int,
    val preset: DeepHousePreset
)
