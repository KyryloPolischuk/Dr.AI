package com.tacmed.ai.domain.safety

/**
 * Deterministic UI & clinical guidance prompt produced for the current M.A.R.C.H. FSM state.
 */
data class MarchStagePrompt(
    val stage: MarchStage,
    val questionUk: String,
    val yesLabelUk: String = "Так",
    val noLabelUk: String = "Ні",
    val directiveUk: String,
    val recommendedWidget: RecommendedWidget,
    val isCriticalAlert: Boolean,
    val canProceedToNextStage: Boolean,
    val blockingReasonUk: String? = null
)

/**
 * All valid deterministic events accepted by the M.A.R.C.H. Finite State Machine.
 */
sealed interface MarchEvent {
    data class AnswerBinary(val answerYes: Boolean) : MarchEvent
    data class MarkBleedingControlled(
        val tourniquetUsed: Boolean,
        val location: String? = null,
        val timestampMs: Long = System.currentTimeMillis()
    ) : MarchEvent
    data object MarkAirwaySecured : MarchEvent
    data object MarkChestSealApplied : MarchEvent
    data class UpdatePainScore(val score: Int) : MarchEvent
    data class RecordCprCycles(val cycles: Int) : MarchEvent
    data class SyncPatientProfile(val allergies: List<String>, val diagnoses: List<String>) : MarchEvent
    data class ApplyExternalTrigger(val trigger: ClinicalTrigger) : MarchEvent
    data class NavigateToStage(val targetStage: MarchStage, val forceOverride: Boolean = false) : MarchEvent
    data object Reset : MarchEvent
}

/**
 * Pure, deterministic Finite State Machine implementing the TCCC M.A.R.C.H. protocol.
 * Guarantees life-threatening priorities (Massive Hemorrhage, Airway, Respiration/CPR)
 * cannot be silently skipped during emergency triage, and provides concrete Ukrainian
 * corrective feedback on every single user interaction (zero dead clicks).
 */
class MarchStateMachine {

    fun reduce(state: CasualtyClinicalState, event: MarchEvent): CasualtyClinicalState {
        return when (event) {
            is MarchEvent.AnswerBinary -> handleBinaryAnswer(state, event.answerYes)
            is MarchEvent.MarkBleedingControlled -> handleBleedingControlled(state, event)
            is MarchEvent.MarkAirwaySecured -> handleAirwaySecured(state)
            is MarchEvent.MarkChestSealApplied -> handleChestSealApplied(state)
            is MarchEvent.UpdatePainScore -> state.copy(
                painScore = event.score.coerceIn(0, 10)
            )
            is MarchEvent.RecordCprCycles -> state.copy(
                cprCyclesCompleted = event.cycles.coerceAtLeast(0),
                interventionsLog = appendLog(
                    state.interventionsLog,
                    "Виконано циклів СЛР (30:2): ${event.cycles.coerceAtLeast(0)}"
                )
            )
            is MarchEvent.SyncPatientProfile -> state.copy(
                patientAllergies = event.allergies,
                patientDiagnoses = event.diagnoses
            )
            is MarchEvent.ApplyExternalTrigger -> handleExternalTrigger(state, event.trigger)
            is MarchEvent.NavigateToStage -> handleNavigate(state, event.targetStage, event.forceOverride)
            is MarchEvent.Reset -> CasualtyClinicalState(
                patientAllergies = state.patientAllergies,
                patientDiagnoses = state.patientDiagnoses,
                activeFeedbackUk = "Розпочато новий огляд за протоколом M.A.R.C.H."
            )
        }
    }

    /**
     * Generates the deterministic Ukrainian prompt, concise button labels, action directive,
     * and widget recommendation for the current state of the M.A.R.C.H. FSM.
     */
    fun describeCurrentStage(state: CasualtyClinicalState): MarchStagePrompt {
        return when (state.currentStage) {
            MarchStage.MASSIVE_HEMORRHAGE -> {
                val activeUncontrolled = state.hasMassiveHemorrhage == true && !state.isBleedingControlled
                if (activeUncontrolled) {
                    MarchStagePrompt(
                        stage = MarchStage.MASSIVE_HEMORRHAGE,
                        questionUk = "Чи зупинено масивну кровотечу (турнікет затягнуто до зникнення пульсу або виконано тампонування)?",
                        yesLabelUk = "Зупинено",
                        noLabelUk = "Триває",
                        directiveUk = "НЕГАЙНО накладіть турнікет максимально високо на кінцівку (5–7 см вище рани, не на суглоб) або виконайте щільне тампонування вузлової рани. Зафіксуйте час накладання! Усі НПЗЗ (Ібупрофен, Аспірин) СУВОРО ЗАБОРОНЕНІ.",
                        recommendedWidget = RecommendedWidget.TOURNIQUET_TIMER,
                        isCriticalAlert = true,
                        canProceedToNextStage = false,
                        blockingReasonUk = "Перехід до наступного етапу заблоковано до зупинки масивної кровотечі."
                    )
                } else {
                    MarchStagePrompt(
                        stage = MarchStage.MASSIVE_HEMORRHAGE,
                        questionUk = "Чи є у пораненого масивна кровотеча (яскраво-червона кров, пульсуючий струмінь, велика калюжа крові або ампутація)?",
                        yesLabelUk = "Так",
                        noLabelUk = "Ні",
                        directiveUk = "Огляньте кінцівки, пахвові та пахові ділянки, шию. Масивна кровотеча є пріоритетом №1 у протоколі M.A.R.C.H.",
                        recommendedWidget = RecommendedWidget.TOURNIQUET_TIMER,
                        isCriticalAlert = false,
                        canProceedToNextStage = state.hasMassiveHemorrhage == false || state.isBleedingControlled
                    )
                }
            }

            MarchStage.AIRWAY -> {
                if (state.isAirwayPatent == false) {
                    MarchStagePrompt(
                        stage = MarchStage.AIRWAY,
                        questionUk = "Чи відновлено прохідність дихальних шляхів (НФА встановлено або пораненого переведено у стабільне бічне положення)?",
                        yesLabelUk = "Відновлено",
                        noLabelUk = "Обструкція",
                        directiveUk = "Очистьте ротову порожнину від крові/сторонніх предметів. Виконайте виведення нижньої щелепи, встановіть назофарингеальний повітровід (НФА) за відсутності травми основи черепа та переведіть у стабільне бічне положення. Пероральні ліки ЗАБОРОНЕНІ.",
                        recommendedWidget = RecommendedWidget.NONE,
                        isCriticalAlert = true,
                        canProceedToNextStage = false,
                        blockingReasonUk = "Забезпечте прохідність дихальних шляхів перед оцінкою дихання."
                    )
                } else {
                    MarchStagePrompt(
                        stage = MarchStage.AIRWAY,
                        questionUk = "Чи перебуває поранений у свідомості та чи дихальні шляхи вільні (говорить чітко, без хрипів)?",
                        yesLabelUk = "Так",
                        noLabelUk = "Ні",
                        directiveUk = "Перевірте рівень свідомості за шкалою AVPU та наявність обструкції дихальних шляхів.",
                        recommendedWidget = RecommendedWidget.NONE,
                        isCriticalAlert = false,
                        canProceedToNextStage = state.isAirwayPatent == true
                    )
                }
            }

            MarchStage.RESPIRATION -> {
                when {
                    state.isBreathing == null -> MarchStagePrompt(
                        stage = MarchStage.RESPIRATION,
                        questionUk = "Чи є у пораненого самостійне дихання та пульс?",
                        yesLabelUk = "Так",
                        noLabelUk = "Ні",
                        directiveUk = "Оцініть екскурсію грудної клітки та наявність дихання протягом не більше 10 секунд.",
                        recommendedWidget = RecommendedWidget.NONE,
                        isCriticalAlert = false,
                        canProceedToNextStage = false
                    )

                    state.isBreathing == false -> MarchStagePrompt(
                        stage = MarchStage.RESPIRATION,
                        questionUk = "Чи відновилося самостійне дихання та пульс після СЛР?",
                        yesLabelUk = "Дихає",
                        noLabelUk = "СЛР далі",
                        directiveUk = "КРИТИЧНО: НЕГАЙНО розпочніть серцево-легеневу реанімацію (СЛР)! 30 натискань на середину грудини глибиною 5–6 см у ритмі 110 уд/хв → 2 штучні вдихи.",
                        recommendedWidget = RecommendedWidget.CPR_METRONOME,
                        isCriticalAlert = true,
                        canProceedToNextStage = false,
                        blockingReasonUk = "У пораненого відсутнє дихання/пульс — виконуйте СЛР 30:2 за метрономом 110 уд/хв."
                    )

                    state.hasPenetratingTorsoTrauma == null -> MarchStagePrompt(
                        stage = MarchStage.RESPIRATION,
                        questionUk = "Чи є проникаюче поранення грудної клітки або живота (отвір, всмоктування повітря, асиметрія грудей)?",
                        yesLabelUk = "Так",
                        noLabelUk = "Ні",
                        directiveUk = "Огляньте передню, бокову та задню поверхні тулуба (перевірте вхідний і вихідний отвори). Наявність проникаючої травми тулуба забороняє пероральні препарати CWMP/IFAK.",
                        recommendedWidget = RecommendedWidget.NONE,
                        isCriticalAlert = false,
                        canProceedToNextStage = false
                    )

                    state.hasPenetratingTorsoTrauma == true && !state.chestSealApplied -> MarchStagePrompt(
                        stage = MarchStage.RESPIRATION,
                        questionUk = "Чи наклеєно вентильовану оклюзійну наліпку на рану грудної клітки (вхідний і вихідний отвори)?",
                        yesLabelUk = "Накладено",
                        noLabelUk = "В процесі",
                        directiveUk = "Наклейте вентильовану оклюзійну наліпку на видиху. Слідкуйте за ознаками напруженого пневмотораксу (наростаюча задишка, ціаноз, зміщення трахеї). Пероральні ліки ЗАБОРОНЕНІ.",
                        recommendedWidget = RecommendedWidget.NONE,
                        isCriticalAlert = true,
                        canProceedToNextStage = false,
                        blockingReasonUk = "Закрийте відкриту рану грудної клітки оклюзійною наліпкою."
                    )

                    else -> MarchStagePrompt(
                        stage = MarchStage.RESPIRATION,
                        questionUk = "Дихання стабілізовано. Перейти до оцінки кровообігу та шоку (C)?",
                        yesLabelUk = "Далі (C)",
                        noLabelUk = "Залишитись",
                        directiveUk = "Продовжуйте контролювати частоту та симетричність дихання.",
                        recommendedWidget = RecommendedWidget.NONE,
                        isCriticalAlert = false,
                        canProceedToNextStage = true
                    )
                }
            }

            MarchStage.CIRCULATION -> MarchStagePrompt(
                stage = MarchStage.CIRCULATION,
                questionUk = "Чи є ознаки геморагічного шоку (блідість, холодний піт, слабкий пульс >120/хв, сплутана свідомість)?",
                yesLabelUk = "Так",
                noLabelUk = "Ні",
                directiveUk = "Повторно перевірте надійність накладених турнікетів та пов'язок. Оцініть периферичний пульс на променевій артерії та час наповнення капілярів.",
                recommendedWidget = if (state.tourniquetApplied) RecommendedWidget.TOURNIQUET_TIMER else RecommendedWidget.NONE,
                isCriticalAlert = state.hasShockSigns == true,
                canProceedToNextStage = true
            )

            MarchStage.HYPOTHERMIA_HEAD -> MarchStagePrompt(
                stage = MarchStage.HYPOTHERMIA_HEAD,
                questionUk = "Чи захищено пораненого від переохолодження (ізоляція від землі, термоковдра) та перевірено на ознаки ЧМТ?",
                yesLabelUk = "Так",
                noLabelUk = "Ні",
                directiveUk = "Зніміть мокрий одяг за можливості, ізолюйте пораненого від холодної поверхні, накрийте рятувальною термоковдрою. Перевірте зіниці та ознаки контузії/ЧМТ.",
                recommendedWidget = RecommendedWidget.NONE,
                isCriticalAlert = false,
                canProceedToNextStage = true
            )

            MarchStage.PAIN_AND_MEDICATION -> MarchStagePrompt(
                stage = MarchStage.PAIN_AND_MEDICATION,
                questionUk = "Оцініть інтенсивність болю (1–10) та підтвердьте перехід до картки пораненого (DD Form 1380).",
                yesLabelUk = "До DD 1380",
                noLabelUk = "Залишитись",
                directiveUk = "Використовуйте шкалу болю 1–10. Усі рекомендації щодо препаратів проходять обов'язкову перевірку детермінованим шлюзом MedicationSafetyGatekeeper.",
                recommendedWidget = RecommendedWidget.PAIN_SLIDER,
                isCriticalAlert = state.painScore >= 7,
                canProceedToNextStage = true
            )

            MarchStage.EVACUATION_CARD -> MarchStagePrompt(
                stage = MarchStage.EVACUATION_CARD,
                questionUk = "Протокол M.A.R.C.H. завершено. Збережіть картку пораненого (DD Form 1380) у вкладці «Збережені» або почніть новий огляд.",
                yesLabelUk = "Новий огляд",
                noLabelUk = "Залишитись",
                directiveUk = "Перевірте зафіксований час накладання турнікета, рівень свідомості AVPU, шкалу болю та журнал заблокованих препаратів.",
                recommendedWidget = RecommendedWidget.DD1380_SUMMARY,
                isCriticalAlert = false,
                canProceedToNextStage = false
            )
        }
    }

    private fun handleBinaryAnswer(state: CasualtyClinicalState, answerYes: Boolean): CasualtyClinicalState {
        return when (state.currentStage) {
            MarchStage.MASSIVE_HEMORRHAGE -> {
                if (state.hasMassiveHemorrhage == true && !state.isBleedingControlled) {
                    if (answerYes) {
                        handleBleedingControlled(
                            state,
                            MarchEvent.MarkBleedingControlled(
                                tourniquetUsed = state.tourniquetApplied,
                                location = state.tourniquetLocation
                            )
                        )
                    } else {
                        val step = state.escalationCount + 1
                        state.copy(
                            escalationCount = step,
                            activeFeedbackUk = "🚨 Ескалація #$step: докрутіть вороток до зникнення пульсу або накладіть ДРУГИЙ турнікет впритул вище першого! При вузловій рані (пах/пахва/шия) — щільне тампонування гемостатичним бинтом і прямий тиск 3+ хв.",
                            interventionsLog = appendLog(
                                state.interventionsLog,
                                "Кровотеча триває — повторне затягування або другий турнікет вище першого"
                            )
                        )
                    }
                } else {
                    if (answerYes) {
                        state.copy(
                            hasMassiveHemorrhage = true,
                            isBleedingControlled = false,
                            activeFeedbackUk = "⚠️ Масивну кровотечу зафіксовано: активовано таймер турнікета нижче. Після зупинки крові натисніть «Зупинено».",
                            interventionsLog = appendLog(
                                state.interventionsLog,
                                "Виявлено масивну кровотечу — активовано таймер турнікета"
                            )
                        )
                    } else {
                        state.copy(
                            hasMassiveHemorrhage = false,
                            isBleedingControlled = true,
                            completedStages = state.completedStages + MarchStage.MASSIVE_HEMORRHAGE,
                            currentStage = MarchStage.AIRWAY,
                            activeFeedbackUk = null,
                            interventionsLog = appendLog(
                                state.interventionsLog,
                                "M: Масивна кровотеча відсутня"
                            )
                        )
                    }
                }
            }

            MarchStage.AIRWAY -> {
                if (state.isAirwayPatent == false) {
                    if (answerYes) {
                        handleAirwaySecured(state)
                    } else {
                        val step = state.escalationCount + 1
                        state.copy(
                            escalationCount = step,
                            activeFeedbackUk = "🚨 Обструкція зберігається (крок #$step): повторно очистьте ротову порожнину, виведіть нижню щелепу, перевірте положення НФА та переведіть на бік. Якщо повітря не проходить — готуйте крікотиреотомію / термінову евакуацію!",
                            interventionsLog = appendLog(
                                state.interventionsLog,
                                "A: Обструкція зберігається — повторна ревізія дихальних шляхів"
                            )
                        )
                    }
                } else {
                    if (answerYes) {
                        state.copy(
                            isConscious = true,
                            isAirwayPatent = true,
                            completedStages = state.completedStages + MarchStage.AIRWAY,
                            currentStage = MarchStage.RESPIRATION,
                            activeFeedbackUk = null,
                            interventionsLog = appendLog(
                                state.interventionsLog,
                                "A: Поранений у свідомості, дихальні шляхи прохідні"
                            )
                        )
                    } else {
                        state.copy(
                            isConscious = false,
                            isAirwayPatent = false,
                            activeFeedbackUk = "⚠️ Поранений непритомний / порушена прохідність: встановіть НФА, переведіть у стабільне бічне положення. Пероральні ліки CWMP/IFAK заблоковано.",
                            interventionsLog = appendLog(
                                state.interventionsLog,
                                "A: Поранений непритомний або порушена прохідність дихальних шляхів"
                            )
                        )
                    }
                }
            }

            MarchStage.RESPIRATION -> {
                when {
                    state.isBreathing == null -> {
                        if (answerYes) {
                            state.copy(
                                isBreathing = true,
                                hasPulse = true,
                                activeFeedbackUk = null,
                                interventionsLog = appendLog(
                                    state.interventionsLog,
                                    "R: Самостійне дихання та пульс наявні"
                                )
                            )
                        } else {
                            state.copy(
                                isBreathing = false,
                                hasPulse = false,
                                isConscious = false,
                                activeFeedbackUk = "🚨 Зупинка дихання/пульсу: активовано метроном СЛР 110 уд/хв нижче (30 натискань : 2 вдихи).",
                                interventionsLog = appendLog(
                                    state.interventionsLog,
                                    "R: Відсутнє дихання/пульс — активовано метроном СЛР 110 уд/хв"
                                )
                            )
                        }
                    }

                    state.isBreathing == false -> {
                        if (answerYes) {
                            state.copy(
                                isBreathing = true,
                                hasPulse = true,
                                activeFeedbackUk = "✅ Самостійне дихання відновлено! Огляньте грудну клітку та живіт на проникаючі поранення.",
                                interventionsLog = appendLog(
                                    state.interventionsLog,
                                    "R: Після СЛР відновилися самостійне дихання та пульс"
                                )
                            )
                        } else {
                            val step = state.escalationCount + 1
                            state.copy(
                                escalationCount = step,
                                activeFeedbackUk = "🚨 Продовжуйте СЛР 30:2 за метрономом 110 уд/хв (перевірка #$step)! Мінімізуйте паузи (<10 сек), змінюйте рятівника кожні 2 хв.",
                                interventionsLog = appendLog(
                                    state.interventionsLog,
                                    "R: СЛР 30:2 триває (перевірка #$step)"
                                )
                            )
                        }
                    }

                    state.hasPenetratingTorsoTrauma == null -> {
                        if (answerYes) {
                            state.copy(
                                hasPenetratingTorsoTrauma = true,
                                chestSealApplied = false,
                                activeFeedbackUk = "⚠️ Проникаюче поранення тулуба зафіксовано: наклейте вентильовану оклюзійну наліпку. Пероральні ліки CWMP/IFAK заблоковано.",
                                interventionsLog = appendLog(
                                    state.interventionsLog,
                                    "R: Виявлено проникаюче поранення тулуба (пероральні ліки заблоковано)"
                                )
                            )
                        } else {
                            state.copy(
                                hasPenetratingTorsoTrauma = false,
                                completedStages = state.completedStages + MarchStage.RESPIRATION,
                                currentStage = MarchStage.CIRCULATION,
                                activeFeedbackUk = null,
                                interventionsLog = appendLog(
                                    state.interventionsLog,
                                    "R: Проникаюча травма грудної клітки/живота відсутня"
                                )
                            )
                        }
                    }

                    state.hasPenetratingTorsoTrauma == true && !state.chestSealApplied -> {
                        if (answerYes) {
                            handleChestSealApplied(state)
                        } else {
                            val step = state.escalationCount + 1
                            state.copy(
                                escalationCount = step,
                                activeFeedbackUk = "⚠️ Герметизація триває (крок #$step): витріть шкіру від крові, наклейте вентильовану оклюзійну наліпку на видиху та перевірте спину на вихідний отвір.",
                                interventionsLog = appendLog(
                                    state.interventionsLog,
                                    "R: Триває накладання оклюзійної наліпки (крок #$step)"
                                )
                            )
                        }
                    }

                    else -> {
                        if (answerYes) {
                            state.copy(
                                completedStages = state.completedStages + MarchStage.RESPIRATION,
                                currentStage = MarchStage.CIRCULATION,
                                activeFeedbackUk = null
                            )
                        } else {
                            val step = state.escalationCount + 1
                            state.copy(
                                escalationCount = step,
                                activeFeedbackUk = "✅ Залишаємось на контролі дихання (R, перевірка #$step). Відстежуйте симетрію грудної клітки та частоту дихання."
                            )
                        }
                    }
                }
            }

            MarchStage.CIRCULATION -> {
                val note = if (answerYes) {
                    "C: Виявлено ознаки геморагічного шоку — контроль кровотечі та протишокові заходи"
                } else {
                    "C: Ознак шоку не виявлено, гемодинаміка стабільна"
                }
                state.copy(
                    hasShockSigns = answerYes,
                    completedStages = state.completedStages + MarchStage.CIRCULATION,
                    currentStage = MarchStage.HYPOTHERMIA_HEAD,
                    activeFeedbackUk = null,
                    interventionsLog = appendLog(state.interventionsLog, note)
                )
            }

            MarchStage.HYPOTHERMIA_HEAD -> {
                val note = if (answerYes) {
                    "H: Профілактику гіпотермії виконано, оцінку ЧМТ проведено"
                } else {
                    "H: Потрібна додаткова термоізоляція під час евакуації"
                }
                state.copy(
                    hypothermiaPrevented = answerYes,
                    completedStages = state.completedStages + MarchStage.HYPOTHERMIA_HEAD,
                    currentStage = MarchStage.PAIN_AND_MEDICATION,
                    activeFeedbackUk = null,
                    interventionsLog = appendLog(state.interventionsLog, note)
                )
            }

            MarchStage.PAIN_AND_MEDICATION -> {
                if (answerYes) {
                    state.copy(
                        completedStages = state.completedStages + MarchStage.PAIN_AND_MEDICATION,
                        currentStage = MarchStage.EVACUATION_CARD,
                        activeFeedbackUk = "✅ Протокол M.A.R.C.H. завершено. Натисніть «Зберегти картку пораненого (DD Form 1380)» нижче.",
                        interventionsLog = appendLog(
                            state.interventionsLog,
                            "P: Зафіксовано рівень болю ${state.painScore}/10"
                        )
                    )
                } else {
                    val step = state.escalationCount + 1
                    state.copy(
                        escalationCount = step,
                        activeFeedbackUk = "✅ Залишаємось на етапі оцінки болю (${state.painScore}/10). Скоригуйте повзунок болю та перевірте дозволені препарати CWMP/IFAK нижче."
                    )
                }
            }

            MarchStage.EVACUATION_CARD -> {
                if (answerYes) {
                    CasualtyClinicalState(
                        patientAllergies = state.patientAllergies,
                        patientDiagnoses = state.patientDiagnoses,
                        activeFeedbackUk = "🔄 Розпочато новий огляд M.A.R.C.H. — перевірте масивну кровотечу (M)."
                    )
                } else {
                    val step = state.escalationCount + 1
                    state.copy(
                        escalationCount = step,
                        activeFeedbackUk = "✅ Картка DD Form 1380 готова (AVPU: ${state.deriveAvpuLevel()}, біль: ${state.painScore}/10). Збережіть її кнопкою нижче для перегляду у «Збережені»."
                    )
                }
            }
        }
    }

    private fun handleBleedingControlled(
        state: CasualtyClinicalState,
        event: MarchEvent.MarkBleedingControlled
    ): CasualtyClinicalState {
        val locationLabel = event.location?.takeIf { it.isNotBlank() } ?: "кінцівка"
        val logEntry = if (event.tourniquetUsed) {
            "M: Накладено турнікет ($locationLabel), кровотечу зупинено"
        } else {
            "M: Кровотечу зупинено прямим тиском / тампонуванням"
        }
        return state.copy(
            hasMassiveHemorrhage = true,
            isBleedingControlled = true,
            tourniquetApplied = event.tourniquetUsed || state.tourniquetApplied,
            tourniquetLocation = event.location ?: state.tourniquetLocation,
            tourniquetAppliedAtEpochMs = if (event.tourniquetUsed) {
                state.tourniquetAppliedAtEpochMs ?: event.timestampMs
            } else {
                state.tourniquetAppliedAtEpochMs
            },
            completedStages = state.completedStages + MarchStage.MASSIVE_HEMORRHAGE,
            currentStage = if (state.currentStage == MarchStage.MASSIVE_HEMORRHAGE) {
                MarchStage.AIRWAY
            } else {
                state.currentStage
            },
            activeFeedbackUk = "✅ Кровотечу зупинено — перехід до оцінки дихальних шляхів (A).",
            interventionsLog = appendLog(state.interventionsLog, logEntry)
        )
    }

    private fun handleAirwaySecured(state: CasualtyClinicalState): CasualtyClinicalState {
        return state.copy(
            isAirwayPatent = true,
            completedStages = state.completedStages + MarchStage.AIRWAY,
            currentStage = if (state.currentStage == MarchStage.AIRWAY) {
                MarchStage.RESPIRATION
            } else {
                state.currentStage
            },
            activeFeedbackUk = "✅ Прохідність дихальних шляхів відновлено — перехід до оцінки дихання (R).",
            interventionsLog = appendLog(
                state.interventionsLog,
                "A: Прохідність дихальних шляхів відновлено"
            )
        )
    }

    private fun handleChestSealApplied(state: CasualtyClinicalState): CasualtyClinicalState {
        return state.copy(
            hasPenetratingTorsoTrauma = true,
            chestSealApplied = true,
            completedStages = state.completedStages + MarchStage.RESPIRATION,
            currentStage = if (state.currentStage == MarchStage.RESPIRATION) {
                MarchStage.CIRCULATION
            } else {
                state.currentStage
            },
            activeFeedbackUk = "✅ Оклюзійну наліпку накладено — перехід до оцінки кровообігу та шоку (C).",
            interventionsLog = appendLog(
                state.interventionsLog,
                "R: Наклеєно оклюзійну наліпку на проникаюче поранення грудної клітки"
            )
        )
    }

    private fun handleExternalTrigger(
        state: CasualtyClinicalState,
        trigger: ClinicalTrigger
    ): CasualtyClinicalState {
        return when (trigger) {
            ClinicalTrigger.MASSIVE_HEMORRHAGE -> state.copy(
                currentStage = MarchStage.MASSIVE_HEMORRHAGE,
                hasMassiveHemorrhage = true,
                isBleedingControlled = false,
                activeFeedbackUk = null,
                interventionsLog = appendLog(
                    state.interventionsLog,
                    "Тригер Tier 1: Масивна кровотеча — негайна активація протоколу M"
                )
            )

            ClinicalTrigger.NO_BREATHING_OR_PULSE -> state.copy(
                currentStage = MarchStage.RESPIRATION,
                isConscious = false,
                isBreathing = false,
                hasPulse = false,
                activeFeedbackUk = null,
                interventionsLog = appendLog(
                    state.interventionsLog,
                    "Тригер Tier 1: Відсутнє дихання/пульс — негайна активація СЛР 110 уд/хв"
                )
            )

            ClinicalTrigger.PENETRATING_TORSO_TRAUMA -> state.copy(
                currentStage = MarchStage.RESPIRATION,
                isBreathing = state.isBreathing ?: true,
                hasPenetratingTorsoTrauma = true,
                chestSealApplied = false,
                activeFeedbackUk = null,
                interventionsLog = appendLog(
                    state.interventionsLog,
                    "Тригер Tier 1: Проникаюче поранення тулуба — оклюзійна наліпка, пероральні ліки заблоковано"
                )
            )

            ClinicalTrigger.UNCONSCIOUS_CASUALTY -> state.copy(
                currentStage = MarchStage.AIRWAY,
                isConscious = false,
                isAirwayPatent = false,
                activeFeedbackUk = null,
                interventionsLog = appendLog(
                    state.interventionsLog,
                    "Тригер Tier 1: Поранений непритомний — перевірка дихальних шляхів"
                )
            )
        }
    }

    private fun handleNavigate(
        state: CasualtyClinicalState,
        targetStage: MarchStage,
        forceOverride: Boolean
    ): CasualtyClinicalState {
        if (targetStage.orderIndex <= state.currentStage.orderIndex || forceOverride) {
            val updatedLog = if (forceOverride && targetStage.orderIndex > state.currentStage.orderIndex) {
                appendLog(
                    state.interventionsLog,
                    "Ручний перехід медика на етап ${targetStage.code} (${targetStage.titleUk})"
                )
            } else {
                state.interventionsLog
            }
            return state.copy(
                currentStage = targetStage,
                activeFeedbackUk = null,
                interventionsLog = updatedLog
            )
        }

        // Enforce deterministic life-safety gate: explain why forward skipping is blocked
        val hemorrhageBlocked = state.hasMassiveHemorrhage == true && !state.isBleedingControlled
        val airwayBlocked = state.isAirwayPatent == false
        val cprBlocked = state.isBreathing == false

        if (hemorrhageBlocked || airwayBlocked || cprBlocked) {
            val reason = when {
                hemorrhageBlocked -> "⛔ Спершу зупиніть масивну кровотечу (M), щоб перейти до етапу ${targetStage.code}."
                airwayBlocked -> "⛔ Спершу відновіть прохідність дихальних шляхів (A), щоб перейти до етапу ${targetStage.code}."
                else -> "⛔ У пораненого відсутнє дихання — виконуйте СЛР (R) перед переходом до ${targetStage.code}."
            }
            return state.copy(
                escalationCount = state.escalationCount + 1,
                activeFeedbackUk = reason
            )
        }
        return state.copy(currentStage = targetStage, activeFeedbackUk = null)
    }

    private fun appendLog(existing: List<String>, entry: String): List<String> {
        return if (existing.lastOrNull() == entry) existing else existing + entry
    }
}
