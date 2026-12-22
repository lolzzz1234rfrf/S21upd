package app.s21cam

import android.annotation.SuppressLint
import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.hardware.camera2.CameraCharacteristics
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraFilter
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class Lens { ULTRA, WIDE, FRONT }
private enum class Mode { PHOTO, VIDEO }

class MainActivity : ComponentActivity() {

    private lateinit var preview: PreviewView
    private lateinit var status: TextView
    private lateinit var liveIcon: IconView
    private lateinit var stylesIcon: IconView
    private lateinit var filterBar: HorizontalScrollView
    private lateinit var shutter: Button
    private lateinit var photoBtn: Button
    private lateinit var videoBtn: Button

    private val exec by lazy { ContextCompat.getMainExecutor(this) }
    private val handler = Handler(Looper.getMainLooper())

    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var clip: Recording? = null        // clipe curto da foto animada
    private var recording: Recording? = null   // gravação de vídeo (modo Vídeo)
    private var ultraSelector: CameraSelector? = null

    private var lens = Lens.WIDE
    private var mode = Mode.PHOTO
    private var filterIdx = 0
    private var live = true
    private var busy = false
    private var zoom = 1f

    private val askPerms =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            if (granted(Manifest.permission.CAMERA)) startCamera() else {
                toast("Preciso da permissão da câmera")
                finish()
            }
        }

    private fun granted(perm: String) =
        checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Trava: só roda no Galaxy S21 FE (SM-G990*)
        if (!isS21Fe()) {
            setContentView(TextView(this).apply {
                text = "Este app foi feito só para o Galaxy S21 FE.\nSeu aparelho: ${Build.MANUFACTURER} ${Build.MODEL}"
                setTextColor(Color.WHITE)
                setBackgroundColor(Color.BLACK)
                gravity = Gravity.CENTER
                textSize = 18f
                setPadding(48, 48, 48, 48)
            })
            return
        }

        buildUi()
        val need = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
            .filter { !granted(it) }
        if (need.isEmpty()) startCamera() else askPerms.launch(need.toTypedArray())
    }

    private fun isS21Fe() =
        Build.MANUFACTURER.equals("samsung", ignoreCase = true) &&
            Build.MODEL.uppercase(Locale.ROOT).startsWith("SM-G990")

    // ---------- Interface ----------

    private fun buildUi() {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }

        // PreviewView já faz zoom com pinça e toque para focar
        preview = PreviewView(this).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FIT_CENTER
        }
        root.addView(preview, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        // ----- Topo: ícones + estado + faixa de filtros -----
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, 40, 0, 0)
        }

        val icons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        liveIcon = IconView(this, IconView.Type.LIVE).apply {
            setOnClickListener { live = !live; updateUi() }
        }
        stylesIcon = IconView(this, IconView.Type.STYLES).apply {
            setOnClickListener {
                filterBar.visibility = if (filterBar.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                updateUi()
            }
        }
        icons.addView(liveIcon)
        icons.addView(stylesIcon)
        top.addView(icons)

        status = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 14f
            gravity = Gravity.CENTER
        }
        top.addView(status)

        val filterRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        Filters.all.forEachIndexed { i, f ->
            filterRow.addView(Button(this).apply {
                text = f.name
                isAllCaps = false
                setOnClickListener { setFilter(i) }
            })
        }
        filterBar = HorizontalScrollView(this).apply {
            addView(filterRow)
            visibility = View.GONE
        }
        top.addView(filterBar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        root.addView(top, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP))

        // ----- Base: zoom, modo, obturador -----
        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, 0, 0, 48)
        }

        val zoomRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("0.5" to 0.5f, "1x" to 1f, "2x" to 2f, "3x" to 3f).forEach { (label, z) ->
            zoomRow.addView(Button(this).apply {
                text = label
                isAllCaps = false
                setOnClickListener { zoomTo(z) }
            })
        }
        bottom.addView(zoomRow)

        val modeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        photoBtn = Button(this).apply { text = "FOTO"; setOnClickListener { setMode(Mode.PHOTO) } }
        videoBtn = Button(this).apply { text = "VÍDEO"; setOnClickListener { setMode(Mode.VIDEO) } }
        modeRow.addView(photoBtn)
        modeRow.addView(videoBtn)
        bottom.addView(modeRow)

        val shootRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        shutter = Button(this).apply {
            textSize = 18f
            setOnClickListener { if (mode == Mode.PHOTO) shoot() else toggleRecord() }
        }
        val flip = Button(this).apply {
            text = "⟲ Virar"
            isAllCaps = false
            setOnClickListener {
                if (busy || recording != null) return@setOnClickListener
                lens = if (lens == Lens.FRONT) Lens.WIDE else Lens.FRONT
                bind()
            }
        }
        shootRow.addView(shutter)
        shootRow.addView(flip)
        bottom.addView(shootRow, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = 16 })

        root.addView(bottom, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))
        setContentView(root)
        updateUi()
    }

    private fun updateUi() {
        val rec = recording != null
        val photoMode = mode == Mode.PHOTO
        liveIcon.visibility = if (photoMode) View.VISIBLE else View.GONE
        stylesIcon.visibility = if (photoMode) View.VISIBLE else View.GONE
        if (!photoMode) filterBar.visibility = View.GONE
        liveIcon.on = live
        stylesIcon.on = filterBar.visibility == View.VISIBLE
        photoBtn.alpha = if (photoMode) 1f else 0.5f
        videoBtn.alpha = if (photoMode) 0.5f else 1f
        shutter.text = when {
            photoMode -> "● FOTO"
            rec -> "■ PARAR"
            else -> "● GRAVAR"
        }
        val l = when (lens) {
            Lens.ULTRA -> "0.5x"
            Lens.FRONT -> "Frontal"
            Lens.WIDE -> "%.1fx".format(zoom)
        }
        status.text = when {
            !photoMode && rec -> "● GRAVANDO · $l"
            !photoMode -> l
            else -> "$l · ${Filters.all[filterIdx].name}"
        }
    }

    private fun setFilter(i: Int) {
        filterIdx = i
        applyPreviewFilter()
        updateUi()
    }

    /** No modo Vídeo o filtro não é aplicado (nem na tela), para o que você vê ser o que grava. */
    private fun applyPreviewFilter() {
        val m = if (mode == Mode.PHOTO) Filters.all[filterIdx].matrix else null
        if (m == null) {
            preview.setLayerType(View.LAYER_TYPE_NONE, null)
        } else {
            preview.setLayerType(View.LAYER_TYPE_HARDWARE,
                Paint().apply { colorFilter = ColorMatrixColorFilter(m) })
        }
    }

    private fun setMode(m: Mode) {
        if (busy || recording != null || m == mode) return
        mode = m
        applyPreviewFilter()
        bind() // muda a qualidade do vídeo (HD na foto animada, Full HD no vídeo)
    }

    // ---------- Câmeras e zoom ----------

    private fun startCamera() {
        val f = ProcessCameraProvider.getInstance(this)
        f.addListener({
            provider = f.get()
            ultraSelector = findUltra(provider!!)
            bind()
        }, exec)
    }

    /** Procura a câmera traseira de menor distância focal (a ultrawide), se o Android a expuser. */
    @androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
    private fun findUltra(p: ProcessCameraProvider): CameraSelector? {
        val backs = p.availableCameraInfos.filter {
            Camera2CameraInfo.from(it).getCameraCharacteristic(CameraCharacteristics.LENS_FACING) ==
                CameraCharacteristics.LENS_FACING_BACK
        }
        if (backs.size < 2) return null
        fun focal(i: CameraInfo) = Camera2CameraInfo.from(i)
            .getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
            ?.minOrNull() ?: Float.MAX_VALUE
        val shortest = backs.minByOrNull { focal(it) } ?: return null
        val id = Camera2CameraInfo.from(shortest).cameraId
        return CameraSelector.Builder().addCameraFilter(CameraFilter { list ->
            list.filter { Camera2CameraInfo.from(it).cameraId == id }
        }).build()
    }

    private fun bind() {
        val p = provider ?: return
        p.unbindAll()

        val selector = when (lens) {
            Lens.FRONT -> CameraSelector.DEFAULT_FRONT_CAMERA
            Lens.ULTRA -> ultraSelector ?: CameraSelector.DEFAULT_BACK_CAMERA
            Lens.WIDE -> CameraSelector.DEFAULT_BACK_CAMERA
        }

        val pv = Preview.Builder().build().also { it.setSurfaceProvider(preview.surfaceProvider) }
        val ic = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).build()
        val q = if (mode == Mode.VIDEO) Quality.FHD else Quality.HD
        val vc = VideoCapture.withOutput(
            Recorder.Builder().setQualitySelector(
                QualitySelector.from(q, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD))
            ).build()
        )

        try {
            camera = p.bindToLifecycle(this, selector, pv, ic, vc)
            videoCapture = vc
        } catch (e: Exception) {
            // Sem suporte a foto+vídeo juntos nessa lente: segue só com foto
            p.unbindAll()
            camera = p.bindToLifecycle(this, selector, pv, ic)
            videoCapture = null
            toast("Vídeo/Live indisponível nesta lente")
        }
        imageCapture = ic

        zoom = 1f
        camera?.cameraInfo?.zoomState?.observe(this) { z ->
            zoom = z.zoomRatio
            updateUi()
        }
        updateUi()
    }

    /** Botões 0.5 / 1x / 2x / 3x (a pinça na tela também funciona). */
    private fun zoomTo(r: Float) {
        if (busy) return
        if (lens != Lens.WIDE) {
            if (recording != null) return
            lens = Lens.WIDE
            bind()
        }
        val zs = camera?.cameraInfo?.zoomState?.value
        val min = zs?.minZoomRatio ?: 1f
        val max = zs?.maxZoomRatio ?: 1f
        if (r < 1f && min >= 0.99f) {
            // A câmera lógica não desce de 1x: usa a ultrawide separada, se existir
            if (ultraSelector != null && recording == null) {
                lens = Lens.ULTRA
                bind()
            } else toast("0.5x não disponível")
            return
        }
        camera?.cameraControl?.setZoomRatio(r.coerceIn(min, max))
    }

    // ---------- Foto (com foto animada opcional) ----------

    private fun shoot() {
        if (busy || recording != null) return
        val ic = imageCapture ?: return
        busy = true

        val photo = File(cacheDir, "p.jpg")
        val vid = File(cacheDir, "v.mp4").also { it.delete() }
        val vc = videoCapture
        var photoOk = false

        if (live && vc != null) {
            clip = vc.output
                .prepareRecording(this, FileOutputOptions.Builder(vid).build())
                .start(exec) { ev ->
                    if (ev is VideoRecordEvent.Finalize) {
                        clip = null
                        if (photoOk) finishShot(photo, if (!ev.hasError() && vid.exists()) vid else null)
                        else busy = false
                    }
                }
            handler.postDelayed({
                capture(ic, photo) { ok ->
                    photoOk = ok
                    handler.postDelayed({ clip?.stop() }, if (ok) 1500 else 0)
                }
            }, 700)
        } else {
            capture(ic, photo) { ok -> if (ok) finishShot(photo, null) else busy = false }
        }
    }

    private fun capture(ic: ImageCapture, out: File, done: (Boolean) -> Unit) {
        ic.takePicture(ImageCapture.OutputFileOptions.Builder(out).build(), exec,
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(r: ImageCapture.OutputFileResults) = done(true)
                override fun onError(e: ImageCaptureException) {
                    toast("Erro ao fotografar")
                    done(false)
                }
            })
    }

    private fun finishShot(photo: File, video: File?) {
        val idx = filterIdx
        Thread {
            try {
                val jpeg = Filters.render(photo, idx)
                val bytes = if (video != null) MotionPhoto.build(jpeg, video.readBytes(), 700_000L) else jpeg
                saveToGallery(bytes)
                runOnUiThread { toast(if (video != null) "Live Photo salva" else "Foto salva") }
            } catch (e: Exception) {
                runOnUiThread { toast("Erro ao salvar") }
            } finally {
                busy = false
            }
        }.start()
    }

    private fun saveToGallery(bytes: ByteArray) {
        val v = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "S21CAM_${stamp()}.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "DCIM/S21Cam")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v)!!
        contentResolver.openOutputStream(uri)!!.use { it.write(bytes) }
        v.clear()
        v.put(MediaStore.Images.Media.IS_PENDING, 0)
        contentResolver.update(uri, v, null, null)
    }

    // ---------- Vídeo ----------

    @SuppressLint("MissingPermission")
    private fun toggleRecord() {
        val r = recording
        if (r != null) {
            r.stop()
            return
        }
        val vc = videoCapture ?: run {
            toast("Vídeo indisponível nesta lente")
            return
        }
        val cv = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "S21CAM_${stamp()}.mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "DCIM/S21Cam")
        }
        val opts = MediaStoreOutputOptions.Builder(contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            .setContentValues(cv).build()
        var pending = vc.output.prepareRecording(this, opts)
        if (granted(Manifest.permission.RECORD_AUDIO)) pending = pending.withAudioEnabled()
        recording = pending.start(exec) { ev ->
            if (ev is VideoRecordEvent.Finalize) {
                recording = null
                toast(if (ev.hasError()) "Erro ao gravar" else "Vídeo salvo")
                updateUi()
            }
        }
        updateUi()
    }

    private fun stamp() = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
