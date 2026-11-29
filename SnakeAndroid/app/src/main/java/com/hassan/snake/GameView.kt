package com.hassan.snake

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.random.Random

class GameView(context: Context) : View(context) {

    private data class Cell(val x: Int, val y: Int)
    private enum class Food { APPLE, BANANA }
    private enum class State { READY, PLAYING, OVER }

    private val gridSize = 20
    private val tickMs = 120L

    private val prefs = context.getSharedPreferences("snake", Context.MODE_PRIVATE)
    private var best = prefs.getInt("best", 0)

    private var snake = mutableListOf<Cell>()
    private var dx = 1
    private var dy = 0
    private var pendingDx = 1
    private var pendingDy = 0
    private var food = Cell(0, 0)
    private var foodType = Food.APPLE
    private var score = 0
    private var state = State.READY

    // Layout (set in onSizeChanged)
    private var boardLeft = 0f
    private var boardTop = 0f
    private var boardSize = 0f
    private var cell = 0f
    private var hudY = 0f

    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            if (state == State.PLAYING) {
                step()
                invalidate()
                if (state == State.PLAYING) handler.postDelayed(this, tickMs)
            }
        }
    }

    private val bgPaint = Paint().apply { color = Color.parseColor("#0D1117") }
    private val boardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#161B22") }
    private val snakePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#2EA043") }
    private val headPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#3FB950") }
    private val eyePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0D1117") }
    private val applePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E5484D") }
    private val leafPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#3FB950") }
    private val bananaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F5D547")
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val dimPaint = Paint().apply { color = Color.argb(190, 13, 17, 23) }
    private val hudPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; isFakeBoldText = true; textAlign = Paint.Align.LEFT
    }
    private val hudRightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; isFakeBoldText = true; textAlign = Paint.Align.RIGHT
    }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; isFakeBoldText = true; textAlign = Paint.Align.CENTER
    }
    private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#C9D1D9"); textAlign = Paint.Align.CENTER
    }
    private val rect = RectF()

    private var downX = 0f
    private var downY = 0f

    init {
        isFocusable = true
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val hudH = h * 0.14f
        boardSize = minOf(w * 0.92f, (h - hudH) * 0.95f)
        boardLeft = (w - boardSize) / 2f
        boardTop = hudH + (h - hudH - boardSize) / 2f
        cell = boardSize / gridSize
        hudY = hudH * 0.7f

        hudPaint.textSize = hudH * 0.38f
        hudRightPaint.textSize = hudH * 0.38f
        titlePaint.textSize = cell * 1.4f
        subPaint.textSize = cell * 0.7f
        bananaPaint.strokeWidth = cell * 0.22f
    }

    private fun spawnFood() {
        var c: Cell
        do {
            c = Cell(Random.nextInt(gridSize), Random.nextInt(gridSize))
        } while (snake.contains(c))
        food = c
        foodType = if (Random.nextFloat() < 0.6f) Food.APPLE else Food.BANANA
    }

    private fun startGame() {
        snake = mutableListOf(Cell(10, 10), Cell(9, 10), Cell(8, 10))
        dx = 1; dy = 0
        pendingDx = 1; pendingDy = 0
        score = 0
        spawnFood()
        state = State.PLAYING
        handler.removeCallbacks(tick)
        handler.postDelayed(tick, tickMs)
        invalidate()
    }

    private fun gameOver() {
        state = State.OVER
        handler.removeCallbacks(tick)
        if (score > best) {
            best = score
            prefs.edit().putInt("best", best).apply()
        }
    }

    private fun step() {
        dx = pendingDx
        dy = pendingDy
        val head = snake.first()
        val next = Cell(head.x + dx, head.y + dy)

        if (next.x !in 0 until gridSize || next.y !in 0 until gridSize || snake.contains(next)) {
            gameOver()
            return
        }

        snake.add(0, next)
        if (next == food) {
            score += if (foodType == Food.APPLE) 10 else 15
            spawnFood()
        } else {
            snake.removeAt(snake.lastIndex)
        }
    }

    private fun setDir(ndx: Int, ndy: Int) {
        // Ignore direct reversal into your own body
        if (ndx == -dx && ndy == -dy) return
        pendingDx = ndx
        pendingDy = ndy
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
            }
            MotionEvent.ACTION_UP -> {
                if (state != State.PLAYING) {
                    startGame()
                    return true
                }
                val ddx = event.x - downX
                val ddy = event.y - downY
                if (maxOf(abs(ddx), abs(ddy)) < 30f) return true
                if (abs(ddx) > abs(ddy)) setDir(if (ddx > 0) 1 else -1, 0)
                else setDir(0, if (ddy > 0) 1 else -1)
            }
        }
        return true
    }

    private fun cellLeft(x: Int) = boardLeft + x * cell
    private fun cellTop(y: Int) = boardTop + y * cell

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        // HUD
        canvas.drawText("Score: $score", boardLeft, hudY, hudPaint)
        canvas.drawText("Best: $best", boardLeft + boardSize, hudY, hudRightPaint)

        // Board
        rect.set(boardLeft, boardTop, boardLeft + boardSize, boardTop + boardSize)
        canvas.drawRoundRect(rect, 24f, 24f, boardPaint)

        // Food
        val fx = cellLeft(food.x) + cell / 2f
        val fy = cellTop(food.y) + cell / 2f
        if (foodType == Food.APPLE) {
            canvas.drawCircle(fx, fy + cell * 0.05f, cell * 0.36f, applePaint)
            rect.set(fx, fy - cell * 0.45f, fx + cell * 0.28f, fy - cell * 0.22f)
            canvas.drawOval(rect, leafPaint)
        } else {
            rect.set(fx - cell * 0.38f, fy - cell * 0.42f, fx + cell * 0.38f, fy + cell * 0.82f)
            canvas.drawArc(rect, 200f, 140f, false, bananaPaint)
        }

        // Snake body and head
        snake.forEachIndexed { i, c ->
            val pad = cell * 0.08f
            rect.set(cellLeft(c.x) + pad, cellTop(c.y) + pad,
                cellLeft(c.x) + cell - pad, cellTop(c.y) + cell - pad)
            canvas.drawRoundRect(rect, cell * 0.3f, cell * 0.3f, if (i == 0) headPaint else snakePaint)
        }

        // Eyes on head, facing the direction of travel
        if (snake.isNotEmpty()) {
            val h = snake.first()
            val cx = cellLeft(h.x) + cell / 2f
            val cy = cellTop(h.y) + cell / 2f
            val forwardX = cx + dx * cell * 0.15f
            val forwardY = cy + dy * cell * 0.15f
            val sideX = -dy * cell * 0.2f
            val sideY = dx * cell * 0.2f
            val r = cell * 0.08f
            canvas.drawCircle(forwardX + sideX, forwardY + sideY, r, eyePaint)
            canvas.drawCircle(forwardX - sideX, forwardY - sideY, r, eyePaint)
        }

        // Overlays
        if (state != State.PLAYING) {
            canvas.drawRoundRect(rect.apply { set(boardLeft, boardTop, boardLeft + boardSize, boardTop + boardSize) },
                24f, 24f, dimPaint)
            val cx = boardLeft + boardSize / 2f
            val cy = boardTop + boardSize / 2f
            if (state == State.READY) {
                canvas.drawText("SNAKE", cx, cy - cell, titlePaint)
                canvas.drawText("Swipe to move", cx, cy + cell * 0.3f, subPaint)
                canvas.drawText("Apple +10   Banana +15", cx, cy + cell * 1.1f, subPaint)
                canvas.drawText("Tap to start", cx, cy + cell * 2.0f, subPaint)
            } else {
                canvas.drawText("Game Over", cx, cy - cell * 0.5f, titlePaint)
                canvas.drawText("Score: $score", cx, cy + cell * 0.5f, subPaint)
                canvas.drawText("Tap to play again", cx, cy + cell * 1.6f, subPaint)
            }
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        handler.removeCallbacks(tick)
    }
}
