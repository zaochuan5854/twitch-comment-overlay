package io.github.zaochuan5854.twitchoverlay.overlay.render.gl

import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.opengl.GLUtils
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import io.github.zaochuan5854.twitchoverlay.overlay.render.CommentRenderer
import io.github.zaochuan5854.twitchoverlay.overlay.render.FrameSnapshot
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * OpenGL ES 3 + SurfaceView による [CommentRenderer] の実装。docs/DESIGN.md 7 章「描画方式」の A。
 *
 * 生成と [view] の参照はメインスレッド。それ以外のメソッドはすべてエンジンスレッドから呼ばれる。
 * EGL コンテキストの作成、Surface の受け取り、EGL window surface の生成・破棄はすべて
 * エンジンスレッドで行う。メインスレッドから来る [SurfaceHolder.Callback] とは [lock] で
 * 保護した受け渡し用フィールドだけでやり取りする。
 */
class GlCommentRenderer(context: Context) : CommentRenderer {
    private val appContext = context.applicationContext
    private val debuggable = (appContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    private val lock = Any()

    // --- メインスレッド (SurfaceHolder.Callback) とエンジンスレッドで共有する状態 ---
    /** Surface の状態が変わるたびに増える。エンジンスレッドはこれを見て反映する。 */
    private var surfaceGeneration: Long = 0L
    private var pendingSurface: Surface? = null
    private var pendingWidth: Int = 0
    private var pendingHeight: Int = 0
    private var engineHandler: Handler? = null
    /** release() の処理中。新しい Surface の通知は無視する。 */
    private var releasing: Boolean = false
    /** release() が完了した。 */
    private var released: Boolean = false
    /** surfaceDestroyed の完了待ち。release が先に片付けた場合も起こす。 */
    private var destroyWaiter: CountDownLatch? = null

    // --- エンジンスレッドだけが触る状態 ---
    private var engineThreadRecorded = false
    private var appliedGeneration: Long = 0L

    private var eglAttempted = false
    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglConfig: EGLConfig? = null
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglWindowSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var windowSurface: Surface? = null
    private var viewportWidth: Int = 0
    private var viewportHeight: Int = 0
    private var contextCurrent: Boolean = false
    private var surfacelessSupported: Boolean = false

    private var glResourcesCreated: Boolean = false
    private var glResourcesFailed: Boolean = false
    private var programId: Int = 0
    private var vboId: Int = 0
    private var vaoId: Int = 0
    private var rectLocation: Int = -1
    private var textureLocation: Int = -1

    private var requestedFps: Int? = null

    // スロット番号で直接引くテクスチャ表 (毎フレームの boxing や割り当てを避ける)。
    private var textureIds = IntArray(0)
    private var textureWidths = IntArray(0)
    private var textureHeights = IntArray(0)
    private var pendingBitmaps: Array<Bitmap?> = arrayOfNulls(0)
    private var pendingBitmapCount = 0

    // コンテキストが current でない間に削除を頼まれたテクスチャ。
    private var pendingDeleteIds = IntArray(0)
    private var pendingDeleteCount = 0

    private val scratchId = IntArray(1)

    private val surfaceCallback = object : SurfaceHolder.Callback {
        override fun surfaceCreated(holder: SurfaceHolder) {
            val surface = holder.surface
            val frame = holder.surfaceFrame
            synchronized(lock) {
                if (releasing || released) return
                pendingSurface = surface
                if (frame.width() > 0 && frame.height() > 0) {
                    pendingWidth = frame.width()
                    pendingHeight = frame.height()
                }
                surfaceGeneration++
            }
        }

        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            val surface = holder.surface
            synchronized(lock) {
                if (releasing || released) return
                pendingSurface = surface
                pendingWidth = width
                pendingHeight = height
                surfaceGeneration++
            }
        }

        override fun surfaceDestroyed(holder: SurfaceHolder) {
            val latch: CountDownLatch?
            val handler: Handler?
            var generation = 0L
            synchronized(lock) {
                pendingSurface = null
                pendingWidth = 0
                pendingHeight = 0
                surfaceGeneration++
                generation = surfaceGeneration
                if (released) {
                    latch = null
                    handler = null
                } else {
                    handler = engineHandler
                    if (handler == null) {
                        // エンジンスレッドがまだ分からないので待たない。
                        latch = null
                    } else {
                        val l = CountDownLatch(1)
                        destroyWaiter = l
                        latch = l
                    }
                }
            }

            if (latch != null && handler != null) {
                val runnable = Runnable {
                    try {
                        val shouldDestroy: Boolean
                        synchronized(lock) {
                            shouldDestroy = !released && appliedGeneration <= generation
                        }
                        if (shouldDestroy) {
                            destroyWindowSurfaceOnEngine()
                        }
                        synchronized(lock) {
                            if (generation > appliedGeneration) appliedGeneration = generation
                            if (destroyWaiter === latch) destroyWaiter = null
                        }
                    } finally {
                        latch.countDown()
                    }
                }
                val posted = handler.post(runnable)
                if (!posted) {
                    synchronized(lock) {
                        if (destroyWaiter === latch) destroyWaiter = null
                    }
                    latch.countDown()
                } else {
                    try {
                        if (!latch.await(DESTROY_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                            Log.w(TAG, "Timed out waiting for engine thread to destroy EGL surface")
                        }
                    } catch (e: InterruptedException) {
                        Thread.currentThread().interrupt()
                    } finally {
                        synchronized(lock) {
                            if (destroyWaiter === latch) destroyWaiter = null
                        }
                    }
                }
            }
        }
    }

    override val view: SurfaceView = SurfaceView(appContext).apply {
        setZOrderOnTop(true)
        holder.setFormat(PixelFormat.TRANSLUCENT)
        holder.addCallback(surfaceCallback)
    }

    override fun addComment(slot: Int, bitmap: Bitmap) {
        prepare()
        if (slot < 0) {
            bitmap.recycle()
            return
        }
        ensureSlotCapacity(slot)

        val oldPending = pendingBitmaps[slot]
        if (oldPending != null) {
            oldPending.recycle()
            pendingBitmaps[slot] = null
            pendingBitmapCount--
        }
        val oldTexture = textureIds[slot]
        if (oldTexture != 0) {
            deleteTexture(oldTexture)
            textureIds[slot] = 0
            textureWidths[slot] = 0
            textureHeights[slot] = 0
        }

        if (contextCurrent && glResourcesCreated) {
            uploadTexture(slot, bitmap)
        } else {
            pendingBitmaps[slot] = bitmap
            pendingBitmapCount++
        }
    }

    override fun removeComment(slot: Int) {
        prepare()
        if (slot < 0 || slot >= textureIds.size) return
        val pending = pendingBitmaps[slot]
        if (pending != null) {
            pending.recycle()
            pendingBitmaps[slot] = null
            pendingBitmapCount--
        }
        val texture = textureIds[slot]
        if (texture != 0) {
            deleteTexture(texture)
            textureIds[slot] = 0
            textureWidths[slot] = 0
            textureHeights[slot] = 0
        }
    }

    override fun drawFrame(frame: FrameSnapshot) {
        prepare()
        if (!contextCurrent || !glResourcesCreated) return
        val surface = eglWindowSurface
        if (surface == EGL14.EGL_NO_SURFACE) return
        if (viewportWidth <= 0 || viewportHeight <= 0) return

        GLES30.glViewport(0, 0, viewportWidth, viewportHeight)
        GLES30.glClearColor(0f, 0f, 0f, 0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)

        val count = frame.count
        if (count > 0) {
            GLES30.glUseProgram(programId)
            GLES30.glBindVertexArray(vaoId)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glUniform1i(textureLocation, 0)

            val slots = frame.slots
            val xs = frame.xs
            val ys = frame.ys
            val limit = minOf(count, frame.capacity, slots.size, xs.size, ys.size)
            val viewWidth = viewportWidth
            val viewHeight = viewportHeight
            val textureCount = textureIds.size
            for (i in 0 until limit) {
                val slot = slots[i]
                if (slot < 0 || slot >= textureCount) continue
                val texture = textureIds[slot]
                if (texture == 0) continue
                val width = textureWidths[slot].toFloat()
                val height = textureHeights[slot].toFloat()
                if (width <= 0f || height <= 0f) continue
                val x = xs[i]
                if (!GlGeometry.isHorizontallyVisible(x, width, viewWidth)) continue
                val y = ys[i]

                val left = GlGeometry.pixelToClipX(x, viewWidth)
                val right = GlGeometry.pixelToClipX(x + width, viewWidth)
                val top = GlGeometry.pixelToClipY(y, viewHeight)
                val bottom = GlGeometry.pixelToClipY(y + height, viewHeight)

                GLES30.glUniform4f(rectLocation, left, top, right, bottom)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
            }
        }

        if (debuggable) checkGlError("drawFrame")
        if (!EGL14.eglSwapBuffers(eglDisplay, surface)) {
            if (debuggable) Log.e(TAG, "eglSwapBuffers failed: 0x${Integer.toHexString(EGL14.eglGetError())}")
        }
    }

    override fun clear() {
        prepare()
        for (i in pendingBitmaps.indices) {
            pendingBitmaps[i]?.recycle()
            pendingBitmaps[i] = null
        }
        pendingBitmapCount = 0
        for (i in textureIds.indices) {
            val texture = textureIds[i]
            if (texture != 0) {
                deleteTexture(texture)
                textureIds[i] = 0
                textureWidths[i] = 0
                textureHeights[i] = 0
            }
        }
        if (contextCurrent && glResourcesCreated && eglWindowSurface != EGL14.EGL_NO_SURFACE &&
            viewportWidth > 0 && viewportHeight > 0
        ) {
            GLES30.glViewport(0, 0, viewportWidth, viewportHeight)
            GLES30.glClearColor(0f, 0f, 0f, 0f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            if (debuggable) checkGlError("clear")
            EGL14.eglSwapBuffers(eglDisplay, eglWindowSurface)
        }
    }

    override fun setFrameRate(fps: Int) {
        prepare()
        requestedFps = fps
        windowSurface?.let { applyFrameRate(it, fps) }
    }

    override fun release() {
        ensureEngineThread()
        synchronized(lock) {
            if (released) return
            releasing = true
            pendingSurface = null
            pendingWidth = 0
            pendingHeight = 0
        }
        try {
            view.holder.removeCallback(surfaceCallback)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Failed to remove surface callback", e)
        }

        for (i in pendingBitmaps.indices) {
            pendingBitmaps[i]?.recycle()
            pendingBitmaps[i] = null
        }
        pendingBitmapCount = 0

        if (contextCurrent && glResourcesCreated) {
            flushPendingDeletes()
            for (i in textureIds.indices) {
                val texture = textureIds[i]
                if (texture != 0) {
                    scratchId[0] = texture
                    GLES30.glDeleteTextures(1, scratchId, 0)
                    textureIds[i] = 0
                }
            }
            if (programId != 0) {
                GLES30.glDeleteProgram(programId)
                programId = 0
            }
            if (vboId != 0) {
                scratchId[0] = vboId
                GLES30.glDeleteBuffers(1, scratchId, 0)
                vboId = 0
            }
            if (vaoId != 0) {
                scratchId[0] = vaoId
                GLES30.glDeleteVertexArrays(1, scratchId, 0)
                vaoId = 0
            }
        }
        pendingDeleteCount = 0

        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            destroyWindowSurfaceOnEngine()
            EGL14.eglMakeCurrent(
                eglDisplay,
                EGL14.EGL_NO_SURFACE,
                EGL14.EGL_NO_SURFACE,
                EGL14.EGL_NO_CONTEXT,
            )
            if (eglContext != EGL14.EGL_NO_CONTEXT) {
                EGL14.eglDestroyContext(eglDisplay, eglContext)
            }
            EGL14.eglTerminate(eglDisplay)
        }
        eglWindowSurface = EGL14.EGL_NO_SURFACE
        eglContext = EGL14.EGL_NO_CONTEXT
        eglDisplay = EGL14.EGL_NO_DISPLAY
        eglConfig = null
        windowSurface = null
        viewportWidth = 0
        viewportHeight = 0
        contextCurrent = false
        glResourcesCreated = false
        glResourcesFailed = false
        rectLocation = -1
        textureLocation = -1
        textureIds = IntArray(0)
        textureWidths = IntArray(0)
        textureHeights = IntArray(0)
        pendingBitmaps = arrayOfNulls(0)
        pendingDeleteIds = IntArray(0)

        val waiter: CountDownLatch?
        synchronized(lock) {
            released = true
            pendingSurface = null
            surfaceGeneration++
            waiter = destroyWaiter
            destroyWaiter = null
        }
        waiter?.countDown()
    }

    // ---------------------------------------------------------------------
    // エンジンスレッド側の処理
    // ---------------------------------------------------------------------

    private fun ensureEngineThread() {
        if (engineThreadRecorded) return
        val looper = Looper.myLooper()
            ?: throw IllegalStateException("GlCommentRenderer must be used on a thread with a Looper")
        val handler = Handler(looper)
        synchronized(lock) {
            engineHandler = handler
        }
        engineThreadRecorded = true
    }

    /** 呼び出しの先頭で EGL 初期化、Surface の反映、GL リソース準備、保留分の処理をまとめて行う。 */
    private fun prepare() {
        ensureEngineThread()
        ensureEglContext()
        syncSurfaceIfNeeded()
        ensureGlResources()
        flushPendingDeletes()
        flushPendingBitmaps()
    }

    private fun ensureEglContext() {
        if (eglAttempted) return
        eglAttempted = true
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (display == EGL14.EGL_NO_DISPLAY) {
            Log.e(TAG, "eglGetDisplay failed")
            return
        }
        val version = IntArray(2)
        if (!EGL14.eglInitialize(display, version, 0, version, 1)) {
            Log.e(TAG, "eglInitialize failed: 0x${Integer.toHexString(EGL14.eglGetError())}")
            return
        }
        val configAttribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT_KHR,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        if (!EGL14.eglChooseConfig(display, configAttribs, 0, configs, 0, 1, numConfigs, 0) ||
            numConfigs[0] == 0
        ) {
            Log.e(TAG, "eglChooseConfig failed: 0x${Integer.toHexString(EGL14.eglGetError())}")
            EGL14.eglTerminate(display)
            return
        }
        val config = configs[0]
        if (config == null) {
            EGL14.eglTerminate(display)
            return
        }
        val contextAttribs = intArrayOf(
            EGL14.EGL_CONTEXT_CLIENT_VERSION, 3,
            EGL14.EGL_NONE,
        )
        val context = EGL14.eglCreateContext(
            display,
            config,
            EGL14.EGL_NO_CONTEXT,
            contextAttribs,
            0,
        )
        if (context == EGL14.EGL_NO_CONTEXT) {
            Log.e(TAG, "eglCreateContext failed: 0x${Integer.toHexString(EGL14.eglGetError())}")
            EGL14.eglTerminate(display)
            return
        }
        eglDisplay = display
        eglConfig = config
        eglContext = context

        // window surface が来る前にテクスチャをアップロードできるよう、surfaceless で current にしてみる。
        // 非対応なら window surface を作るときに current にする。
        if (EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, context)) {
            contextCurrent = true
            surfacelessSupported = true
        } else {
            contextCurrent = false
            surfacelessSupported = false
        }
    }

    private fun syncSurfaceIfNeeded() {
        val generation: Long
        val surface: Surface?
        val width: Int
        val height: Int
        synchronized(lock) {
            if (appliedGeneration == surfaceGeneration) return
            generation = surfaceGeneration
            surface = pendingSurface
            width = pendingWidth
            height = pendingHeight
        }

        // 前の window surface は必ず先に外してから作り直す (サイズ変更にも対応)。
        if (eglWindowSurface != EGL14.EGL_NO_SURFACE) {
            destroyWindowSurfaceOnEngine()
        }

        if (surface != null) {
            val fps = requestedFps
            if (fps != null) applyFrameRate(surface, fps)
            val config = eglConfig
            if (width > 0 && height > 0 && eglDisplay != EGL14.EGL_NO_DISPLAY &&
                eglContext != EGL14.EGL_NO_CONTEXT && config != null
            ) {
                createWindowSurfaceOnEngine(surface, width, height, config)
            }
        }

        synchronized(lock) {
            if (generation > appliedGeneration) appliedGeneration = generation
        }
    }

    private fun createWindowSurfaceOnEngine(
        surface: Surface,
        width: Int,
        height: Int,
        config: EGLConfig,
    ) {
        val display = eglDisplay
        val context = eglContext
        val eglSurface = EGL14.eglCreateWindowSurface(display, config, surface, EGL_NONE_ATTRIBS, 0)
        if (eglSurface == EGL14.EGL_NO_SURFACE) {
            Log.e(TAG, "eglCreateWindowSurface failed: 0x${Integer.toHexString(EGL14.eglGetError())}")
            return
        }
        if (!EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context)) {
            Log.e(TAG, "eglMakeCurrent(window) failed: 0x${Integer.toHexString(EGL14.eglGetError())}")
            EGL14.eglDestroySurface(display, eglSurface)
            contextCurrent = false
            return
        }
        eglWindowSurface = eglSurface
        windowSurface = surface
        viewportWidth = width
        viewportHeight = height
        contextCurrent = true
        EGL14.eglSwapInterval(display, 1)
    }

    /** window surface を current から外して破棄する。コンテキストは可能なら surfaceless で current のままにする。 */
    private fun destroyWindowSurfaceOnEngine() {
        val display = eglDisplay
        val previewSurface = eglWindowSurface
        val context = eglContext
        if (display != EGL14.EGL_NO_DISPLAY && context != EGL14.EGL_NO_CONTEXT) {
            if (surfacelessSupported) {
                val made = EGL14.eglMakeCurrent(
                    display,
                    EGL14.EGL_NO_SURFACE,
                    EGL14.EGL_NO_SURFACE,
                    context,
                )
                contextCurrent = made
            } else {
                EGL14.eglMakeCurrent(
                    display,
                    EGL14.EGL_NO_SURFACE,
                    EGL14.EGL_NO_SURFACE,
                    EGL14.EGL_NO_CONTEXT,
                )
                contextCurrent = false
            }
        } else {
            contextCurrent = false
        }
        if (display != EGL14.EGL_NO_DISPLAY && previewSurface != EGL14.EGL_NO_SURFACE) {
            EGL14.eglDestroySurface(display, previewSurface)
        }
        eglWindowSurface = EGL14.EGL_NO_SURFACE
        windowSurface = null
        viewportWidth = 0
        viewportHeight = 0
    }

    private fun ensureGlResources() {
        if (!contextCurrent || glResourcesCreated || glResourcesFailed) return

        val vertexShader = compileShader(GLES30.GL_VERTEX_SHADER, VERTEX_SHADER_SOURCE)
        val fragmentShader = compileShader(GLES30.GL_FRAGMENT_SHADER, FRAGMENT_SHADER_SOURCE)
        if (vertexShader == 0 || fragmentShader == 0) {
            if (vertexShader != 0) GLES30.glDeleteShader(vertexShader)
            if (fragmentShader != 0) GLES30.glDeleteShader(fragmentShader)
            glResourcesFailed = true
            return
        }
        val program = GLES30.glCreateProgram()
        GLES30.glAttachShader(program, vertexShader)
        GLES30.glAttachShader(program, fragmentShader)
        GLES30.glBindAttribLocation(program, ATTRIB_POSITION, "aUnitPos")
        GLES30.glLinkProgram(program)
        val status = IntArray(1)
        GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, status, 0)
        GLES30.glDetachShader(program, vertexShader)
        GLES30.glDetachShader(program, fragmentShader)
        GLES30.glDeleteShader(vertexShader)
        GLES30.glDeleteShader(fragmentShader)
        if (status[0] == 0) {
            Log.e(TAG, "Program link failed: ${GLES30.glGetProgramInfoLog(program)}")
            GLES30.glDeleteProgram(program)
            glResourcesFailed = true
            return
        }
        programId = program
        rectLocation = GLES30.glGetUniformLocation(program, "uRect")
        textureLocation = GLES30.glGetUniformLocation(program, "uTex")

        val buffers = IntArray(1)
        GLES30.glGenBuffers(1, buffers, 0)
        vboId = buffers[0]
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
        val vertices = ByteBuffer.allocateDirect(QUAD_VERTICES.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
        vertices.put(QUAD_VERTICES)
        vertices.position(0)
        GLES30.glBufferData(
            GLES30.GL_ARRAY_BUFFER,
            QUAD_VERTICES.size * 4,
            vertices,
            GLES30.GL_STATIC_DRAW,
        )

        GLES30.glGenVertexArrays(1, buffers, 0)
        vaoId = buffers[0]
        GLES30.glBindVertexArray(vaoId)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
        GLES30.glEnableVertexAttribArray(ATTRIB_POSITION)
        GLES30.glVertexAttribPointer(ATTRIB_POSITION, 2, GLES30.GL_FLOAT, false, 0, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glBindVertexArray(0)

        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glClearColor(0f, 0f, 0f, 0f)

        if (debuggable) checkGlError("ensureGlResources")
        glResourcesCreated = true
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES30.glCreateShader(type)
        if (shader == 0) {
            Log.e(TAG, "glCreateShader failed")
            return 0
        }
        GLES30.glShaderSource(shader, source)
        GLES30.glCompileShader(shader)
        val status = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            Log.e(TAG, "Shader compile failed: ${GLES30.glGetShaderInfoLog(shader)}")
            GLES30.glDeleteShader(shader)
            return 0
        }
        return shader
    }

    private fun ensureSlotCapacity(slot: Int) {
        if (slot < textureIds.size) return
        var newSize = maxOf(16, textureIds.size * 2)
        while (newSize <= slot) newSize *= 2
        textureIds = textureIds.copyOf(newSize)
        textureWidths = textureWidths.copyOf(newSize)
        textureHeights = textureHeights.copyOf(newSize)
        pendingBitmaps = pendingBitmaps.copyOf(newSize)
    }

    private fun uploadTexture(slot: Int, bitmap: Bitmap) {
        val width = bitmap.width
        val height = bitmap.height
        val id = nextTextureId()
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        try {
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bitmap, 0)
        } finally {
            bitmap.recycle()
        }
        if (debuggable) checkGlError("texImage2D")
        textureIds[slot] = id
        textureWidths[slot] = width
        textureHeights[slot] = height
    }

    private fun nextTextureId(): Int {
        GLES30.glGenTextures(1, scratchId, 0)
        return scratchId[0]
    }

    private fun deleteTexture(id: Int) {
        if (id == 0) return
        if (contextCurrent && glResourcesCreated) {
            scratchId[0] = id
            GLES30.glDeleteTextures(1, scratchId, 0)
        } else {
            if (pendingDeleteCount == pendingDeleteIds.size) {
                pendingDeleteIds = pendingDeleteIds.copyOf(maxOf(8, pendingDeleteIds.size * 2))
            }
            pendingDeleteIds[pendingDeleteCount++] = id
        }
    }

    private fun flushPendingDeletes() {
        if (!contextCurrent || !glResourcesCreated || pendingDeleteCount == 0) return
        for (i in 0 until pendingDeleteCount) {
            scratchId[0] = pendingDeleteIds[i]
            GLES30.glDeleteTextures(1, scratchId, 0)
        }
        pendingDeleteCount = 0
    }

    private fun flushPendingBitmaps() {
        if (!contextCurrent || !glResourcesCreated || pendingBitmapCount == 0) return
        for (i in pendingBitmaps.indices) {
            val bitmap = pendingBitmaps[i] ?: continue
            pendingBitmaps[i] = null
            val existing = textureIds[i]
            if (existing != 0) {
                deleteTexture(existing)
                textureIds[i] = 0
            }
            uploadTexture(i, bitmap)
        }
        pendingBitmapCount = 0
    }

    private fun applyFrameRate(surface: Surface, fps: Int) {
        surface.setFrameRate(fps.toFloat(), Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
    }

    private fun checkGlError(operation: String) {
        var error = GLES30.glGetError()
        while (error != GLES30.GL_NO_ERROR) {
            Log.e(TAG, "$operation: glError 0x${Integer.toHexString(error)}")
            error = GLES30.glGetError()
        }
    }

    private companion object {
        const val TAG = "GlCommentRenderer"
        const val EGL_OPENGL_ES3_BIT_KHR = 0x40
        const val ATTRIB_POSITION = 0
        const val DESTROY_TIMEOUT_MS = 1000L
        val EGL_NONE_ATTRIBS = intArrayOf(EGL14.EGL_NONE)

        const val VERTEX_SHADER_SOURCE = """#version 300 es
in vec2 aUnitPos;
uniform vec4 uRect; // left, top, right, bottom (clip space)
out vec2 vTexCoord;
void main() {
    vec2 clip = mix(uRect.xy, uRect.zw, aUnitPos);
    gl_Position = vec4(clip, 0.0, 1.0);
    vTexCoord = aUnitPos;
}
"""

        const val FRAGMENT_SHADER_SOURCE = """#version 300 es
precision mediump float;
uniform sampler2D uTex;
in vec2 vTexCoord;
out vec4 outColor;
void main() {
    outColor = texture(uTex, vTexCoord);
}
"""

        // 単位四角形 (左上原点、三角形ストリップ)。UV もそのまま使う。
        val QUAD_VERTICES = floatArrayOf(
            0f, 0f,
            1f, 0f,
            0f, 1f,
            1f, 1f,
        )
    }
}
