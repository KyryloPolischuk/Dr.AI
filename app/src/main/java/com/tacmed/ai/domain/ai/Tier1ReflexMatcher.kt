package com.tacmed.ai.domain.ai

import com.tacmed.ai.domain.safety.ClinicalTrigger
import com.tacmed.ai.domain.safety.MarchStage
import com.tacmed.ai.domain.safety.RecommendedWidget

/**
 * Deterministic reflex match returned by Tier 1 in <20 ms.
 */
data class Tier1ReflexMatch(
    val ruleId: String,
    val titleUk: String,
    val directiveUk: String,
    val marchStage: MarchStage,
    val clinicalTrigger: ClinicalTrigger,
    val recommendedWidget: RecommendedWidget,
    val matchedMarker: String,
    val latencyMs: Double
)

/**
 * Tier 1 Zero-Latency Reflex Matcher (<20 ms).
 * Uses pre-compiled Unicode-aware (?iu) Ukrainian regular expressions to intercept
 * immediately life-threatening markers without waiting for vector scoring or LLM inference.
 */
class Tier1ReflexMatcher {

    private data class ReflexRule(
        val id: String,
        val titleUk: String,
        val pattern: Regex,
        val marchStage: MarchStage,
        val trigger: ClinicalTrigger,
        val widget: RecommendedWidget,
        val directiveUk: String
    )

    private val rules: List<ReflexRule> = listOf(
        ReflexRule(
            id = "reflex_massive_hemorrhage",
            titleUk = "КРИТИЧНИЙ ПРОТОКОЛ M — МАСИВНА КРОВОТЕЧА",
            pattern = Regex(
                "(?iu)(масивн\\p{L}*\\s+кровотеч\\p{L}*|артеріальн\\p{L}*\\s+кровотеч\\p{L}*|сильн\\p{L}*\\s+кровотеч\\p{L}*|фонтану\\p{L}*\\s+кров|хлищ\\p{L}*\\s+кров|пульсу\\p{L}*\\s+кров|відірвал\\p{L}*\\s+(рук\\p{L}*|ног\\p{L}*|кінцівк\\p{L}*)|травматичн\\p{L}*\\s+ампутац\\p{L}*|кровотеч\\p{L}*\\s+з\\s+артер\\p{L}*|накласти\\s+турнікет|терміново\\s+турнікет)"
            ),
            marchStage = MarchStage.MASSIVE_HEMORRHAGE,
            trigger = ClinicalTrigger.MASSIVE_HEMORRHAGE,
            widget = RecommendedWidget.TOURNIQUET_TIMER,
            directiveUk = buildString {
                append("🚨 НЕГАЙНА ДІЯ (M — Масивна кровотеча):\n")
                append("1. Накладіть турнікет (CAT / SOFTT-W) максимально високо і туго на кінцівку (5–7 см вище рани, не на суглоб).\n")
                append("2. Закручуйте вороток до повної зупинки кровотечі та зникнення пульсу дистальніше.\n")
                append("3. Запустіть таймер турнікета нижче та зафіксуйте точний час (ЧЧ:ХХ).\n")
                append("4. Якщо кровотеча у вузловій зоні (пах/пахва/шия) — негайно тампонуйте гемостатичним бинтом із прямим тиском 3+ хв.\n\n")
                append("⛔ БЕЗПЕКА: Заборонено давати Ібупрофен, Аспірин або інші НПЗЗ при кровотечі!")
            }
        ),
        ReflexRule(
            id = "reflex_cardiac_respiratory_arrest",
            titleUk = "КРИТИЧНИЙ ПРОТОКОЛ R — ЗУПИНКА ДИХАННЯ / ПУЛЬСУ (СЛР)",
            pattern = Regex(
                "(?iu)(немає\\s+пульсу|нема\\s+пульсу|відсутн\\p{L}*\\s+пульс\\p{L}*|не\\s+дихає|перестав\\s+дихати|зупинк\\p{L}*\\s+диханн\\p{L}*|зупинк\\p{L}*\\s+серц\\p{L}*|серце\\s+не\\s+б.?ється|клінічн\\p{L}*\\s+смерт\\p{L}*|негайн\\p{L}*\\s+слр)"
            ),
            marchStage = MarchStage.RESPIRATION,
            trigger = ClinicalTrigger.NO_BREATHING_OR_PULSE,
            widget = RecommendedWidget.CPR_METRONOME,
            directiveUk = buildString {
                append("🚨 НЕГАЙНА ДІЯ (СЛР 30:2 — 110 уд/хв):\n")
                append("1. Покладіть постраждалого на спину на тверду рівну поверхню.\n")
                append("2. Увімкніть метроном СЛР нижче (110 натискань/хв із вібровідгуком).\n")
                append("3. Виконуйте 30 натискань на центр грудини глибиною 5–6 см → 2 контрольних вдихи.\n")
                append("4. Мінімізуйте паузи (<10 сек), продовжуйте до появи самостійного дихання або прибуття медиків.\n\n")
                append("⛔ БЕЗПЕКА: Будь-які пероральні препарати (CWMP/IFAK) суворо заборонені!")
            }
        ),
        ReflexRule(
            id = "reflex_penetrating_torso_trauma",
            titleUk = "КРИТИЧНИЙ ПРОТОКОЛ R — ПРОНИКАЮЧЕ ПОРАНЕННЯ ГРУДЕЙ / ТУЛУБА",
            pattern = Regex(
                "(?iu)(проникаюч\\p{L}*\\s+пораненн\\p{L}*\\s+(груд\\p{L}*|живот\\p{L}*|тулуб\\p{L}*)|відкрит\\p{L}*\\s+пневмоторакс\\p{L}*|напружен\\p{L}*\\s+пневмоторакс\\p{L}*|свистить\\s+повітря\\s+в\\s+рані|піниться\\s+кров\\s+з\\s+груд\\p{L}*|дірк\\p{L}*\\s+в\\s+груд\\p{L}*|пробит\\p{L}*\\s+леген\\p{L}*)"
            ),
            marchStage = MarchStage.RESPIRATION,
            trigger = ClinicalTrigger.PENETRATING_TORSO_TRAUMA,
            widget = RecommendedWidget.NONE,
            directiveUk = buildString {
                append("🚨 НЕГАЙНА ДІЯ (R — Пневмоторакс / Проникаюча травма тулуба):\n")
                append("1. Огляньте передню, бокову та задню поверхні грудної клітки (вхідний і вихідний отвори).\n")
                append("2. Витріть шкіру від крові та наклейте вентильовану оклюзійну наліпку (Chest Seal) на видиху.\n")
                append("3. Покладіть пораненого на поранений бік або в напівсидяче положення.\n")
                append("4. Відстежуйте ознаки напруженого пневмотораксу (наростаюча задишка, ціаноз, слабкий пульс).\n\n")
                append("⛔ БЕЗПЕКА: Через проникаючу травму тулуба пероральні ліки CWMP/IFAK (Парацетамол, Мелоксикам) та НПЗЗ ЗАБОРОНЕНІ!")
            }
        ),
        ReflexRule(
            id = "reflex_unconscious_airway",
            titleUk = "КРИТИЧНИЙ ПРОТОКОЛ A — ВТРАТА СВІДОМОСТІ / ОБСТРУКЦІЯ ДИХАЛЬНИХ ШЛЯХІВ",
            pattern = Regex(
                "(?iu)(непритомн\\p{L}*|втрат\\p{L}*\\s+свідомост\\p{L}*|без\\s+свідомост\\p{L}*|западанн\\p{L}*\\s+язик\\p{L}*|задиха\\p{L}*\\s+сторонн\\p{L}*|обструкці\\p{L}*\\s+дихальн\\p{L}*)"
            ),
            marchStage = MarchStage.AIRWAY,
            trigger = ClinicalTrigger.UNCONSCIOUS_CASUALTY,
            widget = RecommendedWidget.NONE,
            directiveUk = buildString {
                append("🚨 НЕГАЙНА ДІЯ (A — Дихальні шляхи):\n")
                append("1. Перевірте наявність дихання та пульсу (до 10 сек). Якщо немає — негайно СЛР!\n")
                append("2. Огляньте ротову порожнину та видаліть видимі перешкоди/кров.\n")
                append("3. Виконайте виведення нижньої щелепи, встановіть назофарингеальний повітровід (НФА) за відсутності травми основи черепа.\n")
                append("4. Переведіть пораненого у стабільне бічне положення.\n\n")
                append("⛔ БЕЗПЕКА: Непритомному пораненому СУВОРО ЗАБОРОНЕНО давати пероральні ліки або воду!")
            }
        )
    )

    /**
     * Evaluates the input Ukrainian query against pre-compiled critical reflex patterns.
     * Guaranteed <20 ms execution latency on JVM and Android devices.
     */
    fun match(queryUk: String): Tier1ReflexMatch? {
        val startNs = System.nanoTime()
        val normalized = queryUk.trim()
        if (normalized.isEmpty()) return null

        for (rule in rules) {
            val hit = rule.pattern.find(normalized)
            if (hit != null) {
                val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
                return Tier1ReflexMatch(
                    ruleId = rule.id,
                    titleUk = rule.titleUk,
                    directiveUk = rule.directiveUk,
                    marchStage = rule.marchStage,
                    clinicalTrigger = rule.trigger,
                    recommendedWidget = rule.widget,
                    matchedMarker = hit.value,
                    latencyMs = elapsedMs
                )
            }
        }
        return null
    }
}
