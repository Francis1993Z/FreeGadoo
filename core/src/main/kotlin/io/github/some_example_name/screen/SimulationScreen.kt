package io.github.some_example_name.screen

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.Input
import com.badlogic.gdx.InputAdapter
import com.badlogic.gdx.InputMultiplexer
import com.badlogic.gdx.graphics.OrthographicCamera
import com.badlogic.gdx.math.MathUtils
import com.badlogic.gdx.math.Vector2
import com.badlogic.gdx.utils.viewport.ExtendViewport
import ktx.app.KtxScreen
import ktx.assets.disposeSafely
import io.github.some_example_name.render.HudRenderer
import io.github.some_example_name.render.SimulationRenderer
import io.github.some_example_name.sim.BodyConfig
import io.github.some_example_name.sim.BodyFactory
import io.github.some_example_name.sim.PhysicsWorld
import io.github.some_example_name.sim.SimulationState

/**
 * Écran principal de FreeGadoo.
 *
 * ## Étape 2 : Boucle principale et contrôle du temps
 *
 * ### Fixed Time Step avec accumulateur
 * La physique tourne à [FIXED_STEP] secondes par pas, indépendamment du framerate.
 * L'accumulateur absorbe les variations du delta-time et évite la « spirale de la mort »
 * en plafonnant l'accumulation à [MAX_ACCUMULATED_STEPS] × [FIXED_STEP].
 *
 * ```
 * accumulator += clamp(delta, 0, MAX_STEPS * FIXED_STEP)
 * while (accumulator >= FIXED_STEP) {
 *     world.step(FIXED_STEP)
 *     accumulator -= FIXED_STEP
 * }
 * ```
 *
 * ### Pause
 * [SimulationState.Paused] : la physique est gelée, la caméra et l'UI restent actives.
 * L'accumulateur est remis à zéro à la reprise pour éviter un saut physique.
 *
 * ### Step-by-step
 * [SimulationState.SteppingOnce] : état transitoire — un seul pas [FIXED_STEP] est exécuté,
 * puis l'état revient automatiquement à [SimulationState.Paused].
 *
 * ### Raccourcis clavier (par défaut)
 * - [Input.Keys.SPACE]  → bascule Pause / Running
 * - [Input.Keys.RIGHT]  → avance d'un pas (quand en pause)
 * - [Input.Keys.UP/DOWN] → modifie la gravité à la volée
 */
class SimulationScreen : KtxScreen {

    companion object {
        /** Pas de temps fixe Box2D en secondes. */
        const val FIXED_STEP = 1f / 60f

        /** Nombre maximum de pas physiques par frame (anti-spirale). */
        const val MAX_ACCUMULATED_STEPS = 5

        /** Demi-largeur de la vue en mètres Box2D. */
        const val VIEWPORT_WIDTH = 20f

        /** Demi-hauteur de la vue en mètres Box2D. */
        const val VIEWPORT_HEIGHT = 12f

        const val ZOOM_MIN   = 0.05f  // très zoomé
        const val ZOOM_MAX   = 20f    // très dézoomé
        const val ZOOM_SPEED = 0.12f  // facteur par cran de molette
    }

    // ---- Monde physique ----
    val physicsWorld = PhysicsWorld(gravity = Vector2(0f, -9.81f))

    // ---- Machine à états ----
    var simState: SimulationState = SimulationState.Running
        private set

    // ---- Caméra et viewport ----
    private val camera = OrthographicCamera()
    private val viewport = ExtendViewport(VIEWPORT_WIDTH, VIEWPORT_HEIGHT, camera)

    // ---- Rendus ----
    private val renderer = SimulationRenderer(physicsWorld.world, camera)
    private val hud = HudRenderer()

    // ---- Compteur de temps physique ----
    private var accumulator = 0f
    private var stepCount = 0L

    // ---- Sélection courante (telemetry) ----
    var selectedBodyIndex: Int = 0

    // ---- Interaction souris (drag & drop physique) ----
    private val mouseHandler = MouseInteractionHandler(
        world = physicsWorld.world,
        groundBody = physicsWorld.groundBody,
        camera = camera
    )

    // ---- Contrôle caméra ----
    private var lastMouseX = 0
    private var lastMouseY = 0
    private var isPanning = false


    /** [InputAdapter] dédié à la molette ; enregistré dans [show]. */
    private val scrollAdapter = object : InputAdapter() {
        override fun scrolled(amountX: Float, amountY: Float): Boolean {
            // amountY > 0 → molette vers le bas → dézoome
            camera.zoom = MathUtils.clamp(
                camera.zoom * (1f + amountY * ZOOM_SPEED),
                ZOOM_MIN, ZOOM_MAX
            )
            return true
        }
    }

    init {
        setupDemoScene()
    }

    // ----------------------------------------------------------------------------------
    // Boucle principale
    // ----------------------------------------------------------------------------------

    override fun render(delta: Float) {
        handleCameraInput()
        handleInput()
        advancePhysics(delta)
        camera.update()
        renderer.render()
        hud.render(
            physicsWorld = physicsWorld,
            state = simState,
            stepCount = stepCount,
            camera = camera,
            selectedBodyIndex = selectedBodyIndex
        )
    }

    // ----------------------------------------------------------------------------------
    // Étape 2 : Fixed Time Step + Pause + Step-by-step
    // ----------------------------------------------------------------------------------

    /**
     * Noyau de la boucle physique.
     *
     * - [SimulationState.Running]      → accumulation et pas multiples si nécessaire.
     * - [SimulationState.Paused]       → aucun pas ; l'accumulateur ne progresse pas.
     * - [SimulationState.SteppingOnce] → exactement un pas fixe, retour à [SimulationState.Paused].
     */
    private fun advancePhysics(delta: Float) {
        when (simState) {
            SimulationState.Running -> {
                // Plafonner pour éviter la spirale de la mort en cas de freeze prolongé.
                accumulator += delta.coerceAtMost(FIXED_STEP * MAX_ACCUMULATED_STEPS)
                while (accumulator >= FIXED_STEP) {
                    physicsWorld.step(FIXED_STEP)
                    stepCount++
                    accumulator -= FIXED_STEP
                }
            }

            SimulationState.Paused -> {
                // Rien — la physique est gelée.
            }

            SimulationState.SteppingOnce -> {
                physicsWorld.step(FIXED_STEP)
                stepCount++
                // Retour immédiat en pause après un seul pas.
                simState = SimulationState.Paused
            }
        }
    }

    // ----------------------------------------------------------------------------------
    // Contrôle de la simulation (API publique)
    // ----------------------------------------------------------------------------------

    /** Bascule entre Running et Paused. */
    fun togglePause() {
        simState = when (simState) {
            is SimulationState.Running -> SimulationState.Paused.also { accumulator = 0f }
            is SimulationState.Paused  -> SimulationState.Running
            is SimulationState.SteppingOnce -> SimulationState.Paused
        }
    }

    /** Force la mise en pause de la simulation (différent de KtxScreen.pause). */
    fun pauseSimulation() {
        simState = SimulationState.Paused
        accumulator = 0f
    }

    /** Reprend la simulation (différent de KtxScreen.resume). */
    fun resumeSimulation() {
        simState = SimulationState.Running
    }

    /**
     * Avance d'exactement un pas fixe.
     * N'a d'effet que si la simulation est en pause (évite les doubles pas).
     */
    fun stepOnce() {
        if (simState == SimulationState.Paused) {
            simState = SimulationState.SteppingOnce
        }
    }

    /** Modifie la gravité en temps réel (m/s²). */
    fun setGravity(gx: Float, gy: Float) {
        physicsWorld.gravity = Vector2(gx, gy)
    }

    // ----------------------------------------------------------------------------------
    // Contrôle de la caméra (pan + zoom)
    // ----------------------------------------------------------------------------------

    /**
     * Pan  : maintenir le **clic droit** ou le **bouton central** et glisser.
     * Zoom : **molette** (géré via [scrollAdapter]).
     * Reset: **double-clic droit** recentre la caméra à l'origine.
     */
    private fun handleCameraInput() {
        val mx = Gdx.input.x
        val my = Gdx.input.y

        val panning = Gdx.input.isButtonPressed(Input.Buttons.RIGHT) ||
                      Gdx.input.isButtonPressed(Input.Buttons.MIDDLE)

        if (panning) {
            if (isPanning) {
                // Conversion du delta écran → delta monde
                val dx = (mx - lastMouseX).toFloat()
                val dy = (my - lastMouseY).toFloat()
                // Écran Y croît vers le bas, monde Y vers le haut → inverser dy
                val worldPerPixelX = camera.zoom * camera.viewportWidth  / Gdx.graphics.width
                val worldPerPixelY = camera.zoom * camera.viewportHeight / Gdx.graphics.height
                camera.translate(-dx * worldPerPixelX, dy * worldPerPixelY)
            }
            isPanning = true
        } else {
            isPanning = false
        }

        lastMouseX = mx
        lastMouseY = my
    }

    // ----------------------------------------------------------------------------------
    // Input clavier
    // ----------------------------------------------------------------------------------

    private fun handleInput() {
        if (Gdx.input.isKeyJustPressed(Input.Keys.SPACE)) togglePause()
        if (Gdx.input.isKeyJustPressed(Input.Keys.RIGHT)) stepOnce()

        // Gravité dynamique
        if (Gdx.input.isKeyPressed(Input.Keys.UP))
            physicsWorld.gravity = Vector2(physicsWorld.gravity.x, physicsWorld.gravity.y + 1f)
        if (Gdx.input.isKeyPressed(Input.Keys.DOWN))
            physicsWorld.gravity = Vector2(physicsWorld.gravity.x, physicsWorld.gravity.y - 1f)

        // Sélection du corps pour la télémétrie
        if (Gdx.input.isKeyJustPressed(Input.Keys.TAB))
            selectedBodyIndex = (selectedBodyIndex + 1) % physicsWorld.bodies.size.coerceAtLeast(1)
    }

    // ----------------------------------------------------------------------------------
    // Cycle de vie
    // ----------------------------------------------------------------------------------

    override fun show() {
        // mouseHandler en premier : consomme les clics gauche sur les objets.
        // scrollAdapter en second : gère la molette.
        // Le pan caméra (clic droit) reste géré par polling dans handleCameraInput().
        Gdx.input.inputProcessor = InputMultiplexer(mouseHandler, scrollAdapter)
    }

    override fun hide() {
        Gdx.input.inputProcessor = null
    }

    override fun resize(width: Int, height: Int) = viewport.update(width, height, true)

    override fun dispose() {
        renderer.disposeSafely()
        physicsWorld.disposeSafely()
        hud.disposeSafely()
    }

    // ----------------------------------------------------------------------------------
    // Scène de démonstration
    // ----------------------------------------------------------------------------------

    private fun setupDemoScene() {
        // Plancher statique quasi-infini : 1000 m de large, 1 m de haut.
        // Centre à y = -5.5 → surface supérieure à y = -5.0.
        BodyFactory.createBox(
            physicsWorld, 1000f, 1f,
            BodyConfig(position = Vector2(0f, -5.5f), isStatic = true, friction = 0.5f)
        )

        // Objets dynamiques qui tombent sur le plancher
        BodyFactory.createBox(
            physicsWorld, 1f, 1f,
            BodyConfig(position = Vector2(0f, 0f))
        )
        BodyFactory.createCircle(
            physicsWorld, 0.6f,
            BodyConfig(position = Vector2(2.5f, 2f), restitution = 0.6f)
        )
        BodyFactory.createTriangle(
            physicsWorld, 1.2f,
            BodyConfig(position = Vector2(-2.5f, 1f))
        )
    }
}
