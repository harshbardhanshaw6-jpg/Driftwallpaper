package com.slide.wallpaper

import android.service.wallpaper.WallpaperService
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.google.android.filament.Camera
import com.google.android.filament.Engine
import com.google.android.filament.Filament
import com.google.android.filament.LightManager
import com.google.android.filament.Renderer
import com.google.android.filament.Scene
import com.google.android.filament.Skybox
import com.google.android.filament.SwapChain
import com.google.android.filament.View
import com.google.android.filament.ColorGrading
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.FilamentAsset
import com.google.android.filament.gltfio.ResourceLoader
import com.google.android.filament.utils.UbershaderProvider
import com.google.android.filament.EntityManager
import com.google.android.filament.utils.Utils
import android.opengl.Matrix
import java.nio.ByteBuffer

/**
 * Filament-backed Android live wallpaper. Filament calls are confined to the main thread.
 * The car asset is a GLB converted from the user-supplied S15 OBJ + MTL + texture archive.
 */
class SlideWallpaperService : WallpaperService() {
    override fun onCreateEngine(): Engine = SlideEngine()

    inner class SlideEngine : WallpaperService.Engine() {
        private val handler = Handler(Looper.getMainLooper())
        private var filament: Engine? = null
        private var renderer: Renderer? = null
        private var scene: Scene? = null
        private var view: View? = null
        private var camera: Camera? = null
        private var swapChain: SwapChain? = null
        private var assetLoader: AssetLoader? = null
        private var resourceLoader: ResourceLoader? = null
        private var carAsset: FilamentAsset? = null
        private var roadAsset: FilamentAsset? = null
        private var carRootInstance = -1
        private var width = 1
        private var height = 1
        private var visible = false
        private var dragging = false
        private var targetSteer = 0f
        private var steer = 0f
        private var drift = 0f
        private var lastFrame = 0L
        private val frame = object : Runnable {
            override fun run() {
                if (!visible || swapChain == null) return
                drawFrame()
                handler.postDelayed(this, 16L)
            }
        }

        init { setTouchEventsEnabled(true) }

        override fun onSurfaceCreated(holder: SurfaceHolder) {
            super.onSurfaceCreated(holder)
            initFilament(holder)
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) {
            super.onSurfaceChanged(holder, format, w, h)
            width = w.coerceAtLeast(1)
            height = h.coerceAtLeast(1)
            camera?.setProjection(45.0, width.toDouble() / height.toDouble(), 0.1, 100.0)
            view?.viewport = com.google.android.filament.Viewport(0, 0, width, height)
            swapChain?.let { filament?.destroySwapChain(it) }
            swapChain = filament?.createSwapChain(holder.surface)
        }

        override fun onVisibilityChanged(isVisible: Boolean) {
            visible = isVisible
            handler.removeCallbacks(frame)
            if (visible) {
                lastFrame = SystemClock.uptimeMillis()
                handler.post(frame)
            }
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            visible = false
            handler.removeCallbacks(frame)
            destroyFilament()
            super.onSurfaceDestroyed(holder)
        }

        override fun onDestroy() {
            visible = false
            handler.removeCallbacks(frame)
            destroyFilament()
            super.onDestroy()
        }

        override fun onTouchEvent(event: MotionEvent) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    dragging = true
                    val normalized = (event.x / width.toFloat()) * 2f - 1f
                    targetSteer = normalized.coerceIn(-1f, 1f)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragging = false
                    targetSteer = 0f
                    drift = 1f
                }
            }
        }

        private fun initFilament(holder: SurfaceHolder) {
            if (filament != null) return
            Utils.init()
            Filament.init()
            val engine = Engine.create()
            filament = engine
            renderer = engine.createRenderer()
            scene = engine.createScene()
            view = engine.createView().also { it.scene = scene }
            val cameraEntity = EntityManager.get().create()
            camera = engine.createCamera(cameraEntity).also {
                it.lookAt(4.8, 2.7, 6.4, 0.0, 0.55, 0.0, 0.0, 1.0, 0.0)
                it.setProjection(45.0, width.toDouble() / height.toDouble(), 0.1, 100.0)
            }
            view?.camera = camera
            view?.viewport = com.google.android.filament.Viewport(0, 0, width, height)
            view?.isPostProcessingEnabled = true
            view?.bloomOptions = view!!.bloomOptions.apply {
                enabled = true
                strength = 0.22f
                threshold = 1.0f
            }
            val grading = ColorGrading.Builder()
                .toneMapping(ColorGrading.ToneMapping.FILMIC)
                .build(engine)
            view?.colorGrading = grading
            scene?.skybox = Skybox.Builder().color(0.006f, 0.014f, 0.032f, 1.0f).build(engine)
            addKeyLight(engine)

            val provider = UbershaderProvider(engine)
            assetLoader = AssetLoader(engine, provider, EntityManager.get())
            resourceLoader = ResourceLoader(engine, true)
            loadCarModel()
            loadRoadScene()
            swapChain = engine.createSwapChain(holder.surface)
        }

        private fun addKeyLight(engine: Engine) {
            val entity = EntityManager.get().create()
            LightManager.Builder(LightManager.Type.DIRECTIONAL)
                .color(0.48f, 0.72f, 1.0f)
                .intensity(42_000.0f)
                .direction(-0.35f, -1.0f, -0.45f)
                .castShadows(true)
                .build(engine, entity)
            scene?.addEntity(entity)
        }

        private fun loadCarModel() {
            val bytes = assets.open("models/s15_custom.glb").use { input -> input.readBytes() }
            val buffer = ByteBuffer.allocateDirect(bytes.size).apply { put(bytes); flip() }
            val asset = assetLoader?.createAsset(buffer) ?: return
            carAsset = asset
            scene?.addEntities(asset.entities)
            resourceLoader?.asyncBeginLoad(asset)
            asset.releaseSourceData()
            val tm = filament?.transformManager
            carRootInstance = tm?.getInstance(asset.root) ?: -1
        }

        private fun loadRoadScene() {
            val bytes = assets.open("models/night_highway.glb").use { it.readBytes() }
            val buffer = ByteBuffer.allocateDirect(bytes.size).apply { put(bytes); flip() }
            val asset = assetLoader?.createAsset(buffer) ?: return
            roadAsset = asset
            scene?.addEntities(asset.entities)
            resourceLoader?.asyncBeginLoad(asset)
            asset.releaseSourceData()
        }

        private fun drawFrame() {
            val engine = filament ?: return
            val r = renderer ?: return
            val sc = swapChain ?: return
            val now = SystemClock.uptimeMillis()
            val dt = ((now - lastFrame).coerceAtMost(50L) / 1000f)
            lastFrame = now
            steer += (targetSteer - steer) * (1f - kotlin.math.exp(-dt * 8f))
            drift += (0f - drift) * (1f - kotlin.math.exp(-dt * 1.5f))
            updateCarTransform(now)
            if (r.beginFrame(sc)) {
                view?.let { r.render(it) }
                r.endFrame()
            }
        }

        private fun updateCarTransform(now: Long) {
            if (carRootInstance < 0) return
            val angle = (steer * 24f + kotlin.math.sin(now / 720.0).toFloat() * 1.2f + drift * 5f)
            val matrix = FloatArray(16)
            Matrix.setIdentityM(matrix, 0)
            Matrix.rotateM(matrix, 0, angle, 0f, 1f, 0f)
            filament?.transformManager?.setTransform(carRootInstance, matrix)
        }

        private fun destroyFilament() {
            val engine = filament ?: return
            swapChain?.let { engine.destroySwapChain(it) }
            swapChain = null
            carAsset?.let { assetLoader?.destroyAsset(it) }
            roadAsset?.let { assetLoader?.destroyAsset(it) }
            carAsset = null
            roadAsset = null
            resourceLoader?.evictResourceData()
            assetLoader?.destroy()
            resourceLoader?.destroy()
            view?.let { engine.destroyView(it) }
            scene?.let { engine.destroyScene(it) }
            renderer?.let { engine.destroyRenderer(it) }
            engine.destroy()
            filament = null
            renderer = null
            scene = null
            view = null
            camera = null
            assetLoader = null
            resourceLoader = null
            carRootInstance = -1
        }
    }
}
