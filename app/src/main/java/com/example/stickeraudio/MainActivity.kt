package com.example.stickeraudio

import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.effect.Presentation
import androidx.media3.transformer.*
import java.io.File

class MainActivity : ComponentActivity() {
    private var videoUri: Uri? = null
    private var audioUri: Uri? = null
    private var outFile: File? = null
    private var useOriginal = true
    private var seconds = 5

    private lateinit var status: TextView
    private lateinit var pickAudioBtn: Button
    private lateinit var sendBtn: Button
    private lateinit var createBtn: Button

    private val pickVideo = registerForActivityResult(ActivityResultContracts.GetContent()) {
        if (it != null) { videoUri = it; status.text = "Video elegido ✔"; sendBtn.visibility = View.GONE }
    }
    private val pickAudio = registerForActivityResult(ActivityResultContracts.GetContent()) {
        if (it != null) { audioUri = it; status.text = "Audio elegido ✔"; sendBtn.visibility = View.GONE }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad * 2, pad, pad) }

        fun label(t: String) = TextView(this).apply { text = t; textSize = 16f; setPadding(0, pad, 0, 4) }

        root.addView(Button(this).apply { text = "1. Elegir video"; setOnClickListener { pickVideo.launch("video/*") } })

        root.addView(label("2. Audio"))
        val group = RadioGroup(this)
        val rOrig = RadioButton(this).apply { text = "Audio original del video"; id = 1; isChecked = true }
        val rCustom = RadioButton(this).apply { text = "Otro audio"; id = 2 }
        group.addView(rOrig); group.addView(rCustom)
        root.addView(group)
        pickAudioBtn = Button(this).apply {
            text = "Elegir archivo de audio"; visibility = View.GONE
            setOnClickListener { pickAudio.launch("audio/*") }
        }
        root.addView(pickAudioBtn)
        group.setOnCheckedChangeListener { _, id ->
            useOriginal = id == 1
            pickAudioBtn.visibility = if (useOriginal) View.GONE else View.VISIBLE
        }

        val durLabel = label("3. Duración: 5 s")
        root.addView(durLabel)
        root.addView(SeekBar(this).apply {
            max = 9; progress = 4
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) {
                    seconds = p + 1; durLabel.text = "3. Duración: $seconds s"
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        })

        createBtn = Button(this).apply { text = "Crear sticker"; setOnClickListener { create() } }
        root.addView(createBtn)
        status = TextView(this).apply { setPadding(0, pad, 0, pad) }
        root.addView(status)
        sendBtn = Button(this).apply { text = "Enviar a WhatsApp"; visibility = View.GONE; setOnClickListener { send() } }
        root.addView(sendBtn)

        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun create() {
        val v = videoUri ?: return toast("Elige un video primero")
        val a = audioUri
        if (!useOriginal && a == null) return toast("Elige un archivo de audio")

        val videoMs = try {
            val r = MediaMetadataRetriever()
            r.setDataSource(this, v)
            val d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 10_000L
            r.release(); d
        } catch (e: Exception) { 10_000L }
        val durMs = minOf(seconds * 1000L, videoMs)

        val clip = MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(0).setEndPositionMs(durMs).build()

        val videoItem = EditedMediaItem.Builder(
            MediaItem.Builder().setUri(v).setClippingConfiguration(clip).build()
        )
            .setRemoveAudio(!useOriginal)
            .setEffects(Effects(emptyList(), listOf(
                Presentation.createForWidthAndHeight(512, 512, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP)
            )))
            .build()

        val sequences = mutableListOf(EditedMediaItemSequence(videoItem))
        if (!useOriginal && a != null) {
            val audioItem = EditedMediaItem.Builder(
                MediaItem.Builder().setUri(a).setClippingConfiguration(clip).build()
            ).setRemoveVideo(true).build()
            sequences.add(EditedMediaItemSequence(audioItem))
        }

        val dir = File(cacheDir, "out").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val out = File(dir, "sticker_${System.currentTimeMillis()}.mp4")

        status.text = "Creando…"; createBtn.isEnabled = false; sendBtn.visibility = View.GONE
        val transformer = Transformer.Builder(this)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    outFile = out; createBtn.isEnabled = true
                    status.text = "¡Listo! (${durMs / 1000.0} s)"; sendBtn.visibility = View.VISIBLE
                }
                override fun onError(composition: Composition, exportResult: ExportResult, e: ExportException) {
                    createBtn.isEnabled = true; status.text = "Error: ${e.message}"
                }
            }).build()
        transformer.start(Composition.Builder(sequences).build(), out.absolutePath)
    }

    private fun send() {
        val f = outFile ?: return
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", f)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(Intent(intent).setPackage("com.whatsapp"))
        } catch (e: Exception) {
            try { startActivity(Intent(intent).setPackage("com.whatsapp.w4b")) }
            catch (e2: Exception) { startActivity(Intent.createChooser(intent, "Enviar con")) }
        }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
