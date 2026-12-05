package com.hassan.snake

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.random.Random

class GameView(context: Context) : View(context) {

    private data class Cell(val x: Int, val y: Int)
    private data class Enemy(var x: Int, var y: Int)
    private enum class Food { APPLE, BANANA, TOXIC }
    private enum class SpecialKind { GOLDEN, SHIELD, FREEZE, MAGNET }
    private data class Special(val x: Int, val y: Int, val kind: SpecialKind, var ticksLeft: Int)
    private enum class State { MENU, PLAYING, OVER }
    private enum class MenuTab { HOME, LEADERBOARD, ACHIEVEMENTS }

    private enum class Difficulty(val label: String, val speedModMs: Long, val enemyMod: Int, val obstacleMod: Int) {
        EASY("EASY", 25L, -1, -2),
        NORMAL("NORMAL", 0L, 0, 0),
        HARD("HARD", -20L, 1, 2)
    }

    private enum class GameMode(val label: String) {
        CLASSIC("CLASSIC"), WRAP("WRAP"), TIME("TIME")
    }

    private enum class MapTheme(val label: String, val board: String, val boardAlt: String, val accent: String) {
        GARDEN("GARDEN", "#161B22", "#182030", "#3FB950"),
        DESERT("DESERT", "#2A2015", "#332819", "#F0A94E"),
        ICE("ICE", "#13202B", "#17283A", "#58C4DC"),
        NEON("NEON", "#1A0F2E", "#22143A", "#FF5DA2")
    }

    private data class Achievement(val id: String, val title: String)
    private val achievementDefs = listOf(
        Achievement("first_bite", "First Bite"),
        Achievement("century", "Century Club"),
        Achievement("high_roller", "High Roller"),
        Achievement("star_collector", "Star Collector"),
        Achievement("shield_breaker", "Shield Breaker"),
        Achievement("rising_star", "Rising Star"),
        Achievement("legend", "True Legend"),
        Achievement("combo_master", "Combo Master")
    )

    private val gridSize = 20
    private val baseTickMs = 120L
    private val comboWindowTicks = 20
    private val timeAttackSeconds = 90

    private val prefs = context.getSharedPreferences("snake", Context.MODE_PRIVATE)
    private var best = prefs.getInt("best", 0)
    private var totalExp = prefs.getInt("totalExp", 0)
    private var soundOn = prefs.getBoolean("soundOn", true)
    private var totalGoldenEaten = prefs.getInt("goldenEaten", 0)
    private var totalShieldSaves = prefs.getInt("shieldSaves", 0)
    private var totalFoodEaten = prefs.getInt("foodEaten", 0)
    private var unlockedAch: MutableSet<String> =
        HashSet(prefs.getStringSet("achievementsUnlocked", emptySet()) ?: emptySet())
    private var difficulty: Difficulty = try {
        Difficulty.valueOf(prefs.getString("difficulty", "NORMAL") ?: "NORMAL")
    } catch (e: Exception) { Difficulty.NORMAL }
    private var gameMode: GameMode = try {
        GameMode.valueOf(prefs.getString("gameMode", "CLASSIC") ?: "CLASSIC")
    } catch (e: Exception) { GameMode.CLASSIC }
    private var mapTheme: MapTheme = try {
        MapTheme.valueOf(prefs.getString("mapTheme", "GARDEN") ?: "GARDEN")
    } catch (e: Exception) { MapTheme.GARDEN }

    private fun loadTopScores(): List<Int> =
        (prefs.getString("topScores", "") ?: "").split(",")
            .mapNotNull { it.trim().toIntOrNull() }
            .sortedDescending().take(5)

    private fun saveScore(newScore: Int) {
        val list = (loadTopScores() + newScore).sortedDescending().take(5)
        prefs.edit().putString("topScores", list.joinToString(",")).apply()
    }

    private val ranks = listOf(
        0 to "Hatchling", 100 to "Rookie", 300 to "Apprentice", 600 to "Adept",
        1000 to "Expert", 2000 to "Veteran", 4000 to "Master",
        8000 to "Grandmaster", 15000 to "Legend", 30000 to "Mythic"
    )

    private fun rankIndex(exp: Int): Int {
        var idx = 0
        for (i in ranks.indices) if (exp >= ranks[i].first) idx = i
        return idx
    }

    private fun rankProgress(exp: Int): Float {
        val idx = rankIndex(exp)
        if (idx == ranks.lastIndex) return 1f
        val cur = ranks[idx].first
        val next = ranks[idx + 1].first
        return ((exp - cur).toFloat() / (next - cur).toFloat()).coerceIn(0f, 1f)
    }

    private fun unlockIfNeeded(id: String, condition: Boolean) {
        if (condition && !unlockedAch.contains(id)) {
            unlockedAch.add(id)
            prefs.edit().putStringSet("achievementsUnlocked", unlockedAch).apply()
            val title = achievementDefs.firstOrNull { it.id == id }?.title ?: id
            achBannerText = title
            achBannerTicks = 70
            play(sndAchievement)
        }
    }

    // ---- Sprites ----
    private fun bmp(name: String): Bitmap {
        val id = resources.getIdentifier(name, "drawable", context.packageName)
        return BitmapFactory.decodeResource(resources, id)
    }
    private val rawBitmaps: Map<String, Bitmap> = mapOf(
        "head" to bmp("snake_head"), "body" to bmp("snake_body"),
        "apple" to bmp("apple"), "banana" to bmp("banana"), "toxic" to bmp("toxic_berry"),
        "golden" to bmp("golden_star"), "shield" to bmp("shield_icon"),
        "freeze" to bmp("freeze_icon"), "magnet" to bmp("magnet_icon"),
        "enemy" to bmp("enemy_slime"), "rock" to bmp("rock")
    )
    private var scaled: Map<String, Bitmap> = emptyMap()

    // ---- Sound ----
    private val soundPool: SoundPool
    private val sndApple: Int
    private val sndBanana: Int
    private val sndHit: Int
    private val sndRankUp: Int
    private val sndClick: Int
    private val sndBonus: Int
    private val sndPowerup: Int
    private val sndAchievement: Int

    init {
        isFocusable = true
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        soundPool = SoundPool.Builder().setMaxStreams(6).setAudioAttributes(attrs).build()
        sndApple = soundPool.load(context, R.raw.eat_apple, 1)
        sndBanana = soundPool.load(context, R.raw.eat_banana, 1)
        sndHit = soundPool.load(context, R.raw.hit, 1)
        sndRankUp = soundPool.load(context, R.raw.rankup, 1)
        sndClick = soundPool.load(context, R.raw.click, 1)
        sndBonus = soundPool.load(context, R.raw.bonus, 1)
        sndPowerup = soundPool.load(context, R.raw.powerup, 1)
        sndAchievement = soundPool.load(context, R.raw.achievement, 1)
    }

    private fun play(id: Int, vol: Float = 0.7f) {
        if (soundOn) soundPool.play(id, vol, vol, 1, 0, 1f)
    }

    private fun toggleSound() {
        soundOn = !soundOn
        prefs.edit().putBoolean("soundOn", soundOn).apply()
    }

    // ---- Game state ----
    private var snake = mutableListOf<Cell>()
    private var prevSnake = listOf<Cell>()
    private var lastStepTime = System.currentTimeMillis()
    private var dx = 1
    private var dy = 0
    private var pendingDx = 1
    private var pendingDy = 0
    private var food = Cell(0, 0)
    private var foodType = Food.APPLE
    private var enemies = mutableListOf<Enemy>()
    private var obstacles = mutableListOf<Cell>()
    private var special: Special? = null
    private var score = 0
    private var state = State.MENU
    private var menuTab = MenuTab.HOME
    private var tickCount = 0
    private var rankedUpThisRun = false
    private var expGainedThisRun = 0
    private var shielded = false
    private var freezeTicks = 0
    private var magnetTicks = 0
    private var flashTicks = 0
    private var flashColor = Color.parseColor("#F5D547")
    private var eatPulseTicks = 0
    private var combo = 1
    private var sinceEat = 999
    private var paused = false
    private var achBannerText: String? = null
    private var achBannerTicks = 0
    private var modeStartTime = System.currentTimeMillis()
    private var timeUp = false

    // ---- Layout ----
    private var boardLeft = 0f
    private var boardTop = 0f
    private var boardSize = 0f
    private var cell = 0f
    private var hudY = 0f
    private val startButton = RectF()
    private val retryButton = RectF()
    private val menuButton = RectF()
    private val pauseButton = RectF()
    private val muteButton = RectF()
    private val leaderboardButton = RectF()
    private val achievementsButton = RectF()
    private val backButton = RectF()
    private val diffButtons = listOf(RectF(), RectF(), RectF())
    private val modeButtons = listOf(RectF(), RectF(), RectF())
    private val themeButtons = listOf(RectF(), RectF(), RectF(), RectF())

    private val handler = Handler(Looper.getMainLooper())
    private fun currentDelay(): Long =
        (baseTickMs + difficulty.speedModMs - score / 5).coerceAtLeast(55L)

    private val tick = object : Runnable {
        override fun run() {
            if (state == State.PLAYING) {
                if (!paused) step()
                if (state == State.PLAYING) handler.postDelayed(this, currentDelay())
            }
        }
    }
    private val renderTick = object : Runnable {
        override fun run() {
            if (state == State.PLAYING) {
                if (!paused) invalidate()
                handler.postDelayed(this, 16L)
            }
        }
    }

    // ---- Paints ----
    private val bgPaint = Paint().apply { color = Color.parseColor("#0D1117") }
    private val boardPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val boardPaintAlt = Paint(Paint.ANTI_ALIAS_FLAG)
    private val frozenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(140, 90, 170, 255) }
    private val shieldRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#58C4DC"); style = Paint.Style.STROKE
    }
    private val flashBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val dimPaint = Paint().apply { color = Color.argb(190, 13, 17, 23) }
    private val hudPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; isFakeBoldText = true; textAlign = Paint.Align.LEFT }
    private val hudRightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; isFakeBoldText = true; textAlign = Paint.Align.RIGHT }
    private val hudCenterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F5D547"); isFakeBoldText = true; textAlign = Paint.Align.CENTER }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; isFakeBoldText = true; textAlign = Paint.Align.CENTER }
    private val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#3FB950"); isFakeBoldText = true; textAlign = Paint.Align.CENTER }
    private val overTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; isFakeBoldText = true; textAlign = Paint.Align.CENTER }
    private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#C9D1D9"); textAlign = Paint.Align.CENTER }
    private val rankPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F5D547"); isFakeBoldText = true; textAlign = Paint.Align.CENTER }
    private val progressBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#30363D") }
    private val progressFg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val buttonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#2EA043") }
    private val buttonPaint2 = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#21262D") }
    private val buttonPaintSel = Paint(Paint.ANTI_ALIAS_FLAG)
    private val buttonTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; isFakeBoldText = true; textAlign = Paint.Align.CENTER }
    private val tinyButtonTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; isFakeBoldText = true; textAlign = Paint.Align.CENTER }
    private val cornerIconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER }
    private val listPaintLocked = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#565D66"); textAlign = Paint.Align.LEFT }
    private val listPaintUnlocked = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F5D547"); isFakeBoldText = true; textAlign = Paint.Align.LEFT }
    private val achBannerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F5D547"); isFakeBoldText = true; textAlign = Paint.Align.CENTER }
    private val achBannerBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(220, 22, 27, 34) }
    private val rect = RectF()

    private var downX = 0f
    private var downY = 0f

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val hudH = h * 0.14f
        boardSize = minOf(w * 0.92f, (h - hudH) * 0.95f)
        boardLeft = (w - boardSize) / 2f
        boardTop = hudH + (h - hudH - boardSize) / 2f
        cell = boardSize / gridSize
        hudY = hudH * 0.7f

        val size = cell.toInt().coerceAtLeast(1)
        scaled = rawBitmaps.mapValues { (_, b) -> Bitmap.createScaledBitmap(b, size, size, true) }

        hudPaint.textSize = hudH * 0.34f
        hudRightPaint.textSize = hudH * 0.34f
        hudCenterPaint.textSize = hudH * 0.28f
        titlePaint.textSize = cell * 1.1f
        subtitlePaint.textSize = cell * 0.68f
        overTitlePaint.textSize = cell * 1.1f
        subPaint.textSize = cell * 0.52f
        rankPaint.textSize = cell * 0.56f
        buttonTextPaint.textSize = cell * 0.65f
        tinyButtonTextPaint.textSize = cell * 0.36f
        cornerIconPaint.textSize = cell * 0.55f
        listPaintLocked.textSize = cell * 0.44f
        listPaintUnlocked.textSize = cell * 0.44f
        achBannerPaint.textSize = cell * 0.46f
        shieldRingPaint.strokeWidth = cell * 0.1f
        flashBorderPaint.strokeWidth = cell * 0.25f

        val bw = boardSize * 0.56f
        val bh = cell * 1.4f
        startButton.set(
            boardLeft + boardSize/2f - bw/2f, boardTop + boardSize*0.66f,
            boardLeft + boardSize/2f + bw/2f, boardTop + boardSize*0.66f + bh
        )
        val smallBw = boardSize * 0.38f
        retryButton.set(
            boardLeft + boardSize/2f - smallBw - cell*0.3f, boardTop + boardSize*0.74f,
            boardLeft + boardSize/2f - cell*0.3f, boardTop + boardSize*0.74f + bh
        )
        menuButton.set(
            boardLeft + boardSize/2f + cell*0.3f, boardTop + boardSize*0.74f,
            boardLeft + boardSize/2f + smallBw + cell*0.3f, boardTop + boardSize*0.74f + bh
        )
        val iconSize = cell * 1.1f
        pauseButton.set(boardLeft+boardSize-iconSize-8f, boardTop+8f, boardLeft+boardSize-8f, boardTop+8f+iconSize)
        muteButton.set(boardLeft+8f, boardTop+8f, boardLeft+8f+iconSize, boardTop+8f+iconSize)

        val rowH3 = cell * 0.95f
        val w3 = boardSize * 0.28f
        val xs3 = floatArrayOf(0.05f, 0.36f, 0.67f)
        val modeY = boardTop + boardSize * 0.325f
        val diffY = boardTop + boardSize * 0.40f
        for (i in 0..2) {
            modeButtons[i].set(boardLeft + boardSize*xs3[i], modeY, boardLeft + boardSize*xs3[i] + w3, modeY + rowH3)
            diffButtons[i].set(boardLeft + boardSize*xs3[i], diffY, boardLeft + boardSize*xs3[i] + w3, diffY + rowH3)
        }

        val rowH4 = cell * 0.95f
        val w4 = boardSize * 0.21f
        val xs4 = floatArrayOf(0.05f, 0.28f, 0.51f, 0.74f)
        val themeY = boardTop + boardSize * 0.475f
        for (i in 0..3) {
            themeButtons[i].set(boardLeft + boardSize*xs4[i], themeY, boardLeft + boardSize*xs4[i] + w4, themeY + rowH4)
        }

        val navW = boardSize * 0.42f
        val navY = boardTop + boardSize * 0.555f
        val navH = cell * 1.1f
        leaderboardButton.set(boardLeft+boardSize/2f-navW-cell*0.2f, navY, boardLeft+boardSize/2f-cell*0.2f, navY+navH)
        achievementsButton.set(boardLeft+boardSize/2f+cell*0.2f, navY, boardLeft+boardSize/2f+navW+cell*0.2f, navY+navH)

        backButton.set(
            boardLeft + boardSize/2f - bw/2f, boardTop + boardSize*0.84f,
            boardLeft + boardSize/2f + bw/2f, boardTop + boardSize*0.84f + bh
        )
    }

    private fun randCell(minDistFromHead: Int = 0): Cell {
        var c: Cell
        var tries = 0
        do {
            c = Cell(Random.nextInt(gridSize), Random.nextInt(gridSize))
            tries++
        } while (
            tries < 300 && (
                snake.contains(c) || obstacles.contains(c) ||
                (food.x == c.x && food.y == c.y) ||
                (special != null && special!!.x == c.x && special!!.y == c.y) ||
                enemies.any { it.x == c.x && it.y == c.y } ||
                (minDistFromHead > 0 && snake.isNotEmpty() &&
                    abs(c.x - snake.first().x) + abs(c.y - snake.first().y) < minDistFromHead)
            )
        )
        return c
    }

    private fun spawnFood() {
        food = randCell()
        val r = Random.nextFloat()
        foodType = when {
            r < 0.45f -> Food.APPLE
            r < 0.80f -> Food.BANANA
            else -> Food.TOXIC
        }
    }

    private fun desiredEnemyCount(): Int {
        val base = (rankIndex(totalExp) / 3).coerceIn(0, 2)
        val fromScore = score / 60
        return (base + fromScore + difficulty.enemyMod).coerceIn(0, 7)
    }

    private fun maybeSpawnEnemies() {
        while (enemies.size < desiredEnemyCount()) {
            val c = randCell(minDistFromHead = 6)
            enemies.add(Enemy(c.x, c.y))
        }
    }

    private fun obstacleCount(): Int = (rankIndex(totalExp) / 2 + difficulty.obstacleMod).coerceIn(0, 8)

    private fun maybeSpawnSpecial() {
        if (special != null) return
        if (Random.nextFloat() > 0.28f) return
        val c = randCell(minDistFromHead = 4)
        val roll = Random.nextFloat()
        val kind = when {
            roll < 0.40f -> SpecialKind.GOLDEN
            roll < 0.60f -> SpecialKind.SHIELD
            roll < 0.80f -> SpecialKind.FREEZE
            else -> SpecialKind.MAGNET
        }
        special = Special(c.x, c.y, kind, 60)
    }

    private fun startGame() {
        snake = mutableListOf(Cell(10, 10), Cell(9, 10), Cell(8, 10))
        prevSnake = snake.toList()
        lastStepTime = System.currentTimeMillis()
        modeStartTime = System.currentTimeMillis()
        timeUp = false
        dx = 1; dy = 0; pendingDx = 1; pendingDy = 0
        score = 0
        tickCount = 0
        obstacles = mutableListOf()
        repeat(obstacleCount()) { obstacles.add(randCell(minDistFromHead = 4)) }
        special = null
        shielded = false
        freezeTicks = 0
        magnetTicks = 0
        flashTicks = 0
        eatPulseTicks = 0
        combo = 1
        sinceEat = 999
        paused = false
        rankedUpThisRun = false
        expGainedThisRun = 0
        enemies = mutableListOf()
        spawnFood()
        maybeSpawnEnemies()
        state = State.PLAYING
        handler.removeCallbacks(tick)
        handler.removeCallbacks(renderTick)
        handler.postDelayed(tick, currentDelay())
        handler.postDelayed(renderTick, 16L)
        invalidate()
    }

    private fun moveEnemies() {
        val head = snake.firstOrNull() ?: return
        for (e in enemies) {
            var ndx: Int
            var ndy: Int
            if (Random.nextFloat() < 0.6f) {
                val diffX = head.x - e.x
                val diffY = head.y - e.y
                if (abs(diffX) > abs(diffY)) { ndx = if (diffX > 0) 1 else -1; ndy = 0 }
                else { ndx = 0; ndy = if (diffY > 0) 1 else -1 }
            } else {
                val d = listOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1).random()
                ndx = d.first; ndy = d.second
            }
            var nx = e.x + ndx
            var ny = e.y + ndy
            if (nx !in 0 until gridSize || ny !in 0 until gridSize || obstacles.any { it.x == nx && it.y == ny }) {
                nx = e.x; ny = e.y
            }
            e.x = nx; e.y = ny
        }
    }

    private fun pullFoodTowardSnake() {
        val head = snake.firstOrNull() ?: return
        val fdx = food.x - head.x
        val fdy = food.y - head.y
        if (fdx == 0 && fdy == 0) return
        var nx = food.x
        var ny = food.y
        if (abs(fdx) > abs(fdy)) nx -= if (fdx > 0) 1 else -1 else ny -= if (fdy > 0) 1 else -1
        val cand = Cell(nx, ny)
        if (cand.x in 0 until gridSize && cand.y in 0 until gridSize &&
            !snake.contains(cand) && !obstacles.contains(cand) &&
            enemies.none { it.x == cand.x && it.y == cand.y }
        ) {
            food = cand
        }
    }

    private fun step() {
        if (gameMode == GameMode.TIME && System.currentTimeMillis() - modeStartTime >= timeAttackSeconds*1000L) {
            timeUp = true
            endGame()
            return
        }

        prevSnake = snake.toList()
        lastStepTime = System.currentTimeMillis()

        dx = pendingDx; dy = pendingDy
        val head = snake.first()
        val rawNext = Cell(head.x + dx, head.y + dy)
        val next = if (gameMode == GameMode.WRAP) {
            Cell(((rawNext.x % gridSize) + gridSize) % gridSize, ((rawNext.y % gridSize) + gridSize) % gridSize)
        } else rawNext

        val outOfBounds = gameMode != GameMode.WRAP &&
            (next.x !in 0 until gridSize || next.y !in 0 until gridSize)
        val hitsWallOrSelfOrRock = outOfBounds || snake.contains(next) || obstacles.contains(next)
        val hitsEnemy = enemies.any { it.x == next.x && it.y == next.y }

        if (hitsWallOrSelfOrRock || hitsEnemy) {
            if (shielded) {
                shielded = false
                flashTicks = 6; flashColor = Color.parseColor("#58C4DC")
                play(sndHit, 0.3f)
                totalShieldSaves++
                prefs.edit().putInt("shieldSaves", totalShieldSaves).apply()
                unlockIfNeeded("shield_breaker", totalShieldSaves >= 5)
                tickAfterBounce()
                return
            } else {
                endGame(); return
            }
        }

        snake.add(0, next)
        var grew = false

        if (next == food) {
            when (foodType) {
                Food.APPLE, Food.BANANA -> {
                    combo = if (sinceEat <= comboWindowTicks) (combo + 1).coerceAtMost(5) else 1
                    sinceEat = 0
                    val base = if (foodType == Food.APPLE) 10 else 15
                    score += base * combo
                    play(if (foodType == Food.APPLE) sndApple else sndBanana)
                    grew = true
                    eatPulseTicks = 6
                    totalFoodEaten++
                    prefs.edit().putInt("foodEaten", totalFoodEaten).apply()
                    unlockIfNeeded("first_bite", true)
                    unlockIfNeeded("combo_master", combo >= 5)
                }
                Food.TOXIC -> {
                    combo = 1; sinceEat = 999
                    score = (score - 15).coerceAtLeast(0)
                    play(sndHit, 0.35f)
                    flashTicks = 6; flashColor = Color.parseColor("#E5484D")
                    if (snake.size > 1) snake.removeAt(snake.lastIndex)
                    eatPulseTicks = 6
                    grew = false
                }
            }
            spawnFood()
            maybeSpawnEnemies()
            maybeSpawnSpecial()
        }

        val sp = special
        if (sp != null && sp.x == next.x && sp.y == next.y) {
            when (sp.kind) {
                SpecialKind.GOLDEN -> {
                    score += 50 * combo
                    sinceEat = 0
                    flashTicks = 8; flashColor = Color.parseColor("#F5D547")
                    eatPulseTicks = 6
                    play(sndBonus)
                    totalGoldenEaten++
                    prefs.edit().putInt("goldenEaten", totalGoldenEaten).apply()
                    unlockIfNeeded("star_collector", totalGoldenEaten >= 10)
                }
                SpecialKind.SHIELD -> { shielded = true; play(sndPowerup) }
                SpecialKind.FREEZE -> { freezeTicks = 40; play(sndPowerup) }
                SpecialKind.MAGNET -> { magnetTicks = 50; play(sndPowerup) }
            }
            special = null
        }

        if (!grew) snake.removeAt(snake.lastIndex)

        tickCount++
        sinceEat++
        if (eatPulseTicks > 0) eatPulseTicks--
        if (freezeTicks > 0) freezeTicks-- else if (tickCount % 2 == 0) moveEnemies()
        if (magnetTicks > 0) {
            magnetTicks--
            if (tickCount % 3 == 0) pullFoodTowardSnake()
        }
        if (flashTicks > 0) flashTicks--
        if (achBannerTicks > 0) { achBannerTicks--; if (achBannerTicks == 0) achBannerText = null }
        if (special != null) {
            special!!.ticksLeft--
            if (special!!.ticksLeft <= 0) special = null
        }

        val h = snake.first()
        if (enemies.any { it.x == h.x && it.y == h.y }) {
            if (shielded) {
                shielded = false
                flashTicks = 6; flashColor = Color.parseColor("#58C4DC")
                play(sndHit, 0.3f)
                totalShieldSaves++
                prefs.edit().putInt("shieldSaves", totalShieldSaves).apply()
                unlockIfNeeded("shield_breaker", totalShieldSaves >= 5)
            } else {
                endGame()
            }
        }
    }

    private fun tickAfterBounce() {
        tickCount++
        sinceEat++
        if (eatPulseTicks > 0) eatPulseTicks--
        if (freezeTicks > 0) freezeTicks--
        if (magnetTicks > 0) magnetTicks--
        if (flashTicks > 0) flashTicks--
        if (achBannerTicks > 0) { achBannerTicks--; if (achBannerTicks == 0) achBannerText = null }
    }

    private fun endGame() {
        state = State.OVER
        handler.removeCallbacks(tick)
        play(sndHit)
        expGainedThisRun = score
        val before = rankIndex(totalExp)
        totalExp += score
        val after = rankIndex(totalExp)
        rankedUpThisRun = after > before
        if (score > best) best = score
        prefs.edit().putInt("best", best).putInt("totalExp", totalExp).apply()
        saveScore(score)
        unlockIfNeeded("century", score >= 100)
        unlockIfNeeded("high_roller", score >= 300)
        unlockIfNeeded("rising_star", after >= 2)
        unlockIfNeeded("legend", after >= 8)
        if (rankedUpThisRun) handler.postDelayed({ play(sndRankUp) }, 350)
        invalidate()
    }

    private fun setDir(ndx: Int, ndy: Int) {
        if (ndx == -dx && ndy == -dy) return
        pendingDx = ndx; pendingDy = ndy
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = event.x; downY = event.y }
            MotionEvent.ACTION_UP -> {
                when (state) {
                    State.MENU -> handleMenuTap(event.x, event.y)
                    State.OVER -> {
                        if (retryButton.contains(event.x, event.y)) { play(sndClick); startGame() }
                        else if (menuButton.contains(event.x, event.y)) {
                            play(sndClick); state = State.MENU; menuTab = MenuTab.HOME; invalidate()
                        }
                    }
                    State.PLAYING -> {
                        if (pauseButton.contains(event.x, event.y)) {
                            paused = !paused; play(sndClick); invalidate()
                        } else if (!paused) {
                            val ddx = event.x - downX
                            val ddy = event.y - downY
                            if (maxOf(abs(ddx), abs(ddy)) >= 30f) {
                                if (abs(ddx) > abs(ddy)) setDir(if (ddx > 0) 1 else -1, 0)
                                else setDir(0, if (ddy > 0) 1 else -1)
                            }
                        }
                    }
                }
            }
        }
        return true
    }

    private fun handleMenuTap(x: Float, y: Float) {
        when (menuTab) {
            MenuTab.HOME -> {
                when {
                    muteButton.contains(x, y) -> { toggleSound(); invalidate() }
                    modeButtons[0].contains(x, y) -> setMode(GameMode.CLASSIC)
                    modeButtons[1].contains(x, y) -> setMode(GameMode.WRAP)
                    modeButtons[2].contains(x, y) -> setMode(GameMode.TIME)
                    diffButtons[0].contains(x, y) -> setDifficulty(Difficulty.EASY)
                    diffButtons[1].contains(x, y) -> setDifficulty(Difficulty.NORMAL)
                    diffButtons[2].contains(x, y) -> setDifficulty(Difficulty.HARD)
                    themeButtons[0].contains(x, y) -> setTheme(MapTheme.GARDEN)
                    themeButtons[1].contains(x, y) -> setTheme(MapTheme.DESERT)
                    themeButtons[2].contains(x, y) -> setTheme(MapTheme.ICE)
                    themeButtons[3].contains(x, y) -> setTheme(MapTheme.NEON)
                    leaderboardButton.contains(x, y) -> { play(sndClick); menuTab = MenuTab.LEADERBOARD; invalidate() }
                    achievementsButton.contains(x, y) -> { play(sndClick); menuTab = MenuTab.ACHIEVEMENTS; invalidate() }
                    startButton.contains(x, y) -> { play(sndClick); startGame() }
                }
            }
            MenuTab.LEADERBOARD, MenuTab.ACHIEVEMENTS -> {
                if (backButton.contains(x, y)) { play(sndClick); menuTab = MenuTab.HOME; invalidate() }
            }
        }
    }

    private fun setDifficulty(d: Difficulty) {
        difficulty = d
        prefs.edit().putString("difficulty", d.name).apply()
        play(sndClick); invalidate()
    }

    private fun setMode(m: GameMode) {
        gameMode = m
        prefs.edit().putString("gameMode", m.name).apply()
        play(sndClick); invalidate()
    }

    private fun setTheme(t: MapTheme) {
        mapTheme = t
        prefs.edit().putString("mapTheme", t.name).apply()
        play(sndClick); invalidate()
    }

    private fun cellLeft(x: Int) = boardLeft + x * cell
    private fun cellTop(y: Int) = boardTop + y * cell
    private fun cellLeftF(x: Float) = boardLeft + x * cell
    private fun cellTopF(y: Float) = boardTop + y * cell

    private fun drawButton(canvas: Canvas, r: RectF, label: String, paint: Paint) {
        canvas.drawRoundRect(r, cell * 0.3f, cell * 0.3f, paint)
        canvas.drawText(label, r.centerX(), r.centerY() + buttonTextPaint.textSize * 0.35f, buttonTextPaint)
    }

    private fun drawTinyButton(canvas: Canvas, r: RectF, label: String, paint: Paint) {
        canvas.drawRoundRect(r, cell * 0.2f, cell * 0.2f, paint)
        canvas.drawText(label, r.centerX(), r.centerY() + tinyButtonTextPaint.textSize * 0.35f, tinyButtonTextPaint)
    }

    private fun drawCornerIcon(canvas: Canvas, r: RectF, label: String) {
        canvas.drawRoundRect(r, cell * 0.25f, cell * 0.25f, buttonPaint2)
        canvas.drawText(label, r.centerX(), r.centerY() + cornerIconPaint.textSize * 0.35f, cornerIconPaint)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        val rIdx = rankIndex(totalExp)
        val rName = ranks[rIdx].second
        boardPaint.color = Color.parseColor(mapTheme.board)
        boardPaintAlt.color = Color.parseColor(mapTheme.boardAlt)
        progressFg.color = Color.parseColor(mapTheme.accent)
        buttonPaintSel.color = Color.parseColor(mapTheme.accent)

        if (state == State.PLAYING) {
            val scoreText = if (combo > 1) "Score: $score  x$combo" else "Score: $score"
            canvas.drawText(scoreText, boardLeft, hudY, hudPaint)
            if (gameMode == GameMode.TIME) {
                val remaining = ((timeAttackSeconds*1000L - (System.currentTimeMillis()-modeStartTime)).coerceAtLeast(0)/1000).toInt()
                canvas.drawText("Time: ${remaining}s", boardLeft + boardSize, hudY, hudRightPaint)
            } else {
                canvas.drawText("Best: $best", boardLeft + boardSize, hudY, hudRightPaint)
            }
            canvas.drawText(rName.uppercase(), boardLeft + boardSize / 2f, hudY, hudCenterPaint)
        }

        rect.set(boardLeft, boardTop, boardLeft + boardSize, boardTop + boardSize)
        canvas.drawRoundRect(rect, 24f, 24f, boardPaint)
        for (gy in 0 until gridSize) {
            for (gx in 0 until gridSize) {
                if ((gx + gy) % 2 == 0) {
                    canvas.drawRect(cellLeft(gx), cellTop(gy), cellLeft(gx) + cell, cellTop(gy) + cell, boardPaintAlt)
                }
            }
        }

        if (state == State.PLAYING || state == State.OVER) drawPlayfield(canvas)

        if (state == State.PLAYING) {
            val pauseLabel = if (paused) "\u25B6" else "\u23F8"
            drawCornerIcon(canvas, pauseButton, pauseLabel)
            if (paused) {
                rect.set(boardLeft, boardTop, boardLeft + boardSize, boardTop + boardSize)
                canvas.drawRoundRect(rect, 24f, 24f, dimPaint)
                val cx = boardLeft + boardSize/2f; val cy = boardTop + boardSize/2f
                canvas.drawText("PAUSED", cx, cy, overTitlePaint)
                canvas.drawText("Tap the icon to resume", cx, cy + cell*1.1f, subPaint)
            }
        }

        if (state == State.MENU) {
            when (menuTab) {
                MenuTab.HOME -> drawHomeMenu(canvas, rName)
                MenuTab.LEADERBOARD -> drawLeaderboard(canvas)
                MenuTab.ACHIEVEMENTS -> drawAchievements(canvas)
            }
        }

        if (state == State.OVER) {
            rect.set(boardLeft, boardTop, boardLeft + boardSize, boardTop + boardSize)
            canvas.drawRoundRect(rect, 24f, 24f, dimPaint)
            val cx = boardLeft + boardSize/2f; val cy = boardTop + boardSize/2f
            canvas.drawText(if (timeUp) "TIME'S UP!" else "GAME OVER", cx, cy - cell*1.6f, overTitlePaint)
            canvas.drawText("Score: $score   +$expGainedThisRun EXP", cx, cy - cell*0.4f, subPaint)
            if (rankedUpThisRun) canvas.drawText("RANK UP! Now: ${rName.uppercase()}", cx, cy + cell*0.4f, rankPaint)
            drawButton(canvas, retryButton, "RETRY", buttonPaint)
            drawButton(canvas, menuButton, "MENU", buttonPaint2)
        }

        if (achBannerTicks > 0 && achBannerText != null && state != State.MENU) {
            val cx = boardLeft + boardSize/2f
            val bw = boardSize * 0.72f
            val by = boardTop + cell*0.3f
            val bh = cell * 0.9f
            rect.set(cx - bw/2f, by, cx + bw/2f, by + bh)
            canvas.drawRoundRect(rect, bh/2f, bh/2f, achBannerBg)
            canvas.drawText("\uD83C\uDFC6 $achBannerText", cx, by + bh*0.68f, achBannerPaint)
        }
    }

    private fun drawPlayfield(canvas: Canvas) {
        val now = System.currentTimeMillis()
        val f = if (state == State.PLAYING && !paused) {
            ((now - lastStepTime).toFloat() / currentDelay()).coerceIn(0f, 1f)
        } else 1f

        for (o in obstacles) canvas.drawBitmap(scaled.getValue("rock"), cellLeft(o.x), cellTop(o.y), null)

        val fx = cellLeft(food.x); val fy = cellTop(food.y)
        val foodBmp = when (foodType) {
            Food.APPLE -> scaled.getValue("apple"); Food.BANANA -> scaled.getValue("banana"); Food.TOXIC -> scaled.getValue("toxic")
        }
        canvas.drawBitmap(foodBmp, fx, fy, null)

        val sp = special
        if (sp != null) {
            val blinking = sp.ticksLeft < 15 && (sp.ticksLeft / 3) % 2 == 0
            if (!blinking) {
                val key = when (sp.kind) {
                    SpecialKind.GOLDEN -> "golden"; SpecialKind.SHIELD -> "shield"
                    SpecialKind.FREEZE -> "freeze"; SpecialKind.MAGNET -> "magnet"
                }
                canvas.drawBitmap(scaled.getValue(key), cellLeft(sp.x), cellTop(sp.y), null)
            }
        }

        for (e in enemies) {
            val ex = cellLeft(e.x); val ey = cellTop(e.y)
            if (freezeTicks > 0) canvas.drawCircle(ex+cell/2f, ey+cell/2f, cell*0.46f, frozenPaint)
            canvas.drawBitmap(scaled.getValue("enemy"), ex, ey, null)
        }

        val n = snake.size
        for (i in n - 1 downTo 1) {
            val currC = snake[i]
            val prevC = if (i < prevSnake.size) prevSnake[i] else currC
            val rx = prevC.x + (currC.x - prevC.x) * f
            val ry = prevC.y + (currC.y - prevC.y) * f
            canvas.drawBitmap(scaled.getValue("body"), cellLeftF(rx), cellTopF(ry), null)
        }

        if (snake.isNotEmpty()) {
            val currH = snake[0]
            val prevH = if (prevSnake.isNotEmpty()) prevSnake[0] else currH
            val rx = prevH.x + (currH.x - prevH.x) * f
            val ry = prevH.y + (currH.y - prevH.y) * f
            val cx = cellLeftF(rx) + cell/2f
            val cy = cellTopF(ry) + cell/2f

            if (shielded) canvas.drawCircle(cx, cy, cell*0.62f, shieldRingPaint)

            val angle = when { dx == 1 -> 0f; dx == -1 -> 180f; dy == 1 -> 90f; else -> 270f }
            val pulse = 1f + 0.18f * (eatPulseTicks / 6f)
            val headBmp = scaled.getValue("head")
            canvas.save()
            canvas.translate(cx, cy); canvas.rotate(angle); canvas.scale(pulse, pulse)
            canvas.drawBitmap(headBmp, -cell/2f, -cell/2f, null)
            canvas.restore()
        }

        if (flashTicks > 0) {
            rect.set(boardLeft, boardTop, boardLeft + boardSize, boardTop + boardSize)
            flashBorderPaint.color = flashColor
            flashBorderPaint.alpha = (flashTicks * 35).coerceIn(0, 255)
            canvas.drawRoundRect(rect, 24f, 24f, flashBorderPaint)
        }
    }

    private fun drawHomeMenu(canvas: Canvas, rName: String) {
        val cx = boardLeft + boardSize/2f
        val muteLabel = if (soundOn) "\uD83D\uDD0A" else "\uD83D\uDD07"
        drawCornerIcon(canvas, muteButton, muteLabel)

        canvas.drawText("HASSAN'S", cx, boardTop + boardSize*0.045f, subtitlePaint)
        canvas.drawText("SNAKE", cx, boardTop + boardSize*0.045f + subtitlePaint.textSize + titlePaint.textSize*0.85f, titlePaint)

        canvas.drawText("Rank: ${rName.uppercase()}", cx, boardTop + boardSize*0.20f, rankPaint)
        val barW = boardSize * 0.56f
        val barH = cell * 0.28f
        val barL = cx - barW/2f
        val barT = boardTop + boardSize*0.225f
        rect.set(barL, barT, barL + barW, barT + barH)
        canvas.drawRoundRect(rect, barH/2f, barH/2f, progressBg)
        rect.set(barL, barT, barL + barW*rankProgress(totalExp), barT + barH)
        canvas.drawRoundRect(rect, barH/2f, barH/2f, progressFg)
        canvas.drawText("Best: $best", cx, boardTop + boardSize*0.285f, subPaint)

        GameMode.values().forEachIndexed { i, m ->
            drawTinyButton(canvas, modeButtons[i], m.label, if (gameMode == m) buttonPaintSel else buttonPaint2)
        }
        Difficulty.values().forEachIndexed { i, d ->
            drawTinyButton(canvas, diffButtons[i], d.label, if (difficulty == d) buttonPaintSel else buttonPaint2)
        }
        MapTheme.values().forEachIndexed { i, t ->
            drawTinyButton(canvas, themeButtons[i], t.label, if (mapTheme == t) buttonPaintSel else buttonPaint2)
        }

        drawTinyButton(canvas, leaderboardButton, "TOP SCORES", buttonPaint2)
        drawTinyButton(canvas, achievementsButton, "ACHIEVEMENTS", buttonPaint2)

        drawButton(canvas, startButton, "START", buttonPaint)
    }

    private fun drawLeaderboard(canvas: Canvas) {
        val cx = boardLeft + boardSize/2f
        canvas.drawText("TOP SCORES", cx, boardTop + boardSize*0.14f, titlePaint)
        val scores = loadTopScores()
        val listTop = boardTop + boardSize*0.26f
        val listBottom = boardTop + boardSize*0.78f
        val rowH = (listBottom - listTop) / 5f
        val textX = boardLeft + boardSize*0.14f
        if (scores.isEmpty()) {
            canvas.drawText("No scores yet \u2014 go play!", cx, listTop + rowH, subPaint)
        } else {
            for (i in 0 until 5) {
                val y = listTop + rowH*(i + 0.65f)
                val label = if (i < scores.size) "${i+1}.  ${scores[i]}" else "${i+1}.  \u2014"
                canvas.drawText(label, textX, y, if (i < scores.size) listPaintUnlocked else listPaintLocked)
            }
        }
        drawButton(canvas, backButton, "BACK", buttonPaint2)
    }

    private fun drawAchievements(canvas: Canvas) {
        val cx = boardLeft + boardSize/2f
        canvas.drawText("ACHIEVEMENTS", cx, boardTop + boardSize*0.12f, titlePaint)
        val listTop = boardTop + boardSize*0.22f
        val listBottom = boardTop + boardSize*0.80f
        val rowH = (listBottom - listTop) / achievementDefs.size
        val textX = boardLeft + boardSize*0.10f
        achievementDefs.forEachIndexed { i, a ->
            val y = listTop + rowH*(i + 0.68f)
            val unlocked = unlockedAch.contains(a.id)
            val prefix = if (unlocked) "\u2713  " else "\u00B7  "
            canvas.drawText(prefix + a.title, textX, y, if (unlocked) listPaintUnlocked else listPaintLocked)
        }
        drawButton(canvas, backButton, "BACK", buttonPaint2)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        handler.removeCallbacks(tick)
        handler.removeCallbacks(renderTick)
        soundPool.release()
    }
}
