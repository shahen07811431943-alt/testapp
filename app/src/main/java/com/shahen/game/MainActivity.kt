package com.shahen.game

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.random.Random

// ---------- Constants (logical world 800 x 400) ----------
private const val W = 800f
private const val H = 400f
private const val GROUND = 330f
private const val PLAYER_X = 120f
private const val PW = 40f
private const val PH = 52f
private const val GRAVITY = 0.85f
private const val JUMP_V = -15f
private const val BASE_SPEED = 6f
private const val MAX_SPEED = 13f
private const val POINTS_PER_LEVEL = 500

enum class Phase { MENU, PLAYING, QUIZ, OVER }

data class Obstacle(
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float,
    val coin: Boolean
)

data class Quiz(val question: String, val options: List<Int>, val answer: Int)

private fun overlaps(
    ax: Float, ay: Float, aw: Float, ah: Float,
    bx: Float, by: Float, bw: Float, bh: Float
): Boolean = ax < bx + bw && ax + aw > bx && ay < by + bh && ay + ah > by

// ---------- Game logic ----------
class Game(context: Context) {
    private val prefs = context.getSharedPreferences("arena", Context.MODE_PRIVATE)

    var phase by mutableStateOf(Phase.MENU)
    var playerY by mutableStateOf(GROUND - PH)
    var score by mutableStateOf(0)
    var coins by mutableStateOf(0)
    var lives by mutableStateOf(3)
    var level by mutableStateOf(1)
    var best by mutableStateOf(prefs.getInt("best", 0))
    var quiz by mutableStateOf<Quiz?>(null)
    val obstacles = mutableStateListOf<Obstacle>()

    private var vy = 0f
    private var distance = 0f
    private var bonus = 0
    private var speed = BASE_SPEED
    private var spawnTimer = 60

    fun start() {
        obstacles.clear()
        playerY = GROUND - PH
        vy = 0f
        distance = 0f
        bonus = 0
        score = 0
        coins = 0
        lives = 3
        level = 1
        speed = BASE_SPEED
        spawnTimer = 60
        quiz = null
        phase = Phase.PLAYING
    }

    fun jump() {
        if (phase == Phase.PLAYING && playerY >= GROUND - PH - 0.5f) vy = JUMP_V
    }

    fun step() {
        if (phase != Phase.PLAYING) return

        // Physics
        vy += GRAVITY
        var ny = playerY + vy
        if (ny >= GROUND - PH) {
            ny = GROUND - PH
            vy = 0f
        }
        playerY = ny

        // Distance, speed and score
        distance += speed
        score = (distance / 20f).toInt() + bonus

        // Move obstacles and resolve collisions in one pass
        val next = ArrayList<Obstacle>(obstacles.size)
        for (o in obstacles) {
            val nx = o.x - speed
            if (nx + o.w < -20f) continue
            val hit = overlaps(PLAYER_X, playerY, PW, PH, nx, o.y, o.w, o.h)
            if (hit && o.coin) {
                coins++
                bonus += 5
                continue
            }
            if (hit) {
                lives--
                continue
            }
            next.add(o.copy(x = nx))
        }
        obstacles.clear()
        obstacles.addAll(next)

        // Spawning
        spawnTimer--
        if (spawnTimer <= 0) {
            spawn()
            spawnTimer = 55 + Random.nextInt(45)
        }

        // Level progression: every few hundred points triggers a bonus math question
        val newLevel = 1 + score / POINTS_PER_LEVEL
        if (newLevel > level) {
            level = newLevel
            speed = minOf(MAX_SPEED, BASE_SPEED + (level - 1) * 0.8f)
            quiz = makeQuiz()
            phase = Phase.QUIZ
            return
        }

        if (lives <= 0) gameOver()
    }

    private fun spawn() {
        if (Random.nextFloat() < 0.3f) {
            obstacles.add(Obstacle(W + 20f, GROUND - 100f, 22f, 22f, coin = true))
        } else {
            val h = 40f + Random.nextInt(30)
            val w = 26f + Random.nextInt(18)
            obstacles.add(Obstacle(W + 20f, GROUND - h, w, h, coin = false))
        }
    }

    fun answer(index: Int) {
        val q = quiz ?: return
        if (q.options[index] == q.answer) {
            bonus += 50
            coins += 5
        } else {
            lives--
        }
        score = (distance / 20f).toInt() + bonus
        quiz = null
        obstacles.removeAll { it.x < 300f } // clear the path before resuming
        spawnTimer = 80
        if (lives <= 0) gameOver() else phase = Phase.PLAYING
    }

    private fun gameOver() {
        phase = Phase.OVER
        if (score > best) {
            best = score
            prefs.edit().putInt("best", best).apply()
        }
    }

    private fun makeQuiz(): Quiz {
        val a = Random.nextInt(2, 13)
        val b = Random.nextInt(2, 13)
        val plus = Random.nextBoolean()
        val answer = if (plus) a + b else a * b
        val options = mutableSetOf(answer)
        while (options.size < 3) {
            var offset = Random.nextInt(-9, 10)
            if (offset == 0) offset = 1
            options.add((answer + offset).coerceAtLeast(1))
        }
        val symbol = if (plus) "+" else "×"
        return Quiz("$a $symbol $b = ?", options.shuffled(), answer)
    }
}

// ---------- Activity ----------
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                val game = remember { Game(applicationContext) }
                ArenaScreen(game)
            }
        }
    }
}

@Composable
fun ArenaScreen(game: Game) {
    // Game loop: runs one step per frame only while playing
    LaunchedEffect(game.phase) {
        if (game.phase == Phase.PLAYING) {
            while (game.phase == Phase.PLAYING) {
                withFrameNanos { game.step() }
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(onTap = { game.jump() })
            }
    ) {
        Canvas(Modifier.fillMaxSize()) { drawWorld(game) }
        Hud(game)
        when (game.phase) {
            Phase.MENU -> MenuPanel(game)
            Phase.QUIZ -> QuizPanel(game)
            Phase.OVER -> OverPanel(game)
            Phase.PLAYING -> Unit
        }
    }
}

// ---------- Drawing ----------
private fun DrawScope.drawWorld(game: Game) {
    val sx = size.width / W
    val sy = size.height / H

    val sky = when (game.level % 3) {
        1 -> Color(0xFF1E3A5F)
        2 -> Color(0xFF3B1F4A)
        else -> Color(0xFF1F4A3A)
    }
    drawRect(color = sky, size = size)
    drawRect(
        color = Color(0xFF2E2A24),
        topLeft = Offset(0f, GROUND * sy),
        size = Size(size.width, size.height - GROUND * sy)
    )

    drawRoundRect(
        color = Color(0xFFFFC857),
        topLeft = Offset(PLAYER_X * sx, game.playerY * sy),
        size = Size(PW * sx, PH * sy),
        cornerRadius = CornerRadius(8f * sx)
    )

    for (o in game.obstacles) {
        if (o.coin) {
            drawCircle(
                color = Color(0xFFFFD700),
                radius = o.w * sx / 2f,
                center = Offset((o.x + o.w / 2f) * sx, (o.y + o.h / 2f) * sy)
            )
        } else {
            val path = Path().apply {
                moveTo(o.x * sx, (o.y + o.h) * sy)
                lineTo((o.x + o.w / 2f) * sx, o.y * sy)
                lineTo((o.x + o.w) * sx, (o.y + o.h) * sy)
                close()
            }
            drawPath(path, Color(0xFFE63946))
        }
    }
}

// ---------- UI overlays ----------
@Composable
private fun Hud(game: Game) {
    if (game.phase == Phase.MENU) return
    Row(
        Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(12.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text("النقاط: ${game.score}", color = Color.White, fontWeight = FontWeight.Bold)
        Text("❤ ${game.lives}", color = Color.White, fontWeight = FontWeight.Bold)
        Text("عملات: ${game.coins}", color = Color(0xFFFFD700))
        Text("المستوى ${game.level}", color = Color.White)
    }
}

@Composable
private fun CenterPanel(content: @Composable ColumnScope.() -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xCC000000)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.padding(24.dp)
        ) {
            content()
        }
    }
}

@Composable
private fun MenuPanel(game: Game) {
    CenterPanel {
        Text("ركض الساحة", fontSize = 40.sp, fontWeight = FontWeight.Bold, color = Color.White)
        Text("اقفز فوق الشوك، واجمع العملات، وأجب عن سؤال المكافأة عند كل مستوى", color = Color.LightGray)
        Text("أفضل نتيجة: ${game.best}", color = Color(0xFFFFD700))
        Button(onClick = { game.start() }) { Text("ابدأ") }
    }
}

@Composable
private fun QuizPanel(game: Game) {
    val q = game.quiz ?: return
    CenterPanel {
        Text("مكافأة المستوى ${game.level}!", fontSize = 26.sp, color = Color.White, fontWeight = FontWeight.Bold)
        Text("الإجابة الصحيحة تمنحك 50 نقطة و5 عملات، والخاطئة تكلّفك قلباً", color = Color.LightGray)
        Text(q.question, fontSize = 34.sp, color = Color.White, fontWeight = FontWeight.Bold)
        q.options.forEachIndexed { index, value ->
            Button(
                onClick = { game.answer(index) },
                modifier = Modifier.fillMaxWidth(0.6f)
            ) { Text(value.toString(), fontSize = 20.sp) }
        }
    }
}

@Composable
private fun OverPanel(game: Game) {
    CenterPanel {
        Text("انتهت اللعبة", fontSize = 36.sp, fontWeight = FontWeight.Bold, color = Color.White)
        Text("النتيجة: ${game.score}", fontSize = 22.sp, color = Color.White)
        Text("أفضل نتيجة: ${game.best}", color = Color(0xFFFFD700))
        Button(onClick = { game.start() }) { Text("إعادة اللعب") }
    }
}
