package pe.aioo.openmoa.view

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import androidx.core.graphics.withSave
import pe.aioo.openmoa.config.Fighter
import pe.aioo.openmoa.view.FightState.Move
import kotlin.math.min
import kotlin.math.roundToInt

internal class FightArena(resources: Resources, fighter: Fighter) {
    val state = FightState()
    val centers = FloatArray(FightState.SLOT_COUNT)
    private var slot = state.slot
    private var stepFrom = 0f
    private var stepStarted = -STEP_MS
    private val sheet = (resources.getDrawable(fighter.sheet, null) as BitmapDrawable).bitmap
    private val rival = (resources.getDrawable(Fighter.entries.first { it != fighter }.sheet, null) as BitmapDrawable).bitmap
    private val kyo = if (fighter == Fighter.KYO) sheet else rival
    private val accent = fighter.accent
    private val pixel = Paint(0).apply { isFilterBitmap = false }
    private val guard = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xff90edff.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val src = Rect()
    private val dst = Rect()
    private val trail = PorterDuffColorFilter(accent, PorterDuff.Mode.SRC_IN)
    private val flash = PorterDuffColorFilter(0xaaffefde.toInt(), PorterDuff.Mode.SRC_ATOP)
    private val glow = Paint().apply {
        shader = RadialGradient(0f, 0f, 1f, accent, accent and 0xffffff, Shader.TileMode.CLAMP)
    }
    private var move = Move.JAB
    private var blocked = false
    private var duration = 0
    private var started = 0L

    private fun center(now: Long): Float {
        val remaining = 1f - ((now - stepStarted) / STEP_MS.toFloat()).coerceIn(0f, 1f)
        return centers[slot] + (stepFrom - centers[slot]) * remaining * remaining
    }

    fun active(now: Long) = now - started < duration || now - stepStarted < STEP_MS

    fun start(next: Move, now: Long) {
        if (state.slot != slot) {
            stepFrom = center(now)
            stepStarted = now
            slot = state.slot
        }
        val gap = now - started
        val normal = next.durationMs
        duration = if (gap in 1..299) (gap.toInt() + 50).coerceIn(150, normal) else normal
        move = next
        blocked = state.guarded && next != Move.POOR && next != Move.BAD && next != Move.MAX
        started = now
    }

    // Each 144 × 128 cell is anchored at the feet. The last two rows are centered fire effects.
    private fun Canvas.sprite(row: Int, frame: Int, x: Float, y: Float, image: Bitmap = sheet) {
        src.set(frame * 144, row * 128, frame * 144 + 144, row * 128 + 128)
        val cx = x.roundToInt()
        val cy = y.roundToInt()
        dst.set(cx - 72, cy - 64, cx + 72, cy + 64)
        drawBitmap(image, src, dst, pixel)
    }

    private fun Canvas.bloom(x: Float, y: Float, radius: Float, alpha: Int) = withSave {
        translate(x, y)
        scale(radius, radius)
        glow.alpha = alpha
        drawCircle(0f, 0f, 1f, glow)
    }

    private fun Canvas.sparks(x: Float, y: Float, progress: Float, power: Float) = withSave {
        translate(x, y)
        rotate(-18f)
        val fade = 1f - progress
        repeat(9) { i ->
            val distance = (12f + (i * 7 % 13)) * power
            val start = distance * progress
            val end = start + distance * fade * .72f
            pixel.color = if (blocked) guard.color else accent
            pixel.alpha = (fade * 240).toInt()
            drawRect(start, -1.5f, end, 1.5f, pixel)
            pixel.color = Color.WHITE
            pixel.alpha = (fade * 255).toInt()
            drawRect(start, -1f, (start + end) * .5f, 1f, pixel)
            rotate(40f)
        }
        pixel.alpha = 255
    }

    private fun Canvas.shadow(x: Float) {
        pixel.color = 0x660f0d23
        drawOval(x - 31f, -9f, x + 31f, -2f, pixel)
        pixel.alpha = 255
    }

    private fun Canvas.idle(image: Bitmap, beat: Int) = withSave {
        // Kyo's stance looks left, while his strikes and the arena's local axis face right.
        if (image === kyo) scale(-1f, 1f)
        sprite(0, min(beat, 14 - beat), 0f, -71f, image)
    }

    private fun Canvas.defend(image: Bitmap, beat: Int, progress: Float) = withSave {
        scale(-1f, 1f)
        if (progress < 0f) {
            idle(image, beat)
            return@withSave
        }
        val arc = 4f * progress * (1f - progress)
        if (blocked) {
            translate(-6f * arc, 0f)
            val guardRow = if (image === kyo) Move.POOR.row else Move.JAB.row
            sprite(guardRow, 0, 0f, -71f, image)
            guard.alpha = ((1f - progress) * 255).toInt()
            drawArc(-8f, -108f, 46f, -26f, -70f, 140f, false, guard)
            return@withSave
        }
        val launch = move == Move.MAX
        val reaction = if (launch || move == Move.BAD) Move.BAD else Move.POOR
        val frame = reaction.frames[(progress * reaction.frames.size).toInt().coerceAtMost(reaction.frames.lastIndex)]
        translate(-arc * (if (launch) 45f else if (reaction == Move.BAD) 19f else 11f), if (launch) -16f * arc else 0f)
        if (launch) rotate(-25f * arc, 0f, -65f)
        if (progress < .18f) pixel.colorFilter = flash
        sprite(reaction.row, frame, 0f, -71f, image)
        pixel.colorFilter = null
    }

    fun draw(canvas: Canvas, width: Int, height: Int, now: Long, motion: Boolean) = canvas.withSave {
        val scale = min(height / 144f, width / 358f)
        val gap = 106f
        val side = if (state.facingLeft) -1f else 1f
        // Reserve half the separation at each end so both fighters stay on the row.
        val anchor = if (motion) center(now) else centers[slot]
        val span = centers.last() - centers.first()
        val rowCenter = (centers.first() + centers.last()) / 2
        val inset = if (span > 0f) min(1f, gap * scale / span) else 1f
        val margin = (gap / 2 + 64f) * scale
        val middle = (anchor + (rowCenter - anchor) * inset).coerceIn(margin, width - margin)
        translate(middle, height.toFloat())
        scale(side * scale, scale)
        translate(-gap / 2, 0f)
        shadow(0f)
        shadow(gap)
        val age = now - started
        val beat = if (motion) (now / 125 % 14).toInt() else 0
        val otherBeat = if (motion) (beat + 5) % 14 else 0
        if (age >= duration || !motion) {
            idle(sheet, beat)
            translate(gap, 0f)
            scale(-1f, 1f)
            idle(rival, otherBeat)
            return@withSave
        }

        // A counter swaps the attacker and defender on the same impact clock.
        val counter = move == Move.POOR || move == Move.BAD
        val attack = when (move) {
            Move.POOR -> Move.JAB
            Move.BAD -> Move.HEAVY
            else -> move
        }
        if (counter) {
            translate(gap, 0f)
            scale(-1f, 1f)
        }
        val t = age.toFloat() / duration
        val max = attack == Move.MAX
        val fiery = attack == Move.WAVE || attack == Move.RISE || max
        val impact = if (max) .31f else .24f
        val p = (t - impact) / (1f - impact)
        withSave {
            translate(gap, 0f)
            defend(if (counter) sheet else rival, if (counter) beat else otherBeat, p)
        }

        val peak = attack.peak
        val frames = attack.frames
        val index = when {
            t < impact -> (t / impact * peak).toInt()
            t < impact + .14f -> peak
            else -> peak + ((t - impact - .14f) / (.86f - impact) * (frames.size - peak)).toInt()
        }
        val frame = frames[index.coerceIn(0, frames.lastIndex)]
        val push = min(t / impact, (1f - t) / .52f)
        val x = (if (fiery) 10f else gap - 76f) * push
        val y = -71f - if (attack == Move.RISE) 10f * push else 0f
        if (fiery) {
            bloom(x + 24f, -62f, if (max) 75f else 53f, (push * 110).toInt())
            if (p in 0f..0.4f) {
                pixel.colorFilter = trail
                pixel.alpha = (100 * (1 - p / .4f)).toInt()
                sprite(attack.row, frame, x - 14, y)
                pixel.alpha = 255
                pixel.colorFilter = null
            }
        }
        sprite(attack.row, frame, x, y, if (counter) rival else sheet)
        if (p < 0f) return@withSave
        val contact = gap - if (blocked) 42f else 18f
        if (fiery) {
            val advance = 1f - (1f - p) * (1f - p)
            val fx = contact - 30 + advance * (if (blocked) 20 else 55)
            val fy = if (attack == Move.RISE) -43 - advance * 49 else -63f
            bloom(fx, fy, if (max) 74f else 45f, (175 * (1 - p)).toInt())
            pixel.alpha = (255 * min(1f, (1f - p) * 4)).toInt()
            withSave {
                translate(fx, fy)
                if (max) scale(1.42f, 1.25f)
                sprite(if (attack == Move.WAVE) 8 else 9, (p * 8).toInt().coerceAtMost(7), 0f, 0f)
            }
            pixel.alpha = 255
        }
        if (p < .6f) {
            val hitY = when (attack) {
                Move.RISE -> -98f
                Move.KICK -> -70f
                else -> -81f
            }
            sparks(contact, hitY, p / .6f, if (max) 2.1f else if (blocked) .65f else 1.1f)
        }
    }

    private companion object {
        const val STEP_MS = 165L
    }
}
