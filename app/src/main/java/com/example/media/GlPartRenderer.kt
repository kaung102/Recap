package com.example.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.Surface
import com.example.ui.theme.MyanmarSubtitleFont
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicBoolean

data class GlPartResult(
    val outputFile: File,
    val width: Int,
    val height: Int,
    val durationUs: Long,
    val frameCount: Int,
)

data class SourceVideoSpecs(
    val displayWidth: Int,
    val displayHeight: Int,
    val rotationDegrees: Int,
    val frameRate: Int,
    val mimeType: String,
    val videoTrackIndex: Int,
    val mediaFormat: MediaFormat,
)

/**
 * App-owned on-device OpenGL ES 2.0 / EGL14 video part renderer.
 *
 * For each timeline segment, decodes source frames via [MediaExtractor] + [MediaCodec] onto a
 * [SurfaceTexture], applies [LookSpec] (aspect ratio, blurred background fill, zoom, horizontal
 * mirror), [BurnIn] (Burmese subtitle bitmap anchored safely above bottom edge), and [OverlaySpec]
 * (logo image + watermark text), and encodes directly into an H.264/HEVC video-only MP4 part via
 * [MediaCodec] input Surface + [MediaMuxer].
 */
class GlPartRenderer(private val context: Context) {

    companion object {
        private const val EGL_RECORDABLE_ANDROID = 0x3142
        private const val TIMEOUT_US = 10_000L
        private const val MAX_IDLE_POLLS = 600
        const val DEFAULT_IFRAME_INTERVAL_SEC = 1

        fun inspectSourceVideo(sourceFile: File): SourceVideoSpecs {
            val retriever = MediaMetadataRetriever()
            var rotation = 0
            var rawW = 0
            var rawH = 0
            try {
                retriever.setDataSource(sourceFile.absolutePath)
                rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                    ?.toIntOrNull() ?: 0
                rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                    ?.toIntOrNull() ?: 0
                rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                    ?.toIntOrNull() ?: 0
            } finally {
                runCatching { retriever.release() }
            }

            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(sourceFile.absolutePath)
                var videoTrack = -1
                var format: MediaFormat? = null
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("video/")) {
                        videoTrack = i
                        format = fmt
                        break
                    }
                }
                require(videoTrack >= 0 && format != null) {
                    "Source file contains no video track: ${sourceFile.name}"
                }
                if (rawW <= 0) rawW = format.getIntOrDefault(MediaFormat.KEY_WIDTH, 1280)
                if (rawH <= 0) rawH = format.getIntOrDefault(MediaFormat.KEY_HEIGHT, 720)
                if (rotation == 0 && format.containsKey(MediaFormat.KEY_ROTATION)) {
                    rotation = format.getInteger(MediaFormat.KEY_ROTATION)
                }
                val fps = format.getIntOrDefault(MediaFormat.KEY_FRAME_RATE, 30).coerceIn(15, 60)
                val (dispW, dispH) = RenderPipelineMath.applyRotation(rawW, rawH, rotation)
                return SourceVideoSpecs(
                    displayWidth = dispW,
                    displayHeight = dispH,
                    rotationDegrees = rotation,
                    frameRate = fps,
                    mimeType = format.getString(MediaFormat.KEY_MIME).orEmpty(),
                    videoTrackIndex = videoTrack,
                    mediaFormat = format,
                )
            } finally {
                runCatching { extractor.release() }
            }
        }

        private fun MediaFormat.getIntOrDefault(key: String, defaultValue: Int): Int {
            return if (containsKey(key)) runCatching { getInteger(key) }.getOrDefault(defaultValue) else defaultValue
        }

        fun renderSubtitleBitmap(
            text: String,
            typeface: Typeface,
            burnIn: BurnIn,
            canvasWidth: Int = SubtitleOverlayHelper.CANVAS_WIDTH,
            canvasHeight: Int = SubtitleOverlayHelper.CANVAS_HEIGHT,
        ): Bitmap {
            val bitmap = Bitmap.createBitmap(canvasWidth, canvasHeight, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.TRANSPARENT)

            val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = burnIn.fontSizePx.coerceIn(24f, 68f)
                this.typeface = typeface
                val shadowRadius = if (burnIn.showBackdrop) 4f else 7f
                setShadowLayer(shadowRadius, 0f, 2f, Color.argb(235, 0, 0, 0))
            }

            val maxTextWidth = (canvasWidth * 0.88f).toInt()
            val staticLayout = StaticLayout.Builder
                .obtain(text, 0, text.length, textPaint, maxTextWidth)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setLineSpacing(10f, 1.18f)
                .setIncludePad(true)
                .setMaxLines(3)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build()

            val textHeight = staticLayout.height.toFloat()
            var maxLineWidth = 0f
            for (i in 0 until staticLayout.lineCount) {
                maxLineWidth = maxOf(maxLineWidth, staticLayout.getLineWidth(i))
            }

            val padX = 32f
            val padY = 20f
            val bottomPadding = 10f
            val boxWidth = (maxLineWidth + padX * 2).coerceAtMost(canvasWidth * 0.94f)
            val boxLeft = (canvasWidth - boxWidth) / 2f
            val boxBottom = canvasHeight - bottomPadding
            val boxTop = (boxBottom - textHeight - padY * 2).coerceAtLeast(8f)

            if (burnIn.showBackdrop) {
                val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(190, 12, 12, 16)
                }
                canvas.drawRoundRect(
                    RectF(boxLeft, boxTop, boxLeft + boxWidth, boxBottom),
                    20f,
                    20f,
                    bgPaint,
                )
            }

            canvas.save()
            canvas.translate((canvasWidth - maxTextWidth) / 2f, boxTop + padY)
            staticLayout.draw(canvas)
            canvas.restore()

            return bitmap
        }

        fun renderWatermarkBitmap(text: String, alpha: Float): Bitmap {
            val clean = text.trim()
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb((alpha.coerceIn(0.15f, 1f) * 255).toInt(), 255, 255, 255)
                textSize = 40f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                setShadowLayer(4f, 0f, 2f, Color.argb((alpha.coerceIn(0.15f, 1f) * 200).toInt(), 0, 0, 0))
            }
            val padX = 22
            val padY = 14
            val w = (paint.measureText(clean) + padX * 2).toInt().coerceIn(80, 720)
            val fm = paint.fontMetrics
            val h = ((fm.descent - fm.ascent) + padY * 2).toInt().coerceIn(48, 140)
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.TRANSPARENT)
            canvas.drawText(clean, padX.toFloat(), padY - fm.ascent, paint)
            return bitmap
        }
    }

    /**
     * Renders one clip part into [outputPartFile] (video-only MP4 with H.264/HEVC).
     */
    fun renderPart(
        sourceFile: File,
        sourceSpecs: SourceVideoSpecs,
        outputDims: OutputDimensions,
        videoStartMs: Long,
        videoEndMs: Long,
        speedFactor: Float,
        subtitleText: String,
        settings: RenderSettings,
        burnIn: BurnIn,
        overlay: OverlaySpec,
        look: LookSpec,
        outputPartFile: File,
        cachedLogoBitmap: Bitmap? = null,
        cachedWatermarkBitmap: Bitmap? = null,
        subtitleTypeface: Typeface = MyanmarSubtitleFont.byId(burnIn.fontId).resolveTypeface(context),
        isCancelled: AtomicBoolean = AtomicBoolean(false),
    ): GlPartResult {
        outputPartFile.parentFile?.mkdirs()
        if (outputPartFile.exists()) outputPartFile.delete()

        val clipStartUs = (videoStartMs * 1000L).coerceAtLeast(0L)
        val clipEndUs = (videoEndMs * 1000L).coerceAtLeast(clipStartUs + 300_000L)
        val targetFps = settings.targetFps.coerceIn(24, 60)

        val codecInfo = HardwareCodecHelper.inspectDeviceEncoders()
        val useHevc = settings.preferHevc && codecInfo.hevcEncoderName != null
        val outMime = if (useHevc) MediaFormat.MIMETYPE_VIDEO_HEVC else MediaFormat.MIMETYPE_VIDEO_AVC

        val encFormat = MediaFormat.createVideoFormat(outMime, outputDims.width, outputDims.height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, outputDims.bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, targetFps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, DEFAULT_IFRAME_INTERVAL_SEC)
        }

        val encoder = MediaCodec.createEncoderByType(outMime)
        var eglSurface: EglCodecSurface? = null
        var textureSurface: GlOutputTextureSurface? = null
        var glScene: GlPartScene? = null
        var decoder: MediaCodec? = null
        var extractor: MediaExtractor? = null
        var muxer: MediaMuxer? = null
        var subtitleBitmap: Bitmap? = null

        var muxerTrack = -1
        var muxerStarted = false
        var frameCount = 0
        var lastPtsUs = -1L

        try {
            encoder.configure(encFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val inputSurface = encoder.createInputSurface()
            encoder.start()

            eglSurface = EglCodecSurface(inputSurface)
            eglSurface.makeCurrent()

            glScene = GlPartScene()
            glScene.init()

            val oesTexId = glScene.createOesTexture()
            textureSurface = GlOutputTextureSurface(oesTexId)

            if (burnIn.enabled && subtitleText.isNotBlank()) {
                subtitleBitmap = renderSubtitleBitmap(
                    text = subtitleText,
                    typeface = subtitleTypeface,
                    burnIn = burnIn,
                )
            }
            glScene.uploadOverlays(
                subtitleBitmap = subtitleBitmap,
                logoBitmap = if (overlay.hasLogo) cachedLogoBitmap else null,
                watermarkBitmap = if (overlay.hasWatermark) cachedWatermarkBitmap else null,
            )

            extractor = MediaExtractor().apply {
                setDataSource(sourceFile.absolutePath)
                selectTrack(sourceSpecs.videoTrackIndex)
                seekTo(clipStartUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }

            decoder = MediaCodec.createDecoderByType(sourceSpecs.mimeType).apply {
                configure(sourceSpecs.mediaFormat, textureSurface.surface, null, 0)
                start()
            }

            muxer = MediaMuxer(outputPartFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            val scales = RenderPipelineMath.computeViewportScales(
                sourceWidth = sourceSpecs.displayWidth,
                sourceHeight = sourceSpecs.displayHeight,
                outputWidth = outputDims.width,
                outputHeight = outputDims.height,
                zoom = look.safeZoom,
            )
            val drawBlurredBg = RenderPipelineMath.needsAspectFill(
                sourceWidth = sourceSpecs.displayWidth,
                sourceHeight = sourceSpecs.displayHeight,
                outputWidth = outputDims.width,
                outputHeight = outputDims.height,
                zoom = look.safeZoom,
            )

            var inputDone = false
            var decoderDone = false
            var encoderDone = false
            var idlePolls = 0

            val drainEncoder = { endOfStream: Boolean ->
                if (endOfStream) {
                    encoder.signalEndOfInputStream()
                }
                var done = false
                while (!done) {
                    val outIdx = encoder.dequeueOutputBuffer(encInfo, if (endOfStream) TIMEOUT_US else 0L)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!endOfStream) done = true
                            else {
                                idlePolls++
                                if (idlePolls > MAX_IDLE_POLLS) done = true
                            }
                        }
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (!muxerStarted) {
                                muxerTrack = muxer.addTrack(encoder.outputFormat)
                                muxer.start()
                                muxerStarted = true
                            }
                        }
                        outIdx >= 0 -> {
                            idlePolls = 0
                            val encodedBuf = encoder.getOutputBuffer(outIdx)
                            if (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                                encInfo.size = 0
                            }
                            if (encInfo.size > 0 && muxerStarted && encodedBuf != null) {
                                encodedBuf.position(encInfo.offset)
                                encodedBuf.limit(encInfo.offset + encInfo.size)
                                muxer.writeSampleData(muxerTrack, encodedBuf, encInfo)
                            }
                            encoder.releaseOutputBuffer(outIdx, false)
                            if (encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                                encoderDone = true
                                done = true
                            }
                        }
                        else -> done = true
                    }
                }
            }

            while (!encoderDone) {
                if (isCancelled.get()) {
                    throw InterruptedException("Render cancelled")
                }

                if (!inputDone) {
                    val inIdx = decoder.dequeueInputBuffer(TIMEOUT_US)
                    if (inIdx >= 0) {
                        val inBuf = decoder.getInputBuffer(inIdx)
                        val sampleSize = if (inBuf != null) extractor.readSampleData(inBuf, 0) else -1
                        val sampleTimeUs = extractor.sampleTime
                        if (sampleSize < 0 || sampleTimeUs > clipEndUs) {
                            decoder.queueInputBuffer(
                                inIdx,
                                0,
                                0,
                                0L,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                            )
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(inIdx, 0, sampleSize, sampleTimeUs, 0)
                            extractor.advance()
                        }
                    }
                }

                if (!decoderDone) {
                    val outIdx = decoder.dequeueOutputBuffer(decInfo, TIMEOUT_US)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            // Continue draining encoder
                        }
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            // SurfaceTexture handles format change internally
                        }
                        outIdx >= 0 -> {
                            val isEos = decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                            val inRange = decInfo.size > 0 && decInfo.presentationTimeUs >= clipStartUs
                            decoder.releaseOutputBuffer(outIdx, inRange)

                            if (inRange) {
                                if (textureSurface.awaitNewImage(timeoutMs = 2_000L)) {
                                    val stMatrix = textureSurface.getTransformMatrix()
                                    val rawPtsUs = RenderPipelineMath.computePartTimestampUs(
                                        sampleTimeUs = decInfo.presentationTimeUs,
                                        clipStartUs = clipStartUs,
                                        speedFactor = speedFactor,
                                    )
                                    val monotonicPtsUs = if (rawPtsUs <= lastPtsUs) {
                                        lastPtsUs + (1_000_000L / targetFps)
                                    } else {
                                        rawPtsUs
                                    }
                                    lastPtsUs = monotonicPtsUs

                                    glScene.drawFrame(
                                        stMatrix = stMatrix,
                                        outputWidth = outputDims.width,
                                        outputHeight = outputDims.height,
                                        scales = scales,
                                        drawBlurredBackground = drawBlurredBg,
                                        blurStrength = look.safeBlur,
                                        mirrorHorizontal = look.mirrorHorizontal,
                                        burnIn = burnIn,
                                        overlay = overlay,
                                        subtitleDims = subtitleBitmap?.let { it.width to it.height },
                                        logoDims = cachedLogoBitmap?.takeIf { overlay.hasLogo }?.let { it.width to it.height },
                                        watermarkDims = cachedWatermarkBitmap?.takeIf { overlay.hasWatermark }?.let { it.width to it.height },
                                    )
                                    eglSurface.setPresentationTime(monotonicPtsUs * 1000L)
                                    eglSurface.swapBuffers()
                                    frameCount++
                                }
                            }

                            if (isEos) {
                                decoderDone = true
                                drainEncoder(true)
                            }
                        }
                    }
                }

                if (!encoderDone) {
                    drainEncoder(false)
                    if (decoderDone && idlePolls > MAX_IDLE_POLLS) {
                        encoderDone = true
                    }
                }
            }

            if (!muxerStarted || frameCount == 0) {
                error("GlPartRenderer produced 0 frames for clip ${videoStartMs}ms-${videoEndMs}ms")
            }

            val finalDurationUs = (lastPtsUs + (1_000_000L / targetFps)).coerceAtLeast(100_000L)
            return GlPartResult(
                outputFile = outputPartFile,
                width = outputDims.width,
                height = outputDims.height,
                durationUs = finalDurationUs,
                frameCount = frameCount,
            )
        } finally {
            subtitleBitmap?.recycle()
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { extractor?.release() }
            runCatching { textureSurface?.release() }
            runCatching { glScene?.release() }
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
            runCatching { eglSurface?.release() }
            runCatching {
                if (muxerStarted) muxer?.stop()
                muxer?.release()
            }
        }
    }
}

/**
 * EGL14 offscreen window surface bound to MediaCodec's encoder input Surface.
 */
private class EglCodecSurface(private val surface: Surface) {
    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE

    init {
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        require(eglDisplay !== EGL14.EGL_NO_DISPLAY) { "Unable to get EGL14 display" }
        val version = IntArray(2)
        require(EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) {
            "Unable to initialize EGL14"
        }

        val attribList = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            0x3142, 1, // EGL_RECORDABLE_ANDROID
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        require(EGL14.eglChooseConfig(eglDisplay, attribList, 0, configs, 0, configs.size, numConfigs, 0)) {
            "Unable to find RGB8888+recordable EGL config"
        }

        val contextAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
        eglContext = EGL14.eglCreateContext(eglDisplay, configs[0], EGL14.EGL_NO_CONTEXT, contextAttribs, 0)
        check(eglContext !== EGL14.EGL_NO_CONTEXT) { "Failed to create EGL context" }

        val surfaceAttribs = intArrayOf(EGL14.EGL_NONE)
        eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, configs[0], surface, surfaceAttribs, 0)
        check(eglSurface !== EGL14.EGL_NO_SURFACE) { "Failed to create EGL window surface" }
    }

    fun makeCurrent() {
        check(EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
            "eglMakeCurrent failed"
        }
    }

    fun setPresentationTime(nsecs: Long) {
        EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, nsecs)
    }

    fun swapBuffers(): Boolean = EGL14.eglSwapBuffers(eglDisplay, eglSurface)

    fun release() {
        if (eglDisplay !== EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(eglDisplay, eglSurface)
            EGL14.eglDestroyContext(eglDisplay, eglContext)
            EGL14.eglReleaseThread()
            EGL14.eglTerminate(eglDisplay)
        }
        surface.release()
        eglDisplay = EGL14.EGL_NO_DISPLAY
        eglContext = EGL14.EGL_NO_CONTEXT
        eglSurface = EGL14.EGL_NO_SURFACE
    }
}

/**
 * Dedicated HandlerThread-backed SurfaceTexture so MediaCodec decoder frames arrive reliably
 * without deadlocking the rendering thread.
 */
private class GlOutputTextureSurface(textureId: Int) : SurfaceTexture.OnFrameAvailableListener {
    private val frameSync = Object()
    private var frameAvailable = false
    private val handlerThread = HandlerThread("GlPartSurfaceThread").apply { start() }
    private val handler = Handler(handlerThread.looper)
    val surfaceTexture = SurfaceTexture(textureId)
    val surface = Surface(surfaceTexture)
    private val stMatrix = FloatArray(16)

    init {
        surfaceTexture.setOnFrameAvailableListener(this, handler)
    }

    override fun onFrameAvailable(st: SurfaceTexture?) {
        synchronized(frameSync) {
            frameAvailable = true
            frameSync.notifyAll()
        }
    }

    fun awaitNewImage(timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        synchronized(frameSync) {
            while (!frameAvailable) {
                val waitMs = deadline - System.currentTimeMillis()
                if (waitMs <= 0L) return false
                frameSync.wait(waitMs)
            }
            frameAvailable = false
        }
        surfaceTexture.updateTexImage()
        return true
    }

    fun getTransformMatrix(): FloatArray {
        Matrix.setIdentityM(stMatrix, 0)
        surfaceTexture.getTransformMatrix(stMatrix)
        return stMatrix
    }

    fun release() {
        runCatching { surface.release() }
        runCatching { surfaceTexture.release() }
        runCatching { handlerThread.quitSafely() }
    }
}

/**
 * OpenGL ES 2.0 shader scene for video frame transformations (aspect-ratio fill, blur, zoom,
 * mirror) plus alpha-blended 2D overlay quads (subtitles, logo, watermark).
 */
private class GlPartScene {
    private var videoProgram = 0
    private var overlayProgram = 0
    private var oesTextureId = 0
    private var subtitleTexId = 0
    private var logoTexId = 0
    private var watermarkTexId = 0

    // Video uniforms & attrs
    private var vPosLoc = 0
    private var vTexLoc = 0
    private var vStMatrixLoc = 0
    private var vScaleLoc = 0
    private var vMirrorLoc = 0
    private var vBlurLoc = 0
    private var vDimLoc = 0
    private var vClipBoundsLoc = 0

    // Overlay uniforms & attrs
    private var oPosLoc = 0
    private var oTexLoc = 0
    private var oAlphaLoc = 0

    private val quadVertices: FloatBuffer = floatBufferOf(
        -1f, -1f,
        1f, -1f,
        -1f, 1f,
        1f, 1f,
    )
    private val videoTexCoords: FloatBuffer = floatBufferOf(
        0f, 0f,
        1f, 0f,
        0f, 1f,
        1f, 1f,
    )
    // Android Bitmap top row is row 0 -> map top NDC y to v = 0, bottom NDC y to v = 1
    private val overlayTexCoords: FloatBuffer = floatBufferOf(
        0f, 1f,
        1f, 1f,
        0f, 0f,
        1f, 0f,
    )

    private val overlayVertexData = FloatArray(8)
    private val overlayVertexBuffer: FloatBuffer = ByteBuffer.allocateDirect(8 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()

    fun init() {
        videoProgram = createProgram(VERTEX_SHADER, VIDEO_FRAGMENT_SHADER)
        vPosLoc = GLES20.glGetAttribLocation(videoProgram, "aPosition")
        vTexLoc = GLES20.glGetAttribLocation(videoProgram, "aTexCoord")
        vStMatrixLoc = GLES20.glGetUniformLocation(videoProgram, "uSTMatrix")
        vScaleLoc = GLES20.glGetUniformLocation(videoProgram, "uScale")
        vMirrorLoc = GLES20.glGetUniformLocation(videoProgram, "uMirror")
        vBlurLoc = GLES20.glGetUniformLocation(videoProgram, "uBlurStrength")
        vDimLoc = GLES20.glGetUniformLocation(videoProgram, "uDim")
        vClipBoundsLoc = GLES20.glGetUniformLocation(videoProgram, "uClipBounds")

        overlayProgram = createProgram(OVERLAY_VERTEX_SHADER, OVERLAY_FRAGMENT_SHADER)
        oPosLoc = GLES20.glGetAttribLocation(overlayProgram, "aPosition")
        oTexLoc = GLES20.glGetAttribLocation(overlayProgram, "aTexCoord")
        oAlphaLoc = GLES20.glGetUniformLocation(overlayProgram, "uAlpha")
    }

    fun createOesTexture(): Int {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        oesTextureId = ids[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId)
        GLES20.glTexParameterf(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR.toFloat())
        GLES20.glTexParameterf(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR.toFloat())
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        return oesTextureId
    }

    fun uploadOverlays(
        subtitleBitmap: Bitmap?,
        logoBitmap: Bitmap?,
        watermarkBitmap: Bitmap?,
    ) {
        if (subtitleBitmap != null) subtitleTexId = uploadBitmapTexture(subtitleBitmap)
        if (logoBitmap != null) logoTexId = uploadBitmapTexture(logoBitmap)
        if (watermarkBitmap != null) watermarkTexId = uploadBitmapTexture(watermarkBitmap)
    }

    private fun uploadBitmapTexture(bitmap: Bitmap): Int {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        val texId = ids[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        return texId
    }

    fun drawFrame(
        stMatrix: FloatArray,
        outputWidth: Int,
        outputHeight: Int,
        scales: GlViewportScales,
        drawBlurredBackground: Boolean,
        blurStrength: Float,
        mirrorHorizontal: Boolean,
        burnIn: BurnIn,
        overlay: OverlaySpec,
        subtitleDims: Pair<Int, Int>?,
        logoDims: Pair<Int, Int>?,
        watermarkDims: Pair<Int, Int>?,
    ) {
        GLES20.glViewport(0, 0, outputWidth, outputHeight)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glDisable(GLES20.GL_BLEND)

        GLES20.glUseProgram(videoProgram)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId)
        GLES20.glUniformMatrix4fv(vStMatrixLoc, 1, false, stMatrix, 0)
        GLES20.glUniform1f(vMirrorLoc, if (mirrorHorizontal) 1f else 0f)

        quadVertices.position(0)
        GLES20.glEnableVertexAttribArray(vPosLoc)
        GLES20.glVertexAttribPointer(vPosLoc, 2, GLES20.GL_FLOAT, false, 0, quadVertices)

        videoTexCoords.position(0)
        GLES20.glEnableVertexAttribArray(vTexLoc)
        GLES20.glVertexAttribPointer(vTexLoc, 2, GLES20.GL_FLOAT, false, 0, videoTexCoords)

        // Pass 1: Blurred cover background when aspect ratios differ (pillarbox / letterbox fill)
        if (drawBlurredBackground) {
            GLES20.glUniform2f(vScaleLoc, scales.bgScaleX, scales.bgScaleY)
            GLES20.glUniform1f(vBlurLoc, blurStrength.coerceIn(0f, 1f))
            GLES20.glUniform1f(vDimLoc, if (blurStrength > 0.02f) 0.65f else 0.35f)
            GLES20.glUniform1f(vClipBoundsLoc, 0f)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }

        // Pass 2: Crisp foreground frame (contain + zoom + optional mirror)
        GLES20.glUniform2f(vScaleLoc, scales.fgScaleX, scales.fgScaleY)
        GLES20.glUniform1f(vBlurLoc, 0f)
        GLES20.glUniform1f(vDimLoc, 1.0f)
        GLES20.glUniform1f(vClipBoundsLoc, if (drawBlurredBackground) 1f else 0f)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        // Pass 3: 2D RGBA overlays (logo, watermark, burned-in Myanmar subtitle)
        if (logoTexId != 0 || watermarkTexId != 0 || subtitleTexId != 0) {
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            GLES20.glUseProgram(overlayProgram)

            overlayTexCoords.position(0)
            GLES20.glEnableVertexAttribArray(oTexLoc)
            GLES20.glVertexAttribPointer(oTexLoc, 2, GLES20.GL_FLOAT, false, 0, overlayTexCoords)

            if (logoTexId != 0 && logoDims != null) {
                val rect = computeCornerRect(
                    outputWidth = outputWidth,
                    outputHeight = outputHeight,
                    bitmapW = logoDims.first,
                    bitmapH = logoDims.second,
                    targetWidthFraction = overlay.logoScale.coerceIn(0.08f, 0.35f),
                    corner = overlay.logoCorner,
                )
                drawOverlayQuad(logoTexId, rect, overlay.logoAlpha.coerceIn(0.15f, 1f))
            }

            if (watermarkTexId != 0 && watermarkDims != null) {
                val targetWFrac = (watermarkDims.first.toFloat() / outputWidth.coerceAtLeast(1) * 0.85f)
                    .coerceIn(0.14f, 0.42f)
                val rect = computeCornerRect(
                    outputWidth = outputWidth,
                    outputHeight = outputHeight,
                    bitmapW = watermarkDims.first,
                    bitmapH = watermarkDims.second,
                    targetWidthFraction = targetWFrac,
                    corner = overlay.watermarkCorner,
                )
                drawOverlayQuad(watermarkTexId, rect, 1.0f)
            }

            if (subtitleTexId != 0 && subtitleDims != null) {
                val rect = RenderPipelineMath.computeSubtitleNdcRect(
                    outputWidth = outputWidth,
                    outputHeight = outputHeight,
                    bitmapWidth = subtitleDims.first,
                    bitmapHeight = subtitleDims.second,
                    bottomMarginFraction = burnIn.bottomMarginFraction,
                )
                drawOverlayQuad(subtitleTexId, rect, 1.0f)
            }

            GLES20.glDisable(GLES20.GL_BLEND)
        }
    }

    private fun computeCornerRect(
        outputWidth: Int,
        outputHeight: Int,
        bitmapW: Int,
        bitmapH: Int,
        targetWidthFraction: Float,
        corner: OverlayCorner,
    ): FloatArray {
        val marginNdcX = 0.06f
        val marginNdcY = 0.08f
        val drawW = outputWidth * targetWidthFraction
        val scale = drawW / bitmapW.coerceAtLeast(1).toFloat()
        val drawH = bitmapH * scale
        val widthNdc = (drawW * 2f / outputWidth.coerceAtLeast(1).toFloat()).coerceIn(0.08f, 0.9f)
        val heightNdc = (drawH * 2f / outputHeight.coerceAtLeast(1).toFloat()).coerceIn(0.04f, 0.6f)

        val (left, right) = when (corner) {
            OverlayCorner.TOP_LEFT, OverlayCorner.BOTTOM_LEFT ->
                (-1f + marginNdcX) to (-1f + marginNdcX + widthNdc)
            OverlayCorner.TOP_RIGHT, OverlayCorner.BOTTOM_RIGHT ->
                (1f - marginNdcX - widthNdc) to (1f - marginNdcX)
        }
        val (bottom, top) = when (corner) {
            OverlayCorner.TOP_LEFT, OverlayCorner.TOP_RIGHT ->
                (1f - marginNdcY - heightNdc) to (1f - marginNdcY)
            OverlayCorner.BOTTOM_LEFT, OverlayCorner.BOTTOM_RIGHT ->
                (-1f + 0.14f) to (-1f + 0.14f + heightNdc)
        }
        return floatArrayOf(left, bottom, right, top)
    }

    private fun drawOverlayQuad(textureId: Int, rect: FloatArray, alpha: Float) {
        val l = rect[0]
        val b = rect[1]
        val r = rect[2]
        val t = rect[3]
        overlayVertexData[0] = l; overlayVertexData[1] = b
        overlayVertexData[2] = r; overlayVertexData[3] = b
        overlayVertexData[4] = l; overlayVertexData[5] = t
        overlayVertexData[6] = r; overlayVertexData[7] = t
        overlayVertexBuffer.position(0)
        overlayVertexBuffer.put(overlayVertexData)
        overlayVertexBuffer.position(0)

        GLES20.glEnableVertexAttribArray(oPosLoc)
        GLES20.glVertexAttribPointer(oPosLoc, 2, GLES20.GL_FLOAT, false, 0, overlayVertexBuffer)
        GLES20.glUniform1f(oAlphaLoc, alpha)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    fun release() {
        val texIds = intArrayOf(oesTextureId, subtitleTexId, logoTexId, watermarkTexId)
            .filter { it != 0 }.toIntArray()
        if (texIds.isNotEmpty()) GLES20.glDeleteTextures(texIds.size, texIds, 0)
        if (videoProgram != 0) GLES20.glDeleteProgram(videoProgram)
        if (overlayProgram != 0) GLES20.glDeleteProgram(overlayProgram)
    }

    private fun createProgram(vertexSource: String, fragmentSource: String): Int {
        val vs = compileShader(GLES20.GL_VERTEX_SHADER, vertexSource)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource)
        val prog = GLES20.glCreateProgram()
        GLES20.glAttachShader(prog, vs)
        GLES20.glAttachShader(prog, fs)
        GLES20.glLinkProgram(prog)
        val linkStatus = IntArray(1)
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, linkStatus, 0)
        check(linkStatus[0] == GLES20.GL_TRUE) {
            val info = GLES20.glGetProgramInfoLog(prog)
            GLES20.glDeleteProgram(prog)
            "Could not link GL program: $info"
        }
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        return prog
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        check(status[0] == GLES20.GL_TRUE) {
            val info = GLES20.glGetShaderInfoLog(shader)
            GLES20.glDeleteShader(shader)
            "Could not compile GL shader: $info"
        }
        return shader
    }

    private fun floatBufferOf(vararg values: Float): FloatBuffer =
        ByteBuffer.allocateDirect(values.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(values)
                position(0)
            }

    private val VERTEX_SHADER = """
        attribute vec4 aPosition;
        attribute vec4 aTexCoord;
        varying vec2 vTexCoord;
        void main() {
            gl_Position = aPosition;
            vTexCoord = aTexCoord.xy;
        }
    """.trimIndent()

    private val VIDEO_FRAGMENT_SHADER = """
        #extension GL_OES_EGL_image_external : require
        precision mediump float;
        varying vec2 vTexCoord;
        uniform samplerExternalOES sTexture;
        uniform mat4 uSTMatrix;
        uniform vec2 uScale;
        uniform float uMirror;
        uniform float uBlurStrength;
        uniform float uDim;
        uniform float uClipBounds;

        vec4 sampleTransformed(vec2 uv) {
            vec2 muv = uv;
            if (uMirror > 0.5) {
                muv.x = 1.0 - muv.x;
            }
            vec2 mapped = (uSTMatrix * vec4(muv, 0.0, 1.0)).xy;
            return texture2D(sTexture, mapped);
        }

        void main() {
            vec2 centered = (vTexCoord - vec2(0.5)) * uScale + vec2(0.5);
            if (uClipBounds > 0.5) {
                if (centered.x < 0.0 || centered.x > 1.0 || centered.y < 0.0 || centered.y > 1.0) {
                    discard;
                }
            }
            vec2 clamped = clamp(centered, 0.0, 1.0);
            vec4 color;
            if (uBlurStrength > 0.01) {
                float r = uBlurStrength * 0.032;
                vec4 sum = sampleTransformed(clamped) * 0.20;
                sum += sampleTransformed(clamp(clamped + vec2(r, 0.0), 0.0, 1.0)) * 0.12;
                sum += sampleTransformed(clamp(clamped - vec2(r, 0.0), 0.0, 1.0)) * 0.12;
                sum += sampleTransformed(clamp(clamped + vec2(0.0, r), 0.0, 1.0)) * 0.12;
                sum += sampleTransformed(clamp(clamped - vec2(0.0, r), 0.0, 1.0)) * 0.12;
                sum += sampleTransformed(clamp(clamped + vec2(r, r), 0.0, 1.0)) * 0.08;
                sum += sampleTransformed(clamp(clamped + vec2(-r, r), 0.0, 1.0)) * 0.08;
                sum += sampleTransformed(clamp(clamped + vec2(r, -r), 0.0, 1.0)) * 0.08;
                sum += sampleTransformed(clamp(clamped + vec2(-r, -r), 0.0, 1.0)) * 0.08;
                color = sum;
            } else {
                color = sampleTransformed(clamped);
            }
            gl_FragColor = vec4(color.rgb * uDim, 1.0);
        }
    """.trimIndent()

    private val OVERLAY_VERTEX_SHADER = """
        attribute vec4 aPosition;
        attribute vec2 aTexCoord;
        varying vec2 vTexCoord;
        void main() {
            gl_Position = aPosition;
            vTexCoord = aTexCoord;
        }
    """.trimIndent()

    private val OVERLAY_FRAGMENT_SHADER = """
        precision mediump float;
        varying vec2 vTexCoord;
        uniform sampler2D sTexture;
        uniform float uAlpha;
        void main() {
            vec4 c = texture2D(sTexture, vTexCoord);
            gl_FragColor = vec4(c.rgb, c.a * uAlpha);
        }
    """.trimIndent()
}
