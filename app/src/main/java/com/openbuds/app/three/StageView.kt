package com.openbuds.app.three

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.*
import android.os.Handler
import android.os.HandlerThread
import android.view.Choreographer
import android.view.TextureView
import android.view.View
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** What the renderer draws. Written by the UI thread, read by the drawing thread. */
class Stage(@Volatile var look: Look, @Volatile var shapes: Shapes) {
    /** 0 shut, 1 open. */
    @Volatile var lid = 0f

    /** 0 in the case, 1 floating above it. */
    @Volatile var left = 0f
    @Volatile var right = 0f

    /** Degrees turned by hand or by an animation. */
    @Volatile var turn = 0f
    @Volatile var size = 1f

    fun pose() = listOf(look, shapes, lid, left, right, turn, size)
}

/** Draws a [Stage] on a transparent background, on its own thread, for as long as it's visible. */
class StageView(context: Context, private val stage: Stage, private val onFailure: () -> Unit) :
    TextureView(context), TextureView.SurfaceTextureListener {

    private var painter: Painter? = null

    init {
        isOpaque = false
        surfaceTextureListener = this
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        painter = Painter(stage, surface, width, height) { post(onFailure) }
        painter?.running(windowVisibility == View.VISIBLE)
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        painter?.resize(width, height)
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        painter?.close()
        painter = null
        return false // The painter releases it once it has stopped drawing.
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        painter?.running(visibility == View.VISIBLE)
    }
}

private class Painter(
    private val stage: Stage,
    private val surface: SurfaceTexture,
    private var width: Int,
    private var height: Int,
    private val onFailure: () -> Unit,
) : Choreographer.FrameCallback {
    private val thread = HandlerThread("buds-3d").apply { start() }
    private val handler = Handler(thread.looper)
    private var display = EGL14.EGL_NO_DISPLAY
    private var context = EGL14.EGL_NO_CONTEXT
    private var target = EGL14.EGL_NO_SURFACE
    private var running = false
    private var failed = false
    private var scene: Scene? = null
    private var drawn: Any? = null
    private var drawnAt = 0L

    init {
        handler.post { attempt { start() } }
    }

    fun running(on: Boolean) = handler.post {
        if (on == running) return@post
        running = on
        if (on) Choreographer.getInstance().postFrameCallback(this)
        else Choreographer.getInstance().removeFrameCallback(this)
    }

    fun resize(w: Int, h: Int) = handler.post {
        width = w
        height = h
    }

    fun close() {
        handler.post {
            running = false
            Choreographer.getInstance().removeFrameCallback(this)
            if (display != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                if (target != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, target)
                // Destroying the context frees its buffers and shaders too.
                if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
                EGL14.eglReleaseThread()
            }
            surface.release()
        }
        thread.quitSafely()
    }

    override fun doFrame(nanos: Long) {
        if (!running || failed) return
        val drifts = ValueAnimator.areAnimatorsEnabled()
        val now = stage.pose() + width + height
        // Every new picture makes the whole screen redraw, so the slow drift gets by with fewer.
        if (now != drawn || drifts && nanos - drawnAt > DRIFT_NANOS) attempt {
            scene!!.draw(width, height, if (drifts) nanos / 1e9 else 0.0)
            check(EGL14.eglSwapBuffers(display, target)) { "swap failed" }
            drawn = now
            drawnAt = nanos
        }
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun attempt(block: () -> Unit) {
        if (failed) return
        runCatching(block).onFailure {
            android.util.Log.w("Buds3D", "3D is unavailable", it)
            failed = true
            onFailure()
        }
    }

    private fun start() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        check(EGL14.eglInitialize(display, IntArray(1), 0, IntArray(1), 0)) { "no display" }
        val config = config(samples = 4) ?: config(samples = 0) ?: error("no config")
        context = EGL14.eglCreateContext(
            display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0
        )
        target = EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0)
        check(EGL14.eglMakeCurrent(display, target, target, context)) { "no context" }
        scene = Scene(stage)
    }

    private fun config(samples: Int): EGLConfig? {
        val wanted = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_DEPTH_SIZE, 16, EGL14.EGL_SAMPLES, samples, EGL14.EGL_NONE,
        )
        val found = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        EGL14.eglChooseConfig(display, wanted, 0, found, 0, 1, count, 0)
        return found[0].takeIf { count[0] > 0 }
    }

    private companion object {
        const val DRIFT_NANOS = 30_000_000L
    }
}

/** The OpenGL side. Lives entirely on the drawing thread. */
private class Scene(private val stage: Stage) {
    private class Uploaded(val vertices: Int, val indices: Int, val count: Int)

    private val program = link(VERTEX, FRAGMENT)
    private val shadowProgram = link(SHADOW_VERTEX, SHADOW_FRAGMENT)
    private val uploaded = HashMap<Mesh, Uploaded>()
    private val shadowQuad = buffer(GLES20.GL_ARRAY_BUFFER, 32) {
        it.asFloatBuffer().put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
    }
    private var shapes: Shapes? = null

    private val projection = FloatArray(16)
    private val view = FloatArray(16)
    private val camera = FloatArray(16)
    private val root = FloatArray(16)
    private val model = FloatArray(16)
    private val combined = FloatArray(16)
    private val eye = FloatArray(3)

    fun draw(width: Int, height: Int, seconds: Double) {
        val look = stage.look
        val parts = stage.shapes
        val style = look.style
        if (parts !== shapes) {
            uploaded.values.forEach { GLES20.glDeleteBuffers(2, intArrayOf(it.vertices, it.indices), 0) }
            uploaded.clear()
            shapes = parts
        }
        val lid = stage.lid
        val left = stage.left
        val right = stage.right
        val out = maxOf(left, right)
        val drift = (2 * Math.PI * seconds)

        GLES20.glViewport(0, 0, width, height)
        GLES20.glClearColor(0f, 0f, 0f, 0f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

        // The camera backs away as the lid and buds need more room.
        val openTop = if (style.liesFlat) 1.55f else 1.0f
        val top = maxOf(style.height, lid * (style.split + openTop), out * (style.split + 1.5f))
        val middle = (top - style.height) / 2
        val reach = maxOf((top + style.height) / 2, 1.0f) + 0.32f
        val aspect = width.toFloat() / height
        val distance = reach / HALF_FOV_TAN / minOf(aspect, 1f) + 0.5f
        val pitch = Math.toRadians(if (style.liesFlat) 24.0 else 15.0)
        eye[0] = 0f
        eye[1] = middle + distance * sin(pitch).toFloat()
        eye[2] = distance * cos(pitch).toFloat()
        Matrix.perspectiveM(projection, 0, FOV, aspect, 1f, 40f)
        Matrix.setLookAtM(view, 0, eye[0], eye[1], eye[2], 0f, middle, 0f, 0f, 1f, 0f)
        Matrix.multiplyMM(camera, 0, projection, 0, view, 0)

        Matrix.setIdentityM(root, 0)
        Matrix.scaleM(root, 0, stage.size, stage.size, stage.size)
        Matrix.rotateM(root, 0, stage.turn - 14f + 9f * sin(drift / 7).toFloat(), 0f, 1f, 0f)

        shadow(style)

        GLES20.glUseProgram(program)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glUniform3fv(uniform("uEye"), 1, eye, 0)

        root.copyInto(model)
        paint(parts.base, look.shell, look.metallic)
        paint(parts.tray, look.liner, 0f)
        paint(parts.light, 0x3DF56B, 0f, glow = 0.75f + 0.25f * sin(drift / 2.4).toFloat())

        val hinge = -style.back + 0.05f
        Matrix.translateM(model, 0, 0f, style.split, hinge)
        Matrix.rotateM(model, 0, -LID_ANGLE * lid, 1f, 0f, 0f)
        Matrix.translateM(model, 0, 0f, -style.split, -hinge)
        paint(parts.lid, look.shell, look.metallic)
        paint(parts.lidLiner, look.liner, 0f)

        // Shut inside, the buds can't be seen.
        if (lid > 0.02f || out > 0f) {
            bud(parts, look, left, mirror = 1f, bob = sin(drift / 3.1).toFloat())
            bud(parts, look, right, mirror = -1f, bob = sin(drift / 3.7 + 1.6).toFloat())
        }
        val error = GLES20.glGetError()
        check(error == GLES20.GL_NO_ERROR) { "GL error $error" }
    }

    /** [out] moves the bud from its hollow up to its place in the air, clearing the lid on the way. */
    private fun bud(parts: Shapes, look: Look, out: Float, mirror: Float, bob: Float) {
        val style = look.style
        val leftSide = mirror > 0
        val x = -0.5f + out * 0.02f
        val y = style.restY + out * (style.split - style.restY + (if (leftSide) 0.98f else 1.18f) + 0.035f * bob)
        val z = style.restZ + out * ((if (leftSide) 0.5f else 0.3f) - style.restZ)
        root.copyInto(model)
        Matrix.scaleM(model, 0, mirror, 1f, 1f)
        Matrix.translateM(model, 0, x, y, z)
        Matrix.rotateM(model, 0, out * (-16f + 3f * bob), 0f, 0f, 1f)
        Matrix.rotateM(model, 0, out * (24f + 10f * bob), 0f, 1f, 0f)
        Matrix.rotateM(model, 0, if (style.liesFlat) -90f * (1 - out) else 0f, 1f, 0f, 0f)
        paint(parts.bud, look.bud, look.metallic * 0.6f)
        paint(parts.stem, look.stem, maxOf(look.metallic, if (look.stem != look.bud) 0.7f else 0f))
        paint(parts.tip, soften(look.bud), 0f, gloss = 0.25f)
        paint(parts.vent, 0x151515, 0f)
    }

    private fun paint(mesh: Mesh, color: Int, metallic: Float, gloss: Float = 1f, glow: Float = 0f) {
        val on = uploaded.getOrPut(mesh) { upload(mesh) }
        Matrix.multiplyMM(combined, 0, camera, 0, model, 0)
        GLES20.glUniformMatrix4fv(uniform("uCombined"), 1, false, combined, 0)
        GLES20.glUniformMatrix4fv(uniform("uModel"), 1, false, model, 0)
        GLES20.glUniform3f(uniform("uColor"), linear(color shr 16), linear(color shr 8), linear(color))
        GLES20.glUniform3f(uniform("uFinish"), metallic, gloss, glow)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, on.vertices)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, on.indices)
        var offset = 0
        for ((index, size) in ATTRIBUTES.withIndex()) {
            GLES20.glEnableVertexAttribArray(index)
            GLES20.glVertexAttribPointer(index, size, GLES20.GL_FLOAT, false, Mesh.STRIDE * 4, offset)
            offset += size * 4
        }
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, on.count, GLES20.GL_UNSIGNED_SHORT, 0)
    }

    private fun shadow(style: CaseStyle) {
        root.copyInto(model)
        Matrix.translateM(model, 0, 0f, -style.height - 0.01f, 0f)
        Matrix.scaleM(model, 0, 1.45f, 1f, style.back + 0.5f)
        Matrix.multiplyMM(combined, 0, camera, 0, model, 0)
        GLES20.glUseProgram(shadowProgram)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(shadowProgram, "uCombined"), 1, false, combined, 0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, shadowQuad)
        for (index in 1 until ATTRIBUTES.size) GLES20.glDisableVertexAttribArray(index)
        GLES20.glEnableVertexAttribArray(0)
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, 0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun upload(mesh: Mesh) = Uploaded(
        buffer(GLES20.GL_ARRAY_BUFFER, mesh.vertices.size * 4) { it.asFloatBuffer().put(mesh.vertices) },
        buffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, mesh.indices.size * 2) { it.asShortBuffer().put(mesh.indices) },
        mesh.indices.size,
    )

    private fun buffer(kind: Int, bytes: Int, fill: (ByteBuffer) -> Unit): Int {
        val id = IntArray(1)
        GLES20.glGenBuffers(1, id, 0)
        GLES20.glBindBuffer(kind, id[0])
        val data = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder()).also(fill)
        GLES20.glBufferData(kind, bytes, data, GLES20.GL_STATIC_DRAW)
        return id[0]
    }

    private val locations = HashMap<String, Int>()
    private fun uniform(name: String) = locations.getOrPut(name) { GLES20.glGetUniformLocation(program, name) }

    private fun link(vertex: String, fragment: String): Int {
        val id = GLES20.glCreateProgram()
        for ((kind, source) in listOf(GLES20.GL_VERTEX_SHADER to vertex, GLES20.GL_FRAGMENT_SHADER to fragment)) {
            val shader = GLES20.glCreateShader(kind)
            GLES20.glShaderSource(shader, source)
            GLES20.glCompileShader(shader)
            GLES20.glAttachShader(id, shader)
            val ok = IntArray(1)
            GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, ok, 0)
            check(ok[0] != 0) { GLES20.glGetShaderInfoLog(shader) }
        }
        listOf("aPosition", "aNormal", "aOpen").forEachIndexed { index, name -> GLES20.glBindAttribLocation(id, index, name) }
        GLES20.glLinkProgram(id)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(id, GLES20.GL_LINK_STATUS, ok, 0)
        check(ok[0] != 0) { GLES20.glGetProgramInfoLog(id) }
        return id
    }

    private fun linear(channel: Int) = ((channel and 0xFF) / 255f).pow(2.2f)

    /** Silicone tips: a little lighter on dark buds and darker on light ones. */
    private fun soften(color: Int): Int {
        fun mix(shift: Int): Int {
            val c = color shr shift and 0xFF
            return (c + (if (c > 120) -28 else 22)).coerceIn(0, 255) shl shift
        }
        return mix(16) or mix(8) or mix(0)
    }

    private companion object {
        const val FOV = 26f
        const val HALF_FOV_TAN = 0.2309f
        const val LID_ANGLE = 98f
        val ATTRIBUTES = intArrayOf(3, 3, 1)

        const val VERTEX = """
            uniform mat4 uCombined;
            uniform mat4 uModel;
            attribute vec3 aPosition;
            attribute vec3 aNormal;
            attribute float aOpen;
            varying vec3 vPosition;
            varying vec3 vNormal;
            varying float vOpen;
            void main() {
                vPosition = (uModel * vec4(aPosition, 1.0)).xyz;
                vNormal = (uModel * vec4(aNormal, 0.0)).xyz;
                vOpen = aOpen;
                gl_Position = uCombined * vec4(aPosition, 1.0);
            }"""

        // A studio: bright ceiling, a big soft lamp up front, a strip light on each side.
        const val FRAGMENT = """
            precision highp float;
            uniform vec3 uEye;
            uniform vec3 uColor;
            uniform vec3 uFinish; // metallic, gloss, glow
            varying vec3 vPosition;
            varying vec3 vNormal;
            varying float vOpen;
            float studio(vec3 r) {
                float room = mix(0.06, 0.62, smoothstep(-0.55, 0.8, r.y));
                float lamp = smoothstep(0.80, 0.97, dot(r, normalize(vec3(-0.45, 0.75, 0.62))));
                float right = smoothstep(0.86, 0.97, dot(normalize(vec3(r.x, r.y * 0.35, r.z)), normalize(vec3(0.93, 0.0, 0.36))));
                float left = smoothstep(0.90, 0.98, dot(normalize(vec3(r.x, r.y * 0.35, r.z)), normalize(vec3(-0.96, 0.0, 0.15))));
                return room + 2.2 * lamp + 0.9 * right + 0.6 * left;
            }
            void main() {
                vec3 n = normalize(vNormal);
                vec3 v = normalize(uEye - vPosition);
                if (dot(n, v) < 0.0) n = -n;
                float key = max(dot(n, normalize(vec3(-0.45, 0.75, 0.62))), 0.0);
                float fill = max(dot(n, normalize(vec3(0.7, 0.1, 0.6))), 0.0);
                float sky = 0.5 + 0.5 * n.y;
                float light = (0.30 + 0.28 * sky + 0.62 * key + 0.20 * fill) * vOpen;
                float edge = pow(1.0 - max(dot(n, v), 0.0), 5.0);
                float shine = studio(reflect(-v, n)) * mix(0.4, 1.0, vOpen) * uFinish.y;
                vec3 plastic = uColor * light + shine * (0.035 + 0.30 * edge);
                vec3 metal = uColor * (0.25 * light + 1.9 * shine) + shine * 0.25 * edge;
                vec3 c = mix(plastic, metal, uFinish.x) + uColor * uFinish.z;
                c = c * (1.0 + c * 0.12) / (1.0 + c * 0.32);
                gl_FragColor = vec4(pow(c, vec3(1.0 / 2.2)), 1.0);
            }"""

        const val SHADOW_VERTEX = """
            uniform mat4 uCombined;
            attribute vec2 aPosition;
            varying vec2 vAt;
            void main() {
                vAt = aPosition;
                gl_Position = uCombined * vec4(aPosition.x, 0.0, aPosition.y, 1.0);
            }"""

        const val SHADOW_FRAGMENT = """
            precision mediump float;
            varying vec2 vAt;
            void main() {
                float d = clamp(1.0 - length(vAt), 0.0, 1.0);
                gl_FragColor = vec4(0.0, 0.0, 0.0, 0.42 * d * d * (3.0 - 2.0 * d));
            }"""
    }
}
