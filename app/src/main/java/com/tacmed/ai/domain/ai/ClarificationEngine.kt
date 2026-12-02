package com.tacmed.ai.domain.ai

import com.tacmed.ai.data.local.entity.MedicalProfileEntity
import java.util.Locale

/**
 * Deterministic Ukrainian clinical clarification engine.
 * Proposes structured interactive widgets (ChoiceQuiz or ScaleSlider) for non-trauma
 * and ambiguous queries, and resolves user answers into tailored next-step action plans.
 */
class ClarificationEngine {

    fun suggestWidgetForProtocol(
        protocolId: String,
        queryUk: String
    ): ClarifyingWidgetSpec? {
        return when (protocolId) {
            "urgent_vomiting_nausea_poisoning" -> ClarifyingWidgetSpec.ChoiceQuiz(
                contextId = CTX_VOMITING,
                promptUk = "Уточніть супутні симптоми для точного плану дій:",
                optionsUk = listOf(
                    "Підозра на отруєння",
                    "Є висока температура",
                    "Була травма голови",
                    "Є домішки крові / сильний біль"
                )
            )

            "urgent_high_fever" -> {
                if (TEMP_NUMBER_REGEX.containsMatchIn(queryUk)) {
                    null
                } else {
                    ClarifyingWidgetSpec.ScaleSlider(
                        contextId = CTX_FEVER_TEMP,
                        promptUk = "Яка зараз температура тіла?",
                        minValue = 36.0f,
                        maxValue = 41.0f,
                        stepSize = 0.1f,
                        initialValue = 38.2f,
                        unitUk = "°C",
                        decimals = 1
                    )
                }
            }

            "urgent_headache_migraine" -> ClarifyingWidgetSpec.ScaleSlider(
                contextId = CTX_HEADACHE_PAIN,
                promptUk = "Оцініть інтенсивність головного болю:",
                minValue = 1f,
                maxValue = 10f,
                stepSize = 1f,
                initialValue = 5f,
                unitUk = "/ 10",
                decimals = 0
            )

            "urgent_abdominal_pain" -> ClarifyingWidgetSpec.ChoiceQuiz(
                contextId = CTX_ABDOMINAL_PAIN,
                promptUk = "Що саме супроводжує біль у животі?",
                optionsUk = listOf(
                    "Біль у правому нижньому боці",
                    "Є нудота або блювота",
                    "Є висока температура",
                    "Біль виник після травми"
                )
            )

            "urgent_allergic_reaction_anaphylaxis" -> ClarifyingWidgetSpec.ChoiceQuiz(
                contextId = CTX_ALLERGY,
                promptUk = "Оцініть тяжкість алергічної реакції:",
                optionsUk = listOf(
                    "Важко дихати / набряк губ чи горла",
                    "Лише висип і свербіж на шкірі",
                    "Укус комахи (оса, бджола)",
                    "Реакція на ліки чи їжу"
                )
            )

            "urgent_cuts_minor_wounds" -> ClarifyingWidgetSpec.ChoiceQuiz(
                contextId = CTX_MINOR_CUT,
                promptUk = "Оцініть стан рани:",
                optionsUk = listOf(
                    "Кров швидко зупиняється",
                    "Рана глибока або краї розходяться",
                    "У рані є бруд чи стороннє тіло",
                    "Сильна кровотеча не зупиняється"
                )
            )

            else -> null
        }
    }

    fun suggestFallbackWidget(): ClarifyingWidgetSpec.ChoiceQuiz = ClarifyingWidgetSpec.ChoiceQuiz(
        contextId = CTX_GENERAL_TRIAGE,
        promptUk = "Оберіть напрямок симптомів, щоб я підібрав точний алгоритм:",
        optionsUk = listOf(
            "Є кровотеча або травма",
            "Температура, нудота або слабкість",
            "Біль або спазми",
            "Алергія, висип або набряк"
        )
    )

    fun resolveSelection(
        contextId: String,
        selectionUk: String,
        numericValue: Float? = null,
        profile: MedicalProfileEntity? = null
    ): ClarificationResolution {
        val normalized = selectionUk.lowercase()
        val diabetesNote = buildDiabetesNoteIfRelevant(profile, isMetabolicOrVomiting = true)

        return when (contextId) {
            CTX_VOMITING -> when {
                normalized.contains("кров") || normalized.contains("сильний біль") -> ClarificationResolution(
                    responseUk = buildString {
                        append("Увага: домішки крові у блювоті або різкий біль у животі — це небезпечна ознака.\n\n")
                        append("1. Негайно зателефонуйте 103 або зверніться до невідкладної допомоги.\n")
                        append("2. Повністю утримайтеся від їжі, напоїв і будь-яких таблеток до огляду лікаря.\n")
                        append("3. Ляжте на бік із трохи зігнутими колінами, контролюйте пульс і свідомість.\n")
                        append("4. Не приймайте Ібупрофен, Аспірин або інші НПЗЗ — вони посилюють шлункову кровотечу.")
                    }
                )

                normalized.contains("травм") || normalized.contains("голов") -> ClarificationResolution(
                    responseUk = buildString {
                        append("Блювота після удару головою може свідчити про струс мозку або черепно-мозкову травму.\n\n")
                        append("1. Забезпечте повний спокій, трохи підніміть узголів'я (на 30°).\n")
                        append("2. Негайно зверніться до лікаря (103), особливо при повторному блюванні, різних зіницях, сонливості чи сплутаності мови.\n")
                        append("3. Не давайте Аспірин, Ібупрофен або седативні засоби та не залишайте людину наодинці.")
                    }
                )

                normalized.contains("температур") -> ClarificationResolution(
                    responseUk = buildString {
                        append("Поєднання блювоти та підвищеної температури типове для гострої кишкової інфекції або інтоксикації.\n\n")
                        append("1. Відпоюйте дуже малими ковтками (1–2 ч. л. води або розчину для регідратації кожні 5 хв).\n")
                        append("2. Забезпечте прохолодне повітря в кімнаті та легкий одяг.\n")
                        append("3. Вкажіть точну температуру нижче, щоб визначити потребу у жарознижувальному.")
                        if (diabetesNote != null) append("\n\n$diabetesNote")
                    },
                    followUpWidget = ClarifyingWidgetSpec.ScaleSlider(
                        contextId = CTX_FEVER_TEMP,
                        promptUk = "Вкажіть поточну температуру тіла:",
                        minValue = 36.0f,
                        maxValue = 41.0f,
                        stepSize = 0.1f,
                        initialValue = 38.5f,
                        unitUk = "°C",
                        decimals = 1
                    )
                )

                normalized.contains("отруєння") -> ClarificationResolution(
                    responseUk = buildString {
                        append("План дій при підозрі на харчове отруєння:\n\n")
                        append("1. Пийте розчин для пероральної регідратації (Регідрон) або чисту воду по 1–2 ч. л. кожні 5 хв — не залпом.\n")
                        append("2. Можна прийняти ентеросорбент (активоване вугілля або діосмектит) за інструкцією, окремо від інших ліків (інтервал 1.5–2 год).\n")
                        append("3. Утримайтеся від їжі 4–6 годин; після припинення нудоти переходьте на легку їжу (рис, сухарі, печене яблуко).\n")
                        append("4. Викликайте 103, якщо блювота не припиняється понад 6–8 годин, з'явилися ознаки сильного зневоднення (сухий язик, рідке сечовипускання) або запаморочення.")
                        if (diabetesNote != null) append("\n\n$diabetesNote")
                    }
                )

                else -> ClarificationResolution(
                    responseUk = buildString {
                        append("Дякую за уточнення («$selectionUk»). Базові кроки при нудоті та блювоті:\n\n")
                        append("1. Забезпечте спокій у положенні сидячи або на боці.\n")
                        append("2. Відпоюйте водою або розчином для регідратації дрібними ковтками через 15–20 хв після нападу.\n")
                        append("3. Якщо стан погіршується, з'являється сильний біль, гарячка >39°C чи слабкість — зверніться до лікаря (103).")
                        if (diabetesNote != null) append("\n\n$diabetesNote")
                    }
                )
            }

            CTX_FEVER_TEMP -> {
                val temp = numericValue ?: 38.2f
                val tempFormatted = String.format(Locale.US, "%.1f", temp)
                val response = when {
                    temp >= 39.8f -> buildString {
                        append("Температура $tempFormatted °C є дуже високою та потребує негайного зниження й контролю.\n\n")
                        append("1. Прийміть жарознижувальне (Парацетамол 500–1000 мг за відсутності алергії) та пийте багато рідини кімнатної температури.\n")
                        append("2. Охолодіть приміщення, зніміть теплий одяг, покладіть прохолодну вологу серветку на чоло, шию та зап'ястя (без спирту й оцту).\n")
                        append("3. Якщо температура не знижується протягом 45–60 хвилин або з'явилися задишка, судоми, висип чи сплутаність свідомості — негайно телефонуйте 103.")
                    }

                    temp >= 38.5f -> buildString {
                        append("Температура $tempFormatted °C — виражена гарячка.\n\n")
                        append("1. Прийміть жарознижувальне (Парацетамол 500–1000 мг, інтервал 6–8 год, за відсутності алергії).\n")
                        append("2. Пийте багато теплої води, узвару або регідратаційного розчину.\n")
                        append("3. Провітріть кімнату (18–21°C), відпочивайте та повторно виміряйте температуру через 1 годину.")
                    }

                    else -> buildString {
                        append("Температура $tempFormatted °C — помірне підвищення.\n\n")
                        append("1. Якщо самопочуття задовільне, спеціального збивання ліками зазвичай не потрібно.\n")
                        append("2. Пийте достатньо рідини, забезпечте спокій і провітрювання приміщення.\n")
                        append("3. Повторно виміряйте температуру через 1–2 години; при зростанні вище 38.5°C або погіршенні стану дійте за протоколом гарячки.")
                    }
                }
                ClarificationResolution(
                    responseUk = response,
                    showMedicationSafety = temp >= 38.5f
                )
            }

            CTX_HEADACHE_PAIN -> {
                val score = (numericValue?.toInt() ?: 5).coerceIn(1, 10)
                val response = when {
                    score >= 8 -> buildString {
                        append("Інтенсивний головний біль ($score/10) потребує виключення невідкладного стану.\n\n")
                        append("1. Якщо біль виник раптово («як удар»), або є слабкість у кінцівках, порушення мови, перекіс обличчя, висока температура чи травма голови — НЕГАЙНО телефонуйте 103.\n")
                        append("2. За відсутності цих ознак перейдіть у темну тиху кімнату, прикладіть холодний компрес і виміряйте артеріальний тиск.\n")
                        append("3. При відсутності травми, кровотечі й алергій допустимий Парацетамол 1000 мг.")
                    }

                    score >= 4 -> buildString {
                        append("Помірний головний біль ($score/10).\n\n")
                        append("1. Відпочиньте у тихому провітреному приміщенні, випийте склянку води та прикладіть прохолодний компрес на чоло.\n")
                        append("2. За можливості виміряйте тиск.\n")
                        append("3. Якщо біль заважає, можна прийняти Парацетамол 500–1000 мг за відсутності протипоказань.")
                    }

                    else -> buildString {
                        append("Легкий головний біль ($score/10).\n\n")
                        append("1. Зробіть перерву від екранів, попийте води та подихайте свіжим повітрям.\n")
                        append("2. Легкий масаж шиї та скронь часто знімає біль напруги без медикаментів.")
                    }
                }
                ClarificationResolution(
                    responseUk = response,
                    showMedicationSafety = score >= 4,
                    updatedPainScore = score
                )
            }

            CTX_ABDOMINAL_PAIN -> when {
                normalized.contains("травм") -> ClarificationResolution(
                    responseUk = "Біль у животі після травми може свідчити про внутрішню кровотечу або ушкодження органів. Не давайте їсти, пити та знеболювальні — розпочніть оцінку за протоколом M.A.R.C.H. і забезпечте термінову евакуацію.",
                    activateMarchTriage = true
                )

                normalized.contains("правому") -> ClarificationResolution(
                    responseUk = buildString {
                        append("Біль у правому нижньому боці живота є класичною насторожуючою ознакою (можливий гострий апендицит).\n\n")
                        append("1. Зверніться до невідкладної хірургічної допомоги або викличте 103.\n")
                        append("2. НЕ приймайте знеболювальні (вони стирають симптоми) і НЕ прикладайте тепло до живота.\n")
                        append("3. Утримайтеся від їжі та великої кількості води до огляду лікаря.")
                    }
                )

                normalized.contains("температур") -> ClarificationResolution(
                    responseUk = "Біль у животі з підвищеною температурою потребує огляду лікаря для виключення гострого запалення. Вкажіть поточну температуру нижче:",
                    followUpWidget = ClarifyingWidgetSpec.ScaleSlider(
                        contextId = CTX_FEVER_TEMP,
                        promptUk = "Температура тіла:",
                        minValue = 36.0f,
                        maxValue = 41.0f,
                        stepSize = 0.1f,
                        initialValue = 38.3f,
                        unitUk = "°C",
                        decimals = 1
                    )
                )

                else -> ClarificationResolution(
                    responseUk = buildString {
                        append("Рекомендації при болю в животі («$selectionUk»):\n\n")
                        append("1. Займіть зручне положення на боці, утримайтеся від їжі та прикладання тепла.\n")
                        append("2. Пийте воду маленькими ковтками; не приймайте сильні знеболювальні до встановлення причини.\n")
                        append("3. При наростанні болю, напруженні живота, повторному блюванні або слабкості — негайно викликайте 103.")
                    }
                )
            }

            CTX_ALLERGY -> when {
                normalized.contains("дихат") || normalized.contains("набряк") || normalized.contains("горл") -> ClarificationResolution(
                    responseUk = buildString {
                        append("🚨 КРИТИЧНО: підозра на анафілаксію / набряк дихальних шляхів!\n\n")
                        append("1. НЕГАЙНО телефонуйте 103.\n")
                        append("2. Якщо є автоінжектор адреналіну (ЕпіПен) — введіть його у зовнішню поверхню стегна прямо через одяг.\n")
                        append("3. Посадіть людину напівсидячи (якщо важко дихати) або покладіть із піднятими ногами (якщо паморочиться голова).\n")
                        append("4. Забезпечте доступ свіжого повітря та будьте готові до СЛР у разі зупинки дихання.")
                    }
                )

                else -> ClarificationResolution(
                    responseUk = buildString {
                        append("План дій при помірній алергічній реакції («$selectionUk»):\n\n")
                        append("1. Припиніть контакт з алергеном (при укусі обережно зіскребіть жало та прикладіть холод на 10–15 хв).\n")
                        append("2. Прийміть антигістамінний препарат 2-го покоління (цетиризин або лоратадин) за інструкцією.\n")
                        append("3. Уважно спостерігайте 2 години: якщо з'явиться набряк губ/повік, осиплість голосу або задишка — негайно викликайте 103.")
                    }
                )
            }

            CTX_MINOR_CUT -> when {
                normalized.contains("не зупиня") || normalized.contains("сильна") -> ClarificationResolution(
                    responseUk = "Якщо кровотеча сильна і не зупиняється прямим тиском — дійте за протоколом зупинки масивної кровотечі M.A.R.C.H.!",
                    activateMarchTriage = true
                )

                else -> ClarificationResolution(
                    responseUk = buildString {
                        append("Алгоритм обробки рани («$selectionUk»):\n\n")
                        append("1. Утримуйте прямий тиск чистою серветкою 5–10 хв до повної зупинки крові.\n")
                        append("2. Промийте рану чистою водою або фізрозчином, обробіть краї хлоргексидином і накладіть стерильну пов'язку.\n")
                        append("3. Якщо краї рани глибокі й розходяться або в рані є стороннє тіло — не виймайте глибокий уламок самостійно та зверніться до травмпункту (перевірте також вакцинацію від правця).")
                    }
                )
            }

            CTX_GENERAL_TRIAGE -> when {
                normalized.contains("кровотеч") || normalized.contains("травм") -> ClarificationResolution(
                    responseUk = "Переходжу до структурованої оцінки травми за алгоритмом M.A.R.C.H. Відповідайте «Так» або «Ні» нижче.",
                    activateMarchTriage = true
                )

                normalized.contains("температур") || normalized.contains("нудот") -> ClarificationResolution(
                    responseUk = "Зрозуміло. Уточніть, будь ласка, що турбує найбільше зараз:",
                    followUpWidget = ClarifyingWidgetSpec.ChoiceQuiz(
                        contextId = CTX_VOMITING,
                        promptUk = "Оберіть провідний симптом:",
                        optionsUk = listOf(
                            "Підозра на отруєння",
                            "Є висока температура",
                            "Була травма голови",
                            "Є домішки крові / сильний біль"
                        )
                    )
                )

                normalized.contains("біль") || normalized.contains("спазм") -> ClarificationResolution(
                    responseUk = "Оцініть інтенсивність болю нижче, щоб я підказав безпечні дії:",
                    followUpWidget = ClarifyingWidgetSpec.ScaleSlider(
                        contextId = CTX_HEADACHE_PAIN,
                        promptUk = "Інтенсивність болю (1–10):",
                        minValue = 1f,
                        maxValue = 10f,
                        stepSize = 1f,
                        initialValue = 5f,
                        unitUk = "/ 10",
                        decimals = 0
                    )
                )

                normalized.contains("алергі") || normalized.contains("висип") -> ClarificationResolution(
                    responseUk = "Перевірмо тяжкість алергічної реакції:",
                    followUpWidget = ClarifyingWidgetSpec.ChoiceQuiz(
                        contextId = CTX_ALLERGY,
                        promptUk = "Оберіть ваш стан:",
                        optionsUk = listOf(
                            "Важко дихати / набряк губ чи горла",
                            "Лише висип і свербіж на шкірі",
                            "Укус комахи (оса, бджола)",
                            "Реакція на ліки чи їжу"
                        )
                    )
                )

                else -> ClarificationResolution(
                    responseUk = buildString {
                        append("Дякую за уточнення («$selectionUk»). Рекомендовані дії:\n\n")
                        append("1. Оцініть загальний стан: чи є задишка, сильний біль, гарячка >39°C або втрата свідомості.\n")
                        append("2. Забезпечте спокій, доступ свіжого повітря та достатнє пиття (якщо людина у свідомості й немає травми живота).\n")
                        append("3. Якщо симптоми швидко наростають — зателефонуйте 103.")
                    }
                )
            }

            else -> ClarificationResolution(
                responseUk = "Дякую за уточнення («$selectionUk»). Спостерігайте за динамікою симптомів; при погіршенні стану, задишці, різкому болю або порушенні свідомості негайно зверніться за екстреною допомогою (103)."
            )
        }
    }

    private fun buildDiabetesNoteIfRelevant(
        profile: MedicalProfileEntity?,
        isMetabolicOrVomiting: Boolean
    ): String? {
        if (profile == null || !isMetabolicOrVomiting) return null
        return if (profile.specialDiagnoses.contains("діабет", ignoreCase = true)) {
            "Урахування профілю (${profile.specialDiagnoses}): при блювоті чи гарячці частіше контролюйте рівень глюкози крові та не пропускайте базальний інсулін без консультації лікаря."
        } else {
            null
        }
    }

    companion object {
        const val CTX_VOMITING = "ctx_vomiting"
        const val CTX_FEVER_TEMP = "ctx_fever_temp"
        const val CTX_HEADACHE_PAIN = "ctx_headache_pain"
        const val CTX_ABDOMINAL_PAIN = "ctx_abdominal_pain"
        const val CTX_ALLERGY = "ctx_allergy"
        const val CTX_MINOR_CUT = "ctx_minor_cut"
        const val CTX_GENERAL_TRIAGE = "ctx_general_triage"

        private val TEMP_NUMBER_REGEX = Regex("\\b(3[6-9]|4[01])([.,][0-9])?\\b")
    }
}
