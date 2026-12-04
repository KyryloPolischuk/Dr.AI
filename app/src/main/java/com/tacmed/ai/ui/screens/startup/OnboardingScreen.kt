package com.tacmed.ai.ui.screens.startup

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.tacmed.ai.R
import com.tacmed.ai.ui.components.DrAiLogoMark
import com.tacmed.ai.ui.components.TacticalGlassCard
import com.tacmed.ai.ui.components.TacticalStatusPill
import com.tacmed.ai.ui.theme.LocalTacticalColors
import kotlinx.coroutines.launch

private data class OnboardingSlide(
    val titleUk: String,
    val descriptionUk: String,
    val highlightsUk: List<String>,
    val exampleQueriesUk: List<String> = emptyList(),
    val icon: ImageVector? = null,
    val useBrandCross: Boolean = false
)

/**
 * Reusable 4-slide Ukrainian onboarding / instructions carousel shown on first launch
 * and re-accessible anytime from Settings ("Інструкція та можливості").
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnboardingScreen(
    onFinish: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tactical = LocalTacticalColors.current
    val scope = rememberCoroutineScope()

    val slides = remember {
        listOf(
            OnboardingSlide(
                titleUk = "Миттєвий офлайн-асистент тактичної медицини",
                descriptionUk = "Dr. AI працює 100% без інтернету та зв'язку. Описуйте частину тіла й головний симптом — нейронний пошук миттєво підбере точний протокол або алгоритм M.A.R.C.H.",
                highlightsUk = listOf("100% офлайн", "Протокол M.A.R.C.H.", "Відгук < 20 мс"),
                exampleQueriesUk = listOf(
                    "«Вдарився рукою, є синець і набряк»",
                    "«Температура 39 і сильний сухий кашель»",
                    "«У потерпілого судоми та піна з рота»"
                ),
                useBrandCross = true
            ),
            OnboardingSlide(
                titleUk = "Інтерактивні інструменти порятунку прямо в чаті",
                descriptionUk = "Залежно від симптомів у відповіді автоматично з'являються таймер турнікета (попередження 60/90/120 хв) або метроном СЛР 110 уд/хв із вібровідгуком та лічильником циклів 30:2.",
                highlightsUk = listOf("Таймер турнікета", "СЛР 110 уд/хв", "Цикли 30:2"),
                icon = Icons.Rounded.MonitorHeart
            ),
            OnboardingSlide(
                titleUk = "Детермінований захист безпеки ліків",
                descriptionUk = "Шлюз безпеки суворо блокує НПЗЗ (Ібупрофен, Аспірин) при кровотечі та допускає знеболення CWMP/IFAK (Парацетамол, Мелоксикам) лише за безпечних клінічних умов і без алергій.",
                highlightsUk = listOf("Блок НПЗЗ при кровотечі", "Шкала болю 1–10", "CWMP / IFAK"),
                icon = Icons.Rounded.VerifiedUser
            ),
            OnboardingSlide(
                titleUk = "Картки DD Form 1380, Профіль та Нагадування",
                descriptionUk = "Зберігайте картки пораненого (DD Form 1380) у вкладці «Збережені», заповнюйте особистий медичний паспорт у «Профілі» та плануйте локальні нагадування про ліки чи інсулін.",
                highlightsUk = listOf("Вкладка «Збережені»", "Медичний паспорт", "Локальні нагадування"),
                icon = Icons.Rounded.BookmarkAdded
            )
        )
    }

    val pagerState = rememberPagerState(pageCount = { slides.size })
    val isLastPage = pagerState.currentPage == slides.lastIndex

    val canvasBrush = Brush.verticalGradient(
        colors = listOf(tactical.canvasTop, tactical.canvasBottom)
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(canvasBrush)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 12.dp)
    ) {
        // Top Bar: Brand + "Пропустити"
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DrAiLogoMark(size = 24.dp)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(id = R.string.app_name),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = tactical.onCanvasPrimary
                )
            }

            TextButton(onClick = onFinish) {
                Text(
                    text = stringResource(id = R.string.onboarding_skip),
                    style = MaterialTheme.typography.labelLarge,
                    color = tactical.onCanvasPrimary
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Swipeable 4-Slide Carousel
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            pageSpacing = 16.dp
        ) { pageIndex ->
            val slide = slides[pageIndex]
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                TacticalGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 28.dp,
                    contentPadding = PaddingValues(24.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        // Hero Emblem / Icon Medallion
                        Surface(
                            shape = CircleShape,
                            color = tactical.nestedCardSurface,
                            border = BorderStroke(1.dp, tactical.cardBorder),
                            modifier = Modifier.size(96.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (slide.useBrandCross) {
                                    DrAiLogoMark(size = 54.dp)
                                } else if (slide.icon != null) {
                                    Icon(
                                        imageVector = slide.icon,
                                        contentDescription = null,
                                        tint = tactical.criticalAccent,
                                        modifier = Modifier.size(46.dp)
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(24.dp))

                        Text(
                            text = "${pageIndex + 1} / ${slides.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = tactical.khakiAccent
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                            text = slide.titleUk,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center
                        )

                        Spacer(modifier = Modifier.height(14.dp))

                        Text(
                            text = slide.descriptionUk,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )

                        Spacer(modifier = Modifier.height(18.dp))

                        if (slide.exampleQueriesUk.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = tactical.nestedCardSurface,
                                border = BorderStroke(1.dp, tactical.cardBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "Приклади запитів (частина тіла + симптом):",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = tactical.khakiAccent
                                    )
                                    slide.exampleQueriesUk.forEach { exampleUk ->
                                        Text(
                                            text = "• $exampleUk",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(16.dp))
                        } else {
                            Spacer(modifier = Modifier.height(4.dp))
                        }

                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            slide.highlightsUk.forEach { badgeText ->
                                TacticalStatusPill(
                                    text = badgeText,
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        // Animated Page Indicator Dots
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            repeat(slides.size) { index ->
                val selected = pagerState.currentPage == index
                val indicatorWidth by animateDpAsState(
                    targetValue = if (selected) 26.dp else 8.dp,
                    label = "onboarding_dot_width"
                )
                Box(
                    modifier = Modifier
                        .height(8.dp)
                        .width(indicatorWidth)
                        .clip(CircleShape)
                        .background(
                            if (selected) {
                                tactical.criticalAccent
                            } else {
                                tactical.onCanvasPrimary.copy(alpha = 0.35f)
                            }
                        )
                )
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        // Primary CTA Button ("Далі" / "Почати")
        Button(
            onClick = {
                if (isLastPage) {
                    onFinish()
                } else {
                    scope.launch {
                        pagerState.animateScrollToPage(pagerState.currentPage + 1)
                    }
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
            shape = RoundedCornerShape(18.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = tactical.criticalAccent,
                contentColor = tactical.onCriticalAccent
            )
        ) {
            Text(
                text = stringResource(
                    id = if (isLastPage) R.string.onboarding_start else R.string.onboarding_next
                ),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.width(8.dp))
            Icon(
                imageVector = if (isLastPage) Icons.Rounded.Check else Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescription = null,
                modifier = Modifier.size(20.dp)
            )
        }

        Spacer(modifier = Modifier.height(10.dp))
    }
}
