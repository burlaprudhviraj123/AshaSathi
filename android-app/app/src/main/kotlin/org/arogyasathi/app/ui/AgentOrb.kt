package org.arogyasathi.app.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** What the agent is doing right now. Drives the star's face, motion and aura. */
internal enum class AgentState { Idle, Listening, Thinking, Speaking }

/* ───────────────────────── 3D fur-star agent mascot ───────────────────────── */

/** All mascot geometry is derived from one size so the layers line up exactly. */
private class StarSpec(val s: Float) {
    val c = Offset(s * 0.5f, s * 0.57f)
    val outer = s * 0.47f
    val inner = outer * 0.40f
    val eyeDx = s * 0.125f
    val eyeY = c.y - s * 0.02f
    val lensR = s * 0.088f
    val mouth = Offset(c.x, c.y + s * 0.125f)
}

/** Plump 5-point star: every corner is smoothed with a quadratic curve. */
private fun roundedStarPath(spec: StarSpec): Path {
    val pts = List(10) { i ->
        val a = -PI / 2 + i * PI / 5
        val rad = if (i % 2 == 0) spec.outer else spec.inner
        Offset(spec.c.x + (rad * cos(a)).toFloat(), spec.c.y + (rad * sin(a)).toFloat())
    }
    fun mid(a: Offset, b: Offset) = Offset((a.x + b.x) / 2f, (a.y + b.y) / 2f)
    return Path().apply {
        val start = mid(pts[9], pts[0])
        moveTo(start.x, start.y)
        for (i in 0 until 10) {
            val p = pts[i]
            val m = mid(p, pts[(i + 1) % 10])
            quadraticTo(p.x, p.y, m.x, m.y)
        }
        close()
    }
}

private class FurStrand(val from: Offset, val to: Offset, val color: Color)

/**
 * Static layer: furry golden star, cheeks, spectacles and the medical cap.
 * Nothing here reads animated state, so it is drawn once and cached.
 */
@Composable
private fun StarBody(modifier: Modifier = Modifier) {
    Box(
        modifier.drawWithCache {
            val spec = StarSpec(size.minDimension)
            val s = spec.s
            val c = spec.c
            val star = roundedStarPath(spec)
            val rnd = Random(11)

            // Fur strands inside the star (clipped to its outline when drawn)
            val inside = List(240) {
                val p = Offset(
                    c.x + (rnd.nextFloat() - 0.5f) * s * 0.92f,
                    c.y + (rnd.nextFloat() - 0.55f) * s * 0.84f
                )
                val dir = atan2(p.y - c.y, p.x - c.x) + (rnd.nextFloat() - 0.5f) * 1.0f
                val len = s * (0.035f + rnd.nextFloat() * 0.035f)
                val color = when (rnd.nextInt(3)) {
                    0 -> Color(0xFFFFF4B8).copy(alpha = 0.75f)
                    1 -> Color(0xFFFFD24D).copy(alpha = 0.8f)
                    else -> Color(0xFFD98A0B).copy(alpha = 0.45f)
                }
                FurStrand(p, Offset(p.x + cos(dir) * len, p.y + sin(dir) * len), color)
            }

            // Fuzzy fur sticking out along the outline
            val measure = PathMeasure().apply { setPath(star, true) }
            val total = measure.length
            val edge = List(170) { i ->
                val d = total * (i + rnd.nextFloat() * 0.8f) / 170f
                val p = measure.getPosition(d)
                val t = measure.getTangent(d)
                var n = Offset(t.y, -t.x)
                if (n.x * (p.x - c.x) + n.y * (p.y - c.y) < 0f) n = Offset(-n.x, -n.y)
                val len = s * (0.025f + rnd.nextFloat() * 0.03f)
                val slide = (rnd.nextFloat() - 0.5f) * s * 0.03f
                val shaded = n.x + n.y > 0.3f
                val color = when {
                    shaded -> Color(0xFFE3A21C)
                    rnd.nextBoolean() -> Color(0xFFFFE27A)
                    else -> Color(0xFFFFCB3A)
                }
                FurStrand(
                    Offset(p.x - n.x * s * 0.012f, p.y - n.y * s * 0.012f),
                    Offset(p.x + n.x * len + t.x * slide, p.y + n.y * len + t.y * slide),
                    color
                )
            }

            onDrawBehind {
                val furWidth = s * 0.014f

                // 1) puffy body with a 3D light gradient
                drawPath(
                    star,
                    Brush.radialGradient(
                        listOf(Color(0xFFFFF0A8), Color(0xFFFFCF3F), Color(0xFFE0900F)),
                        center = Offset(c.x - s * 0.12f, c.y - s * 0.15f),
                        radius = s * 0.6f
                    )
                )
                // 2) fur + shading, clipped to the star
                clipPath(star) {
                    inside.forEach {
                        drawLine(it.color, it.from, it.to, strokeWidth = furWidth, cap = StrokeCap.Round)
                    }
                    drawRect(
                        Brush.radialGradient(
                            listOf(Color.Transparent, Color(0xFF8A4B00).copy(alpha = 0.38f)),
                            center = Offset(c.x - s * 0.08f, c.y - s * 0.1f),
                            radius = s * 0.52f
                        )
                    )
                    drawRect(
                        Brush.radialGradient(
                            listOf(Color.White.copy(alpha = 0.4f), Color.Transparent),
                            center = Offset(c.x - s * 0.15f, c.y - s * 0.2f),
                            radius = s * 0.32f
                        )
                    )
                }
                // 3) fuzzy outline
                edge.forEach {
                    drawLine(it.color, it.from, it.to, strokeWidth = furWidth * 1.15f, cap = StrokeCap.Round)
                }

                // 4) rosy cheeks
                listOf(-1f, 1f).forEach { side ->
                    drawCircle(
                        Color(0xFFFF8A6B).copy(alpha = 0.5f),
                        radius = s * 0.045f,
                        center = Offset(c.x + side * s * 0.185f, c.y + s * 0.115f)
                    )
                }

                // 5) spectacles (lens tint, frames, bridge, temple arms)
                val frame = Color(0xFF26323A)
                val frameWidth = s * 0.017f
                listOf(-1f, 1f).forEach { side ->
                    val lc = Offset(c.x + side * spec.eyeDx, spec.eyeY)
                    drawCircle(Color.White.copy(alpha = 0.22f), spec.lensR, lc)
                    drawCircle(frame, spec.lensR, lc, style = Stroke(frameWidth))
                    drawLine(
                        frame,
                        Offset(lc.x + side * spec.lensR, lc.y - spec.lensR * 0.2f),
                        Offset(lc.x + side * (spec.lensR + s * 0.045f), lc.y - spec.lensR * 0.4f),
                        strokeWidth = frameWidth, cap = StrokeCap.Round
                    )
                }
                drawLine(
                    frame,
                    Offset(c.x - spec.eyeDx + spec.lensR, spec.eyeY),
                    Offset(c.x + spec.eyeDx - spec.lensR, spec.eyeY),
                    strokeWidth = frameWidth, cap = StrokeCap.Round
                )

                // 6) medical (nurse) cap with a red cross, tilted on the top tip
                val capW = s * 0.36f
                val capH = s * 0.17f
                val capC = Offset(c.x, c.y - spec.outer * 0.85f + s * 0.0f)
                rotate(-9f, pivot = capC) {
                    val left = capC.x - capW / 2f
                    val top = capC.y - capH / 2f
                    // contact shadow on the fur
                    drawOval(
                        Color.Black.copy(alpha = 0.18f),
                        topLeft = Offset(capC.x - capW * 0.45f, capC.y + capH * 0.38f),
                        size = Size(capW * 0.9f, capH * 0.24f)
                    )
                    // cap body
                    drawRoundRect(
                        Brush.verticalGradient(
                            listOf(Color.White, Color(0xFFE3EEF0)),
                            startY = top, endY = top + capH
                        ),
                        topLeft = Offset(left, top),
                        size = Size(capW, capH),
                        cornerRadius = CornerRadius(capH * 0.35f)
                    )
                    // band
                    drawRoundRect(
                        Color(0xFFBFDDE0),
                        topLeft = Offset(left, top + capH * 0.74f),
                        size = Size(capW, capH * 0.26f),
                        cornerRadius = CornerRadius(capH * 0.13f)
                    )
                    // outline
                    drawRoundRect(
                        Color(0xFFA9C5CA),
                        topLeft = Offset(left, top),
                        size = Size(capW, capH),
                        cornerRadius = CornerRadius(capH * 0.35f),
                        style = Stroke(s * 0.008f)
                    )
                    // red cross
                    val cross = Color(0xFFE53935)
                    val arm = capH * 0.46f
                    val thick = capH * 0.16f
                    val cc = Offset(capC.x, capC.y - capH * 0.1f)
                    drawRoundRect(
                        cross,
                        topLeft = Offset(cc.x - arm / 2f, cc.y - thick / 2f),
                        size = Size(arm, thick),
                        cornerRadius = CornerRadius(thick * 0.3f)
                    )
                    drawRoundRect(
                        cross,
                        topLeft = Offset(cc.x - thick / 2f, cc.y - arm / 2f),
                        size = Size(thick, arm),
                        cornerRadius = CornerRadius(thick * 0.3f)
                    )
                }
            }
        }
    )
}

@Composable
internal fun AgentOrb(
    state: AgentState,
    level: Float,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val transition = rememberInfiniteTransition(label = "star")
    val bob by transition.animateFloat(
        -1f, 1f,
        infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "bob"
    )
    val breath by transition.animateFloat(
        0.97f, 1.04f,
        infiniteRepeatable(tween(1500), RepeatMode.Reverse), label = "breath"
    )
    val ring by transition.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(1600, easing = LinearEasing)), label = "ring"
    )
    val spin by transition.animateFloat(
        0f, 360f,
        infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "spin"
    )
    val wobble by transition.animateFloat(
        -1f, 1f,
        infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "wobble"
    )
    val talk by transition.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(170, easing = LinearEasing), RepeatMode.Reverse), label = "talk"
    )
    val blink by transition.animateFloat(
        1f, 1f,
        infiniteRepeatable(
            keyframes {
                durationMillis = 3600
                1f at 0
                1f at 3300
                0.08f at 3400
                1f at 3520
            }
        ),
        label = "blink"
    )

    Box(
        modifier = modifier
            .size(88.dp)
            .graphicsLayer {
                translationY = bob * 3.dp.toPx()
                rotationZ = when (state) {
                    AgentState.Speaking -> wobble * 5f
                    AgentState.Thinking -> wobble * 3f
                    else -> 0f
                }
                val sc = breath + if (state == AgentState.Listening) level * 0.06f else 0f
                scaleX = sc
                scaleY = sc
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
    ) {
        val tealColor = Ui.Teal
        val coralColor = Ui.Coral
        val sunColor = Ui.Sun

        // Layer 1: ground shadow + state aura
        Canvas(Modifier.fillMaxSize()) {
            val spec = StarSpec(size.minDimension)
            val s = spec.s
            val c = spec.c
            val r = s * 0.44f
            drawOval(
                Color.Black.copy(alpha = 0.14f),
                topLeft = Offset(c.x - r * 0.7f, s * 0.94f),
                size = Size(r * 1.4f, s * 0.07f)
            )
            when (state) {
                AgentState.Listening -> for (i in 0..1) {
                    val p = (ring + i * 0.5f) % 1f
                    drawCircle(
                        tealColor.copy(alpha = (1f - p) * 0.55f),
                        radius = r * (1f + p * (0.6f + level * 0.7f)),
                        center = c,
                        style = Stroke(3.dp.toPx())
                    )
                }
                AgentState.Thinking -> rotate(spin, pivot = c) {
                    drawArc(
                        brush = Brush.sweepGradient(listOf(Color.Transparent, coralColor), center = c),
                        startAngle = 0f, sweepAngle = 300f, useCenter = false,
                        topLeft = Offset(c.x - r * 1.15f, c.y - r * 1.15f),
                        size = Size(r * 2.3f, r * 2.3f),
                        style = Stroke(4.dp.toPx(), cap = StrokeCap.Round)
                    )
                }
                AgentState.Speaking -> drawCircle(
                    Brush.radialGradient(listOf(sunColor.copy(alpha = 0.6f), Color.Transparent), center = c, radius = r * 1.8f),
                    radius = r * 1.8f, center = c
                )
                AgentState.Idle -> drawCircle(
                    Brush.radialGradient(listOf(sunColor.copy(alpha = 0.4f), Color.Transparent), center = c, radius = r * 1.6f),
                    radius = r * 1.6f, center = c
                )
            }
        }

        // Layer 2: furry star + glasses + medical cap (cached)
        StarBody(Modifier.fillMaxSize())

        // Layer 3: living face (eyes, glare, mouth)
        Canvas(Modifier.fillMaxSize()) {
            val spec = StarSpec(size.minDimension)
            val s = spec.s
            val er = spec.lensR * 0.8f

            listOf(-1f, 1f).forEach { side ->
                val ec = Offset(spec.c.x + side * spec.eyeDx, spec.eyeY)
                // eye white (squashes when blinking)
                drawOval(
                    Color.White,
                    topLeft = Offset(ec.x - er, ec.y - er * blink),
                    size = Size(er * 2f, er * 2f * blink)
                )
                // where the star is looking
                val look = when (state) {
                    AgentState.Thinking -> Offset(0.28f, -0.3f)
                    AgentState.Listening -> Offset(0f, -0.12f)
                    AgentState.Speaking -> Offset(0f, 0.05f)
                    AgentState.Idle -> Offset(wobble * 0.15f, 0.02f)
                }
                val pr = er * (if (state == AgentState.Listening) 0.62f else 0.52f)
                val pc = Offset(ec.x + look.x * er, ec.y + look.y * er)
                drawOval(
                    Color(0xFF1B1B25),
                    topLeft = Offset(pc.x - pr, pc.y - pr * blink),
                    size = Size(pr * 2f, pr * 2f * blink)
                )
                drawCircle(
                    Color.White.copy(alpha = blink),
                    radius = pr * 0.3f,
                    center = Offset(pc.x - pr * 0.3f, pc.y - pr * 0.3f * blink)
                )
                // lens glare
                drawArc(
                    Color.White.copy(alpha = 0.75f),
                    startAngle = 200f, sweepAngle = 50f, useCenter = false,
                    topLeft = Offset(ec.x - spec.lensR * 0.78f, ec.y - spec.lensR * 0.78f),
                    size = Size(spec.lensR * 1.56f, spec.lensR * 1.56f),
                    style = Stroke(s * 0.012f, cap = StrokeCap.Round)
                )
            }

            // mouth: smile when calm, opens when talking / hearing you
            val open = when (state) {
                AgentState.Speaking -> 0.25f + 0.75f * talk
                AgentState.Listening -> 0.3f + 0.6f * level
                else -> 0f
            }
            val m = spec.mouth
            if (open > 0.05f) {
                val mw = s * 0.075f
                val mh = s * 0.09f * open
                drawOval(Color(0xFF6B1A1A), Offset(m.x - mw / 2f, m.y - mh / 2f), Size(mw, mh))
                if (open > 0.5f) {
                    drawOval(
                        Color(0xFFFF8FA3),
                        Offset(m.x - mw * 0.3f, m.y + mh * 0.05f),
                        Size(mw * 0.6f, mh * 0.4f)
                    )
                }
            } else {
                drawArc(
                    Color(0xFF5A2A10),
                    startAngle = 25f, sweepAngle = 130f, useCenter = false,
                    topLeft = Offset(m.x - s * 0.06f, m.y - s * 0.05f),
                    size = Size(s * 0.12f, s * 0.09f),
                    style = Stroke(s * 0.016f, cap = StrokeCap.Round)
                )
            }
        }

        // Tap hint badge
        Box(
            Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 4.dp, bottom = 2.dp)
                .size(26.dp)
                .shadow(4.dp, CircleShape)
                .clip(CircleShape)
                .background(Ui.Teal)
                .border(2.dp, Color.White, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                if (state == AgentState.Speaking) Icons.Rounded.GraphicEq else Icons.Rounded.Mic,
                contentDescription = "Talk to the AshaSathi agent",
                tint = Color.White,
                modifier = Modifier.size(15.dp)
            )
        }
    }
}