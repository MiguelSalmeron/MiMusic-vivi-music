/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.karaoke

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.opengl.GLUtils
import android.view.TextureView
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import timber.log.Timber
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Animated Kawarp backdrop running in OpenGL ES 3.0 on a Compose-composited `TextureView`.
 * Ports the 64x64 2-octave Simplex vertex warp, crossfade, vignette, saturation/contrast,
 * brightness dimming, and temporal dither shader from `ytm-rs/src/shader.rs`.
 * Falls back cleanly to a smoothed Compose radial gradient if EGL initialization fails or animation is disabled.
 */
@Composable
fun KawarpBackgroundView(
    processedArt: CoverArtProcessor.ProcessedCoverArt,
    isPlaying: Boolean,
    animated: Boolean = true,
    modifier: Modifier = Modifier,
) {
    var eglFailed by remember { mutableStateOf(false) }

    if (!animated || eglFailed) {
        FallbackKawarpBackdrop(
            accentColor = processedArt.accentColor,
            dimFactor = processedArt.dimFactor,
            modifier = modifier,
        )
        return
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    var isLifecycleResumed by remember { mutableStateOf(true) }

    val rendererHolder = remember { KawarpRendererController() }
    rendererHolder.updateState(
        bitmap = processedArt.warpBitmap,
        dimFactor = processedArt.dimFactor,
        isPlaying = isPlaying && isLifecycleResumed,
    )

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            isLifecycleResumed = when (event) {
                Lifecycle.Event.ON_RESUME, Lifecycle.Event.ON_START -> true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> false
                else -> isLifecycleResumed
            }
            rendererHolder.setResumed(isLifecycleResumed)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            rendererHolder.release()
        }
    }

    AndroidView(
        modifier = modifier.fillMaxSize(),
        factory = { ctx ->
            TextureView(ctx).apply {
                isOpaque = true
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                        rendererHolder.start(surface, width, height) {
                            eglFailed = true
                        }
                    }

                    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
                        rendererHolder.resize(width, height)
                    }

                    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                        rendererHolder.release()
                        return true
                    }

                    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
                }
            }
        },
        update = {
            rendererHolder.updateState(
                bitmap = processedArt.warpBitmap,
                dimFactor = processedArt.dimFactor,
                isPlaying = isPlaying && isLifecycleResumed,
            )
        },
    )
}

@Composable
private fun FallbackKawarpBackdrop(
    accentColor: Color,
    dimFactor: Float,
    modifier: Modifier = Modifier,
) {
    val animatedAccent by animateColorAsState(
        targetValue = accentColor,
        animationSpec = tween(durationMillis = 1200),
        label = "fallbackKawarpAccent",
    )
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0A080A))
            .drawWithCache {
                val baseGlow = animatedAccent.copy(alpha = 0.42f * dimFactor.coerceIn(0.4f, 1f))
                val deepGlow = animatedAccent.copy(alpha = 0.22f * dimFactor.coerceIn(0.4f, 1f))
                onDrawBehind {
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(baseGlow, deepGlow, Color(0xFF0A0709)),
                            center = Offset(size.width * 0.28f, size.height * 0.35f),
                            radius = size.maxDimension * 0.85f,
                        )
                    )
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(deepGlow, Color.Transparent),
                            center = Offset(size.width * 0.78f, size.height * 0.72f),
                            radius = size.maxDimension * 0.65f,
                        )
                    )
                }
            },
    )
}

private class KawarpRendererController {
    private val lock = Object()
    private var renderThread: RenderThread? = null

    private var latestBitmap: Bitmap? = null
    private var pendingBitmapUpload: Bitmap? = null
    private var dimFactor: Float = 0.74f
    private var playing: Boolean = true
    private var resumed: Boolean = true

    fun updateState(bitmap: Bitmap, dimFactor: Float, isPlaying: Boolean) {
        synchronized(lock) {
            if (latestBitmap !== bitmap) {
                latestBitmap = bitmap
                pendingBitmapUpload = bitmap
            }
            this.dimFactor = dimFactor
            this.playing = isPlaying
            (lock as java.lang.Object).notifyAll()
        }
    }

    fun setResumed(resumed: Boolean) {
        synchronized(lock) {
            this.resumed = resumed
            (lock as java.lang.Object).notifyAll()
        }
    }

    fun start(surfaceTexture: SurfaceTexture, width: Int, height: Int, onError: () -> Unit) {
        release()
        val thread = RenderThread(surfaceTexture, width, height, onError)
        synchronized(lock) {
            renderThread = thread
            if (latestBitmap != null) {
                pendingBitmapUpload = latestBitmap
            }
        }
        thread.start()
    }

    fun resize(width: Int, height: Int) {
        synchronized(lock) {
            renderThread?.updateSize(width, height)
            (lock as java.lang.Object).notifyAll()
        }
    }

    fun release() {
        val thread: RenderThread?
        synchronized(lock) {
            thread = renderThread
            renderThread = null
            (lock as java.lang.Object).notifyAll()
        }
        thread?.requestStop()
        try {
            thread?.join(600)
        } catch (_: InterruptedException) {
        }
    }

    private inner class RenderThread(
        private val surfaceTexture: SurfaceTexture,
        initialWidth: Int,
        initialHeight: Int,
        private val onError: () -> Unit,
    ) : Thread("KawarpGL") {

        @Volatile
        private var stopRequested = false

        private var width = initialWidth.coerceAtLeast(1)
        private var height = initialHeight.coerceAtLeast(1)

        fun updateSize(w: Int, h: Int) {
            width = w.coerceAtLeast(1)
            height = h.coerceAtLeast(1)
        }

        fun requestStop() {
            stopRequested = true
            synchronized(lock) {
                (lock as java.lang.Object).notifyAll()
            }
        }

        override fun run() {
            var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
            var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
            var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE

            var program = 0
            var vbo = 0
            var ibo = 0
            val texIds = IntArray(2)

            try {
                eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
                if (eglDisplay == EGL14.EGL_NO_DISPLAY) throw IllegalStateException("No EGL display")
                val version = IntArray(2)
                if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) {
                    throw IllegalStateException("eglInitialize failed")
                }

                val configs = arrayOfNulls<EGLConfig>(1)
                val numConfigs = IntArray(1)
                val es3Attribs = intArrayOf(
                    EGL14.EGL_RENDERABLE_TYPE, 0x0040, // EGL_OPENGL_ES3_BIT_KHR
                    EGL14.EGL_RED_SIZE, 8,
                    EGL14.EGL_GREEN_SIZE, 8,
                    EGL14.EGL_BLUE_SIZE, 8,
                    EGL14.EGL_ALPHA_SIZE, 8,
                    EGL14.EGL_NONE,
                )
                val es2Attribs = intArrayOf(
                    EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                    EGL14.EGL_RED_SIZE, 8,
                    EGL14.EGL_GREEN_SIZE, 8,
                    EGL14.EGL_BLUE_SIZE, 8,
                    EGL14.EGL_ALPHA_SIZE, 8,
                    EGL14.EGL_NONE,
                )
                val picked = (EGL14.eglChooseConfig(eglDisplay, es3Attribs, 0, configs, 0, 1, numConfigs, 0) && numConfigs[0] > 0) ||
                    (EGL14.eglChooseConfig(eglDisplay, es2Attribs, 0, configs, 0, 1, numConfigs, 0) && numConfigs[0] > 0)
                if (!picked) {
                    throw IllegalStateException("eglChooseConfig failed")
                }
                val config = configs[0]!!

                val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
                eglContext = EGL14.eglCreateContext(eglDisplay, config, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
                if (eglContext == EGL14.EGL_NO_CONTEXT) throw IllegalStateException("eglCreateContext failed")

                eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, config, surfaceTexture, intArrayOf(EGL14.EGL_NONE), 0)
                if (eglSurface == EGL14.EGL_NO_SURFACE) throw IllegalStateException("eglCreateWindowSurface failed")

                if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
                    throw IllegalStateException("eglMakeCurrent failed")
                }
                EGL14.eglSwapInterval(eglDisplay, 1)

                program = buildProgram(VERTEX_SHADER, FRAGMENT_SHADER)
                GLES30.glUseProgram(program)

                val grid = 64
                val mesh = buildGridMesh(grid)
                val bufs = IntArray(2)
                GLES30.glGenBuffers(2, bufs, 0)
                vbo = bufs[0]
                ibo = bufs[1]

                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
                GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, mesh.first.capacity() * 4, mesh.first, GLES30.GL_STATIC_DRAW)

                GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo)
                GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, mesh.second.capacity() * 4, mesh.second, GLES30.GL_STATIC_DRAW)

                val aPosLoc = GLES30.glGetAttribLocation(program, "a_pos")
                GLES30.glEnableVertexAttribArray(aPosLoc)
                GLES30.glVertexAttribPointer(aPosLoc, 2, GLES30.GL_FLOAT, false, 8, 0)

                GLES30.glGenTextures(2, texIds, 0)
                for (i in 0..1) {
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texIds[i])
                    GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
                    GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
                    GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
                    GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
                }

                val uALoc = GLES30.glGetUniformLocation(program, "u_a")
                val uBLoc = GLES30.glGetUniformLocation(program, "u_b")
                val uBlendLoc = GLES30.glGetUniformLocation(program, "u_blend")
                val uTimeLoc = GLES30.glGetUniformLocation(program, "u_time")
                val uIntensityLoc = GLES30.glGetUniformLocation(program, "u_intensity")
                val uScaleLoc = GLES30.glGetUniformLocation(program, "u_scale")
                val uSatLoc = GLES30.glGetUniformLocation(program, "u_saturation")
                val uDimLoc = GLES30.glGetUniformLocation(program, "u_dim")
                val uResLoc = GLES30.glGetUniformLocation(program, "u_resolution")
                val uContrastLoc = GLES30.glGetUniformLocation(program, "u_contrast")
                val uDitherLoc = GLES30.glGetUniformLocation(program, "u_dither")

                var currentTexIdx = 0
                var hasAnyTexture = false
                var blend = 1f
                var animTime = 0f
                var lastFrameNs = System.nanoTime()
                val indexCount = mesh.second.capacity()

                while (!stopRequested) {
                    var bmpToUpload: Bitmap?
                    var curDim: Float
                    var isActivePlay: Boolean
                    var isResumedNow: Boolean
                    var curW: Int
                    var curH: Int

                    synchronized(lock) {
                        while (!stopRequested && (!resumed || (!playing && blend >= 1f && pendingBitmapUpload == null))) {
                            try {
                                (lock as java.lang.Object).wait(250)
                            } catch (_: InterruptedException) {
                            }
                            lastFrameNs = System.nanoTime()
                        }
                        if (stopRequested) break
                        bmpToUpload = pendingBitmapUpload
                        pendingBitmapUpload = null
                        curDim = dimFactor
                        isActivePlay = playing
                        isResumedNow = resumed
                        curW = width
                        curH = height
                    }

                    if (!isResumedNow) continue

                    val nowNs = System.nanoTime()
                    val dt = ((nowNs - lastFrameNs) / 1_000_000_000.0f).coerceIn(0f, 0.05f)
                    lastFrameNs = nowNs

                    if (isActivePlay) {
                        animTime += dt
                    }

                    if (bmpToUpload != null && !bmpToUpload!!.isRecycled) {
                        if (!hasAnyTexture) {
                            for (i in 0..1) {
                                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texIds[i])
                                GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmpToUpload, 0)
                            }
                            hasAnyTexture = true
                            blend = 1f
                        } else {
                            currentTexIdx = 1 - currentTexIdx
                            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texIds[currentTexIdx])
                            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmpToUpload, 0)
                            blend = 0f
                        }
                    }

                    if (blend < 1f) {
                        blend = (blend + dt / 1.2f).coerceAtMost(1f)
                    }

                    GLES30.glViewport(0, 0, curW, curH)
                    GLES30.glUseProgram(program)

                    GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texIds[currentTexIdx])
                    GLES30.glUniform1i(uALoc, 0)

                    GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texIds[1 - currentTexIdx])
                    GLES30.glUniform1i(uBLoc, 1)

                    GLES30.glUniform1f(uBlendLoc, blend)
                    GLES30.glUniform1f(uTimeLoc, animTime)
                    GLES30.glUniform1f(uIntensityLoc, 0.25f)
                    GLES30.glUniform1f(uScaleLoc, 1.35f)
                    GLES30.glUniform1f(uSatLoc, 1.25f)
                    GLES30.glUniform1f(uDimLoc, curDim)
                    GLES30.glUniform2f(uResLoc, curW.toFloat(), curH.toFloat())
                    GLES30.glUniform1f(uContrastLoc, 1.08f)
                    GLES30.glUniform1f(uDitherLoc, 0.006f)

                    GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
                    GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo)
                    GLES30.glDrawElements(GLES30.GL_TRIANGLES, indexCount, GLES30.GL_UNSIGNED_INT, 0)

                    EGL14.eglSwapBuffers(eglDisplay, eglSurface)
                    // Cap warp loop near ~30fps so PowerVR GPU has ample headroom for Compose text/glow layers
                    try {
                        sleep(28L)
                    } catch (_: InterruptedException) {
                    }
                }
            } catch (t: Throwable) {
                Timber.tag("KawarpGL").w(t, "Kawarp OpenGL ES initialization/render failed; falling back to Compose")
                onError()
            } finally {
                if (texIds[0] != 0 || texIds[1] != 0) GLES30.glDeleteTextures(2, texIds, 0)
                if (vbo != 0 || ibo != 0) GLES30.glDeleteBuffers(2, intArrayOf(vbo, ibo), 0)
                if (program != 0) GLES30.glDeleteProgram(program)
                if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                    EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                    if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(eglDisplay, eglSurface)
                    if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(eglDisplay, eglContext)
                    EGL14.eglTerminate(eglDisplay)
                }
            }
        }
    }

    companion object {
        private fun buildGridMesh(grid: Int): Pair<java.nio.FloatBuffer, java.nio.IntBuffer> {
            val vertsPerSide = grid + 1
            val vBuf = ByteBuffer.allocateDirect(vertsPerSide * vertsPerSide * 2 * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
            for (y in 0..grid) {
                val fy = y.toFloat() / grid
                for (x in 0..grid) {
                    val fx = x.toFloat() / grid
                    vBuf.put(fx)
                    vBuf.put(fy)
                }
            }
            vBuf.position(0)

            val iBuf = ByteBuffer.allocateDirect(grid * grid * 6 * 4)
                .order(ByteOrder.nativeOrder())
                .asIntBuffer()
            for (y in 0 until grid) {
                for (x in 0 until grid) {
                    val i0 = y * vertsPerSide + x
                    val i1 = i0 + 1
                    val i2 = i0 + vertsPerSide
                    val i3 = i2 + 1
                    iBuf.put(i0); iBuf.put(i1); iBuf.put(i3)
                    iBuf.put(i0); iBuf.put(i3); iBuf.put(i2)
                }
            }
            iBuf.position(0)
            return vBuf to iBuf
        }

        private fun compileShader(type: Int, source: String): Int {
            val shader = GLES30.glCreateShader(type)
            GLES30.glShaderSource(shader, source)
            GLES30.glCompileShader(shader)
            val compiled = IntArray(1)
            GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, compiled, 0)
            if (compiled[0] == 0) {
                val info = GLES30.glGetShaderInfoLog(shader)
                GLES30.glDeleteShader(shader)
                throw IllegalStateException("Shader compile error: $info")
            }
            return shader
        }

        private fun buildProgram(vs: String, fs: String): Int {
            val v = compileShader(GLES30.GL_VERTEX_SHADER, vs)
            val f = compileShader(GLES30.GL_FRAGMENT_SHADER, fs)
            val prog = GLES30.glCreateProgram()
            GLES30.glAttachShader(prog, v)
            GLES30.glAttachShader(prog, f)
            GLES30.glLinkProgram(prog)
            val linked = IntArray(1)
            GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, linked, 0)
            GLES30.glDeleteShader(v)
            GLES30.glDeleteShader(f)
            if (linked[0] == 0) {
                val info = GLES30.glGetProgramInfoLog(prog)
                GLES30.glDeleteProgram(prog)
                throw IllegalStateException("Program link error: $info")
            }
            return prog
        }

        private val VERTEX_SHADER = """
            #version 300 es
            precision highp float;
            in vec2 a_pos;
            uniform float u_time;
            uniform float u_intensity;
            uniform float u_scale;
            out vec2 v_uv;
            out vec2 v_warp;

            vec3 mod289(vec3 x) { return x - floor(x * (1.0 / 289.0)) * 289.0; }
            vec2 mod289(vec2 x) { return x - floor(x * (1.0 / 289.0)) * 289.0; }
            vec3 permute(vec3 x) { return mod289(((x * 34.0) + 1.0) * x); }

            float snoise(vec2 v) {
                const vec4 C = vec4(0.211324865405187, 0.366025403784439, -0.577350269189626, 0.024390243902439);
                vec2 i = floor(v + dot(v, C.yy));
                vec2 x0 = v - i + dot(i, C.xx);
                vec2 i1 = (x0.x > x0.y) ? vec2(1.0, 0.0) : vec2(0.0, 1.0);
                vec4 x12 = x0.xyxy + C.xxzz;
                x12.xy -= i1;
                i = mod289(i);
                vec3 p = permute(permute(i.y + vec3(0.0, i1.y, 1.0)) + i.x + vec3(0.0, i1.x, 1.0));
                vec3 m = max(0.5 - vec3(dot(x0, x0), dot(x12.xy, x12.xy), dot(x12.zw, x12.zw)), 0.0);
                m = m * m;
                m = m * m;
                vec3 x = 2.0 * fract(p * C.www) - 1.0;
                vec3 h = abs(x) - 0.5;
                vec3 ox = floor(x + 0.5);
                vec3 a0 = x - ox;
                m *= 1.79284291400159 - 0.85373472095314 * (a0 * a0 + h * h);
                vec3 g;
                g.x = a0.x * x0.x + h.x * x0.y;
                g.yz = a0.yz * x12.xz + h.yz * x12.yw;
                return 130.0 * dot(m, g);
            }

            void main() {
                v_uv = vec2(a_pos.x, 1.0 - a_pos.y);
                vec2 uv = (v_uv - 0.5) / u_scale + 0.5;
                float t = u_time * 0.05;
                float centerWeight = 1.0 - smoothstep(0.0, 0.7, length(uv - 0.5));
                float n1 = snoise(uv * 0.35 + vec2(t, t * 0.7));
                float n2 = snoise(uv * 0.35 + vec2(-t * 0.8, t * 0.5) + vec2(50.0, 50.0));
                float n3 = snoise(uv * 0.9 + vec2(t * 1.2, -t) + vec2(100.0, 0.0));
                float n4 = snoise(uv * 0.9 + vec2(-t, t * 1.1) + vec2(0.0, 100.0));
                v_warp = vec2(n1 * 0.65 + n3 * 0.35, n2 * 0.65 + n4 * 0.35) * centerWeight * u_intensity;
                gl_Position = vec4(a_pos * 2.0 - 1.0, 0.0, 1.0);
            }
        """.trimIndent()

        private val FRAGMENT_SHADER = """
            #version 300 es
            precision highp float;
            uniform sampler2D u_a;
            uniform sampler2D u_b;
            uniform float u_blend;
            uniform float u_time;
            uniform float u_scale;
            uniform float u_saturation;
            uniform float u_dim;
            uniform float u_contrast;
            uniform float u_dither;
            uniform vec2 u_resolution;
            in vec2 v_uv;
            in vec2 v_warp;
            out vec4 frag_color;

            float hash(vec3 p) {
                p = fract(p * 0.1031);
                p += dot(p, p.zyx + 31.32);
                return fract((p.x + p.y) * p.z);
            }

            void main() {
                vec2 uv = (v_uv - 0.5) / u_scale + 0.5;
                vec2 w = clamp(uv + v_warp, 0.0, 1.0);
                vec3 color = mix(texture(u_b, w).rgb, texture(u_a, w).rgb, u_blend);
                vec2 c = v_uv - 0.5;
                color *= 1.0 - dot(c, c) * 0.3;
                float gray = dot(color, vec3(0.299, 0.587, 0.114));
                color = mix(vec3(gray), color, u_saturation);
                color = (color - 0.5) * u_contrast + 0.5;
                color *= u_dim;
                color += (hash(vec3(floor(v_uv * u_resolution), floor(u_time * 30.0))) - 0.5) * u_dither;
                frag_color = vec4(clamp(color, 0.0, 1.0), 1.0);
            }
        """.trimIndent()
    }
}
