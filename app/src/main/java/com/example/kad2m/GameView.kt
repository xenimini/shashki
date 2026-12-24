package com.example.kad2m

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import kotlin.math.sqrt
import kotlin.random.Random

class GameView(context: Context) : SurfaceView(context), SurfaceHolder.Callback {

    private val prefs = context.getSharedPreferences("shashki_prefs", Context.MODE_PRIVATE)
    private var highScore = prefs.getInt("high_score", 0)

    private var gameThread: GameThread? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        textAlign = Paint.Align.CENTER
        style = Paint.Style.STROKE
        strokeWidth = 6f
        isFakeBoldText = true
    }

    private var screenW = 0f
    private var screenH = 0f
    private val lanes = 4
    private var laneWidth = 0f

    private lateinit var player: Car
    private val bots = mutableListOf<Car>()
    private val bonuses = mutableListOf<Bonus>()

    private lateinit var playerBitmap: Bitmap
    private val botBitmaps = mutableListOf<Bitmap>()
    private lateinit var menuBg: Bitmap
    private lateinit var roadBitmap: Bitmap

    private var score = 0
    private var combo = 0
    private var gameState = GameState.MENU
    private var roadOffset = 0f
    private var baseSpeed = 280f
    private var spawnTimer = 0f
    private var spawnInterval = 1.4f
    private var difficulty = 1f

    private var lastTime = System.nanoTime()

    // Новое управление
    private var isTouching = false
    private var touchX = 0f
    private var touchY = 0f
    private val moveSpeed = 480f

    init {
        holder.addCallback(this)
        isFocusable = true
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        screenW = width.toFloat()
        screenH = height.toFloat()
        laneWidth = screenW / lanes

        val carW = (laneWidth * 0.55f).toInt()
        playerBitmap = Car.loadBitmap(context, R.drawable.car_player, carW)
        botBitmaps.add(Car.loadBitmap(context, R.drawable.car_bot1, carW))
        botBitmaps.add(Car.loadBitmap(context, R.drawable.car_bot2, carW))
        botBitmaps.add(Car.loadBitmap(context, R.drawable.car_bot3, carW))
        botBitmaps.add(Car.loadBitmap(context, R.drawable.car_bot4, carW))

        menuBg = Car.loadBitmap(context, R.drawable.menu_bg, screenW.toInt())
        roadBitmap = Car.loadBitmap(context, R.drawable.road, screenW.toInt())

        initPlayer()
        gameThread = GameThread(holder, this)
        gameThread?.running = true
        gameThread?.start()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        var retry = true
        gameThread?.running = false
        while (retry) {
            try {
                gameThread?.join()
                retry = false
            } catch (e: InterruptedException) {}
        }
    }

    fun resume() {
        if (gameThread == null || !gameThread!!.isAlive) {
            gameThread = GameThread(holder, this)
            gameThread?.running = true
            gameThread?.start()
        }
    }

    fun pause() {
        gameThread?.running = false
        try { gameThread?.join() } catch (e: InterruptedException) {}
        gameThread = null
    }

    private fun initPlayer() {
        val carW = laneWidth * 0.55f
        val carH = carW * 1.7f
        val startX = screenW / 2f - carW / 2f
        player = Car(1, startX, screenH - carH - 100f, 0f, carW, carH, playerBitmap, true)
    }

    private fun resetGame() {
        bots.clear()
        bonuses.clear()
        score = 0
        combo = 0
        baseSpeed = 280f
        spawnInterval = 1.4f
        difficulty = 1f
        roadOffset = 0f
        spawnTimer = 0f
        isTouching = false
        initPlayer()
        gameState = GameState.PLAYING
    }

    fun update() {
        val now = System.nanoTime()
        val dt = ((now - lastTime) / 1_000_000_000f).coerceAtMost(0.05f)
        lastTime = now

        if (gameState != GameState.PLAYING) return

        roadOffset += baseSpeed * dt * 0.35f
        if (::roadBitmap.isInitialized && roadOffset > roadBitmap.height) {
            roadOffset -= roadBitmap.height
        }

        // Свободное управление
        if (isTouching) {
            val centerX = player.x + player.width / 2f
            val centerY = player.y + player.height / 2f
            val dx = touchX - centerX
            val dy = touchY - centerY
            val dist = sqrt(dx * dx + dy * dy)
            if (dist > 15f) {
                player.x += (dx / dist) * moveSpeed * dt
                player.y += (dy / dist) * moveSpeed * dt
            }
        }

        // Ограничение по экрану
        player.x = player.x.coerceIn(10f, screenW - player.width - 10f)
        player.y = player.y.coerceIn(screenH * 0.3f, screenH - player.height - 30f)

        val iterator = bots.iterator()
        while (iterator.hasNext()) {
            val bot = iterator.next()
            bot.update(dt)
            if (bot.y > screenH + bot.height) {
                iterator.remove()
                combo++
                score += 1 * (1 + combo / 5)
            }
        }

        preventBotOverlaps()

        val bIt = bonuses.iterator()
        while (bIt.hasNext()) {
            val b = bIt.next()
            b.y += baseSpeed * dt * 0.6f
            if (b.y > screenH) bIt.remove()
            else if (RectF.intersects(player.getHitRect(), RectF(b.x, b.y, b.x + 40f, b.y + 40f))) {
                score += 5
                combo += 2
                bIt.remove()
            }
        }

        spawnTimer += dt
        if (spawnTimer >= spawnInterval) {
            spawnTimer = 0f
            trySpawnBot()
            if (Random.nextFloat() < 0.25f) spawnBonus()
        }

        difficulty += dt * 0.04f
        baseSpeed = 280f + difficulty * 40f
        spawnInterval = (1.4f - difficulty * 0.08f).coerceAtLeast(0.45f)

        for (bot in bots) {
            if (RectF.intersects(player.getHitRect(), bot.getHitRect())) {
                gameOver()
                return
            }
        }
    }

    private fun preventBotOverlaps() {
        for (i in bots.indices) {
            for (j in i + 1 until bots.size) {
                val a = bots[i]
                val b = bots[j]
                if (a.lane == b.lane && RectF.intersects(a.getHitRect(), b.getHitRect())) {
                    if (a.y < b.y) {
                        if (a.speed > b.speed) a.speed = b.speed * 0.95f
                    } else {
                        if (b.speed > a.speed) b.speed = a.speed * 0.95f
                    }
                }
            }
        }
    }

    private fun trySpawnBot() {
        val possibleLanes = (0 until lanes).toMutableList()
        possibleLanes.shuffle()
        for (lane in possibleLanes) {
            if (isLaneFree(lane, 250f)) {
                spawnBotInLane(lane)
                return
            }
        }
    }

    private fun isLaneFree(lane: Int, minDistance: Float): Boolean {
        for (bot in bots) {
            if (bot.lane == lane && bot.y < minDistance) return false
        }
        return true
    }

    private fun spawnBotInLane(lane: Int) {
        val carW = laneWidth * 0.55f
        val carH = carW * 1.7f
        val x = lane * laneWidth + (laneWidth - carW) / 2f
        val speed = baseSpeed * (0.88f + Random.nextFloat() * 0.24f)
        val bitmap = botBitmaps.random()
        bots.add(Car(lane, x, -carH - 30f, speed, carW, carH, bitmap))
    }

    private fun spawnBonus() {
        val lane = Random.nextInt(lanes)
        val x = lane * laneWidth + laneWidth / 2f - 20f
        bonuses.add(Bonus(x, -50f))
    }

    private fun gameOver() {
        gameState = GameState.GAME_OVER
        isTouching = false
        if (score > highScore) {
            highScore = score
            prefs.edit().putInt("high_score", highScore).apply()
        }
        combo = 0
    }

    private fun drawOutlinedText(canvas: Canvas, text: String, x: Float, y: Float, textSize: Float) {
        textPaint.textSize = textSize
        strokePaint.textSize = textSize
        canvas.drawText(text, x, y, strokePaint)
        canvas.drawText(text, x, y, textPaint)
    }

    fun drawGame(canvas: Canvas) {
        when (gameState) {
            GameState.MENU -> drawMenu(canvas)
            GameState.PLAYING -> {
                drawRoad(canvas)
                drawPlaying(canvas)
            }
            GameState.GAME_OVER -> {
                drawRoad(canvas)
                drawGameOver(canvas)
            }
        }
    }

    private fun drawRoad(canvas: Canvas) {
        if (!::roadBitmap.isInitialized) return
        val roadH = roadBitmap.height.toFloat()
        var y = -roadOffset
        while (y < screenH) {
            canvas.drawBitmap(roadBitmap, null, RectF(0f, y, screenW, y + roadH), paint)
            y += roadH
        }
    }

    private fun drawPlaying(canvas: Canvas) {
        paint.color = Color.YELLOW
        for (b in bonuses) {
            canvas.drawCircle(b.x + 20f, b.y + 20f, 18f, paint)
        }

        for (bot in bots) bot.draw(canvas, paint)
        player.draw(canvas, paint)

        paint.color = Color.WHITE
        paint.textSize = 48f
        paint.textAlign = Paint.Align.LEFT
        canvas.drawText("Очки: $score", 40f, 80f, paint)
        paint.textSize = 32f
        canvas.drawText("Комбо: x${1 + combo / 5}", 40f, 130f, paint)
    }

    private fun drawMenu(canvas: Canvas) {
        if (::menuBg.isInitialized) {
            canvas.drawBitmap(menuBg, null, RectF(0f, 0f, screenW, screenH), paint)
        } else {
            canvas.drawColor(Color.parseColor("#1A1A1A"))
        }

        drawOutlinedText(canvas, "KAD2M GAMES", screenW / 2f, screenH * 0.28f, 36f)
        drawOutlinedText(canvas, "шашки на пятнашке", screenW / 2f, screenH * 0.4f, 58f)

        val btn = RectF(screenW * 0.25f, screenH * 0.55f, screenW * 0.75f, screenH * 0.65f)
        paint.color = Color.parseColor("#4CAF50")
        canvas.drawRoundRect(btn, 20f, 20f, paint)
        drawOutlinedText(canvas, "Играть", screenW / 2f, screenH * 0.615f, 42f)
    }

    private fun drawGameOver(canvas: Canvas) {
        paint.color = Color.argb(180, 0, 0, 0)
        canvas.drawRect(0f, 0f, screenW, screenH, paint)

        drawOutlinedText(canvas, "Игра окончена", screenW / 2f, screenH * 0.32f, 56f)
        drawOutlinedText(canvas, "Очки: $score", screenW / 2f, screenH * 0.42f, 42f)
        drawOutlinedText(canvas, "Рекорд: $highScore", screenW / 2f, screenH * 0.49f, 42f)

        val btn = RectF(screenW * 0.25f, screenH * 0.6f, screenW * 0.75f, screenH * 0.7f)
        paint.color = Color.parseColor("#FF9800")
        canvas.drawRoundRect(btn, 20f, 20f, paint)
        drawOutlinedText(canvas, "Заново", screenW / 2f, screenH * 0.665f, 40f)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                if (gameState == GameState.PLAYING) {
                    isTouching = true
                    touchX = event.x
                    touchY = event.y
                } else {
                    val x = event.x
                    val y = event.y
                    when (gameState) {
                        GameState.MENU -> {
                            if (y > screenH * 0.55f && y < screenH * 0.65f && x > screenW * 0.25f && x < screenW * 0.75f) resetGame()
                        }
                        GameState.GAME_OVER -> {
                            if (y > screenH * 0.6f && y < screenH * 0.7f && x > screenW * 0.25f && x < screenW * 0.75f) resetGame()
                        }
                        else -> {}
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isTouching = false
            }
        }
        return true
    }

    private data class Bonus(var x: Float, var y: Float)
    private enum class GameState { MENU, PLAYING, GAME_OVER }
}
