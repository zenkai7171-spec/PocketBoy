package com.mgba.android.emu

import android.content.Context
import android.graphics.PixelFormat
import android.opengl.EGL14
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Hardware-accelerated OpenGL ES 2.0 viewport for libmgba's 256x256 backing texture.
 * Preserves exact GBA (3:2) / GB (10:9) aspect ratio with optional nearest-neighbor
 * filtering, subtle LCD pixel grid shader, and GL-thread-only EGL swap interval control.
 */
class EmulationSurfaceView(
    context: Context,
    private val engine: EmulationEngine,
) : GLSurfaceView(context) {

    private val renderer = EmulationRenderer(engine)

    init {
        setEGLContextClientVersion(2)
        holder.setFormat(PixelFormat.OPAQUE)
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
        preserveEGLContextOnPause = true
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0 && (w != oldw || h != oldh)) {
            renderer.notifyViewResized(w, h)
            requestRender()
        }
    }

    fun updateDisplayOptions(
        nearestFilter: Boolean,
        lcdGrid: Boolean,
        gbaColorCorrection: Boolean,
        vsyncEnabled: Boolean,
    ) {
        renderer.nearestFilter = nearestFilter
        renderer.lcdGrid = lcdGrid
        renderer.gbaColorCorrection = gbaColorCorrection
        renderer.vsyncEnabled = vsyncEnabled
        requestRender()
    }

    fun notifyNewFrame() {
        requestRender()
    }

    private class EmulationRenderer(
        private val engine: EmulationEngine,
    ) : Renderer {

        @Volatile var nearestFilter: Boolean = true
        @Volatile var lcdGrid: Boolean = false
        @Volatile var gbaColorCorrection: Boolean = false
        @Volatile var vsyncEnabled: Boolean = false
        @Volatile private var pendingViewW: Int = 0
        @Volatile private var pendingViewH: Int = 0

        private var program = 0
        private var textureId = 0
        private var aPositionLoc = -1
        private var aTexCoordLoc = -1
        private var uTexLoc = -1
        private var uGridLoc = -1
        private var uColorCorrectionLoc = -1
        private var uSourceSizeLoc = -1

        private var surfaceW = 1
        private var surfaceH = 1
        private var lastTexFilterNearest: Boolean? = null
        private var appliedSwapInterval: Int = -1
        private val eglWidthBuf = IntArray(1)
        private val eglHeightBuf = IntArray(1)

        fun notifyViewResized(w: Int, h: Int) {
            pendingViewW = w
            pendingViewH = h
        }

        private val vertexBuffer: FloatBuffer = ByteBuffer
            .allocateDirect(QUAD_VERTS.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply { put(QUAD_VERTS); position(0) }

        private val texCoordArray = FloatArray(8)
        private val texCoordBuffer: FloatBuffer = ByteBuffer
            .allocateDirect(8 * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            appliedSwapInterval = -1
            applySwapIntervalIfNeeded(engine.status.value.isFastForward)
            GLES20.glClearColor(0.0f, 0.0f, 0.0f, 1.0f)

            val vs = compileShader(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER)
            val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER)
            program = GLES20.glCreateProgram().also { prog ->
                GLES20.glAttachShader(prog, vs)
                GLES20.glAttachShader(prog, fs)
                GLES20.glLinkProgram(prog)
            }
            GLES20.glDeleteShader(vs)
            GLES20.glDeleteShader(fs)

            aPositionLoc = GLES20.glGetAttribLocation(program, "aPosition")
            aTexCoordLoc = GLES20.glGetAttribLocation(program, "aTexCoord")
            uTexLoc = GLES20.glGetUniformLocation(program, "uTexture")
            uGridLoc = GLES20.glGetUniformLocation(program, "uLcdGrid")
            uColorCorrectionLoc = GLES20.glGetUniformLocation(program, "uColorCorrection")
            uSourceSizeLoc = GLES20.glGetUniformLocation(program, "uTexSize")

            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            textureId = ids[0]

            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            applyFilter(nearestFilter)

            GLES20.glTexImage2D(
                GLES20.GL_TEXTURE_2D,
                0,
                GLES20.GL_RGBA,
                MgbaNative.MAX_TEX_SIZE,
                MgbaNative.MAX_TEX_SIZE,
                0,
                GLES20.GL_RGBA,
                GLES20.GL_UNSIGNED_BYTE,
                null,
            )
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            surfaceW = maxOf(1, width)
            surfaceH = maxOf(1, height)
            GLES20.glViewport(0, 0, surfaceW, surfaceH)
        }

        override fun onDrawFrame(gl: GL10?) {
            val status = engine.status.value
            applySwapIntervalIfNeeded(status.isFastForward)
            syncSurfaceSize()
            GLES20.glViewport(0, 0, surfaceW, surfaceH)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            val frameW = if (status.width > 0) status.width else 240
            val frameH = if (status.height > 0) status.height else 160

            // Compute aspect-preserving viewport centered inside the live EGL surface.
            val srcAspect = frameW.toFloat() / frameH.toFloat()
            val dstAspect = surfaceW.toFloat() / surfaceH.toFloat()
            val vpW: Int
            val vpH: Int
            if (abs(dstAspect - srcAspect) < 0.01f) {
                vpW = surfaceW
                vpH = surfaceH
            } else if (dstAspect > srcAspect) {
                vpH = surfaceH
                vpW = (surfaceH * srcAspect).roundToInt().coerceIn(1, surfaceW)
            } else {
                vpW = surfaceW
                vpH = (surfaceW / srcAspect).roundToInt().coerceIn(1, surfaceH)
            }
            val vpX = (surfaceW - vpW) / 2
            val vpY = (surfaceH - vpH) / 2
            GLES20.glViewport(vpX, vpY, vpW, vpH)

            if (lastTexFilterNearest != nearestFilter) {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
                applyFilter(nearestFilter)
            }

            engine.native.uploadTexture(textureId)

            val uMax = frameW.toFloat() / MgbaNative.MAX_TEX_SIZE.toFloat()
            val vMax = frameH.toFloat() / MgbaNative.MAX_TEX_SIZE.toFloat()
            // Flip V so row 0 is at the top of the screen.
            texCoordArray[0] = 0f;   texCoordArray[1] = vMax
            texCoordArray[2] = uMax; texCoordArray[3] = vMax
            texCoordArray[4] = 0f;   texCoordArray[5] = 0f
            texCoordArray[6] = uMax; texCoordArray[7] = 0f
            texCoordBuffer.position(0)
            texCoordBuffer.put(texCoordArray)
            texCoordBuffer.position(0)

            GLES20.glUseProgram(program)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
            GLES20.glUniform1i(uTexLoc, 0)
            GLES20.glUniform1f(uGridLoc, if (lcdGrid) 1.0f else 0.0f)
            val applyColorFix = gbaColorCorrection && status.platform == MgbaNative.PLATFORM_GBA
            GLES20.glUniform1f(uColorCorrectionLoc, if (applyColorFix) 1.0f else 0.0f)
            GLES20.glUniform2f(uSourceSizeLoc, MgbaNative.MAX_TEX_SIZE.toFloat(), MgbaNative.MAX_TEX_SIZE.toFloat())

            vertexBuffer.position(0)
            GLES20.glEnableVertexAttribArray(aPositionLoc)
            GLES20.glVertexAttribPointer(aPositionLoc, 2, GLES20.GL_FLOAT, false, 0, vertexBuffer)

            texCoordBuffer.position(0)
            GLES20.glEnableVertexAttribArray(aTexCoordLoc)
            GLES20.glVertexAttribPointer(aTexCoordLoc, 2, GLES20.GL_FLOAT, false, 0, texCoordBuffer)

            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

            GLES20.glDisableVertexAttribArray(aPositionLoc)
            GLES20.glDisableVertexAttribArray(aTexCoordLoc)
        }

        private fun syncSurfaceSize() {
            val display = EGL14.eglGetCurrentDisplay()
            val surface = EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW)
            if (display != EGL14.EGL_NO_DISPLAY && surface != EGL14.EGL_NO_SURFACE) {
                val okW = EGL14.eglQuerySurface(display, surface, EGL14.EGL_WIDTH, eglWidthBuf, 0)
                val okH = EGL14.eglQuerySurface(display, surface, EGL14.EGL_HEIGHT, eglHeightBuf, 0)
                if (okW && okH && eglWidthBuf[0] > 0 && eglHeightBuf[0] > 0) {
                    surfaceW = eglWidthBuf[0]
                    surfaceH = eglHeightBuf[0]
                    return
                }
            }
            val pw = pendingViewW
            val ph = pendingViewH
            if (pw > 0 && ph > 0) {
                surfaceW = pw
                surfaceH = ph
            }
        }

        private fun applySwapIntervalIfNeeded(isFastForward: Boolean) {
            val desired = if (vsyncEnabled && !isFastForward) 1 else 0
            if (desired == appliedSwapInterval) return
            val display = EGL14.eglGetCurrentDisplay()
            if (display != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglSwapInterval(display, desired)
                appliedSwapInterval = desired
            }
        }

        private fun applyFilter(nearest: Boolean) {
            val mode = if (nearest) GLES20.GL_NEAREST else GLES20.GL_LINEAR
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, mode)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, mode)
            lastTexFilterNearest = nearest
        }

        private fun compileShader(type: Int, src: String): Int {
            val shader = GLES20.glCreateShader(type)
            GLES20.glShaderSource(shader, src)
            GLES20.glCompileShader(shader)
            return shader
        }
    }

    companion object {
        private val QUAD_VERTS = floatArrayOf(
            -1f, -1f,
             1f, -1f,
            -1f,  1f,
             1f,  1f,
        )

        private const val VERTEX_SHADER = """
            attribute vec4 aPosition;
            attribute vec2 aTexCoord;
            varying vec2 vTexCoord;
            void main() {
                gl_Position = aPosition;
                vTexCoord = aTexCoord;
            }
        """

        private const val FRAGMENT_SHADER = """
            precision mediump float;
            varying vec2 vTexCoord;
            uniform sampler2D uTexture;
            uniform float uLcdGrid;
            uniform float uColorCorrection;
            uniform vec2 uTexSize;
            void main() {
                vec4 col = texture2D(uTexture, vTexCoord);
                vec3 rgb = col.rgb;
                if (uColorCorrection > 0.5) {
                    // Approximate original GBA reflective LCD gamut/gamma on modern sRGB screens.
                    vec3 c = pow(clamp(rgb, 0.0, 1.0), vec3(2.2));
                    vec3 corrected = vec3(
                        0.82 * c.r + 0.14 * c.g + 0.04 * c.b,
                        0.08 * c.r + 0.72 * c.g + 0.20 * c.b,
                        0.05 * c.r + 0.19 * c.g + 0.76 * c.b
                    );
                    rgb = pow(clamp(corrected * 1.04, 0.0, 1.0), vec3(1.0 / 2.2));
                }
                if (uLcdGrid > 0.5) {
                    vec2 cell = fract(vTexCoord * uTexSize);
                    float edge = step(0.08, cell.x) * step(cell.x, 0.92) * step(0.08, cell.y) * step(cell.y, 0.92);
                    rgb *= mix(0.84, 1.0, edge);
                }
                gl_FragColor = vec4(rgb, 1.0);
            }
        """
    }
}
