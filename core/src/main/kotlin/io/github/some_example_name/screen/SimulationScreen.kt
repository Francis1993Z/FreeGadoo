package io.github.some_example_name.screen

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.Input
import com.badlogic.gdx.InputAdapter
import com.badlogic.gdx.InputMultiplexer
import com.badlogic.gdx.graphics.OrthographicCamera
import com.badlogic.gdx.math.MathUtils
import com.badlogic.gdx.math.Vector2
import com.badlogic.gdx.physics.box2d.Body
import com.badlogic.gdx.physics.box2d.QueryCallback
import com.badlogic.gdx.utils.viewport.ExtendViewport
import ktx.app.KtxScreen
import ktx.assets.disposeSafely
import io.github.some_example_name.render.HudRenderer
import io.github.some_example_name.render.SimulationRenderer
import io.github.some_example_name.sim.BodyConfig
import io.github.some_example_name.sim.BodyFactory
import io.github.some_example_name.sim.JointFactory
import io.github.some_example_name.sim.MaterialProperties
import io.github.some_example_name.sim.PhysicsWorld
import io.github.some_example_name.sim.SimulationState
import com.badlogic.gdx.physics.box2d.joints.WeldJointDef
import io.github.some_example_name.telemetry.TelemetryLogger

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

    // ---- Mode d'outil courant ----
    var currentTool: ToolMode = ToolMode.DRAG_BODY
        private set

    // ---- Rendus ----
    private val renderer = SimulationRenderer(physicsWorld.world, camera)
    private val hud = HudRenderer()

    // ---- Télémétrie NDJSON (10 snapshots/sec, inactif par défaut) ----
    private val telemetryLogger = TelemetryLogger(logFrequencyHz = 10f)

    private val editorUi = EditorUi(
        onTogglePause     = { togglePause() },
        onStepOnce        = { stepOnce() },
        onClear           = { clearScene() },
        stateProvider     = { simState },
        onToolModeChanged = { setToolMode(it) },
        toolModeProvider  = { currentTool },
        onToggleRecording = { toggleRecording() },
        telemetryProvider = { telemetryLogger }
    )

    // ---- Compteur de temps physique ----
    private var accumulator = 0f
    private var stepCount = 0L

    // ---- Sélection courante (telemetry) ----
    var selectedBodyIndex: Int = 0
    var selectedBeamJoint: io.github.some_example_name.sim.BeamJoint? = null

    // ---- Interaction souris (drag & drop physique) ----
    private val mouseHandler = MouseInteractionHandler(
        world = physicsWorld.world,
        groundBody = physicsWorld.groundBody,
        camera = camera
    ).apply {
        onBeamDrawn = { start, end -> showBeamPropertiesDialog(start, end) }
        onBoxSpawned = { position -> spawnBox(position) }
        onGridDrawn = { start, end -> showGridPropertiesDialog(start, end) }
        onAreaDeleted = { start, end ->
            physicsWorld.deleteArea(start, end)

            // ── Fix Dangling Pointers côté appelant ──
            // Après deleteArea(), les joints et corps natifs sont détruits.
            // Si selectedBeamJoint référençait un joint supprimé, le HUD
            // (renderBeamJointAnalysis) tenterait d'accéder à joint.anchorA
            // sur un pointeur JNI mort → Segfault.
            // De même, selectedBodyIndex pourrait dépasser la taille de la
            // liste bodies après suppression → IndexOutOfBoundsException.
            if (selectedBeamJoint != null && selectedBeamJoint !in physicsWorld.beamJoints) {
                selectedBeamJoint = null
            }
            if (selectedBodyIndex >= physicsWorld.bodies.size) {
                selectedBodyIndex = (physicsWorld.bodies.size - 1).coerceAtLeast(0)
            }
        }
    }

    // ---- Contrôle caméra ----
    private var lastMouseX = 0
    private var lastMouseY = 0
    private var isPanning = false
    private var rightClickStartX = 0
    private var rightClickStartY = 0
    private var isRightClickDragging = false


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
        renderer.render(editorUi.debugFlags)

        // Prévisualisation de la poutre en cours de tracé
        if (mouseHandler.isDrawingBeam) {
            renderer.renderBeamPreview(mouseHandler.beamStartPoint, mouseHandler.beamEndPoint)
        }

        // Prévisualisation de la grille en cours de tracé
        if (mouseHandler.isDrawingGrid) {
            renderer.renderBeamPreview(mouseHandler.gridStartPoint, mouseHandler.gridEndPoint)
        }

        // Prévisualisation du rectangle de suppression
        if (mouseHandler.isDeletingArea) {
            renderer.renderDeleteAreaPreview(mouseHandler.deleteStartPoint, mouseHandler.deleteEndPoint)
        }

        hud.render(
            physicsWorld = physicsWorld,
            state = simState,
            stepCount = stepCount,
            camera = camera,
            selectedBodyIndex = selectedBodyIndex,
            selectedBeamJoint = selectedBeamJoint,
            flags = editorUi.debugFlags
        )
        editorUi.act(delta)
        editorUi.draw()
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
                    checkBeamStress(FIXED_STEP)
                    telemetryLogger.tick(physicsWorld, stepCount, FIXED_STEP)
                    stepCount++
                    accumulator -= FIXED_STEP
                }
            }

            SimulationState.Paused -> {
                // Rien — la physique est gelée.
            }

            SimulationState.SteppingOnce -> {
                physicsWorld.step(FIXED_STEP)
                checkBeamStress(FIXED_STEP)
                telemetryLogger.tick(physicsWorld, stepCount, FIXED_STEP)
                stepCount++
                // Retour immédiat en pause après un seul pas.
                simState = SimulationState.Paused
            }
        }
    }

    // ----------------------------------------------------------------------------------
    // Système de contraintes des poutres (Stress System)
    // ----------------------------------------------------------------------------------

    /**
     * Passe post-step : évalue le couple réaction de chaque [BeamJoint] et applique
     * plasticité ou rupture.
     *
     * **Doit être appelée après [PhysicsWorld.step]**, jamais pendant.
     * Box2D interdit toute modification de la simulation (destroyJoint, createJoint)
     * depuis un callback interne au step.
     */
    private fun checkBeamStress(timeStep: Float) {
        val toDestroy = mutableListOf<io.github.some_example_name.sim.BeamJoint>()

        for (bj in physicsWorld.beamJoints) {
            if (bj.markedForDestruction) continue

            val torque = bj.joint.getReactionTorque(1f / timeStep)
            val absTorque = kotlin.math.abs(torque)

            when {
                // --- Rupture ---
                absTorque > bj.ultimateTorque -> {
                    bj.markedForDestruction = true
                    toDestroy.add(bj)
                }

                // --- Plasticité : recréer le joint avec un nouvel angle de référence ---
                absTorque > bj.yieldTorque -> {
                    val overshoot = absTorque - bj.yieldTorque
                    val deltaAngle = kotlin.math.sign(torque) * overshoot * bj.material.plasticRate

                    // Préserver les références AVANT destruction
                    val bodyA          = bj.joint.bodyA
                    val bodyB          = bj.joint.bodyB
                    val localAnchorA   = bj.joint.localAnchorA.cpy()
                    val localAnchorB   = bj.joint.localAnchorB.cpy()
                    val newRefAngle    = bj.joint.referenceAngle + deltaAngle

                    physicsWorld.world.destroyJoint(bj.joint)

                    // Recréation SANS initialize() pour imposer notre referenceAngle
                    val def = WeldJointDef().apply {
                        this.bodyA = bodyA
                        this.bodyB = bodyB
                        this.localAnchorA.set(localAnchorA)
                        this.localAnchorB.set(localAnchorB)
                        referenceAngle   = newRefAngle
                        frequencyHz      = bj.material.frequencyHz
                        dampingRatio     = bj.material.dampingRatio
                        collideConnected = false
                    }
                    bj.joint = physicsWorld.world.createJoint(def) as com.badlogic.gdx.physics.box2d.joints.WeldJoint
                    bj.plasticAngle += deltaAngle
                }
            }
        }

        // Suppression en lot des joints rompus (hors itérateur)
        toDestroy.forEach { bj ->
            // Désélectionner si le joint détruit était sélectionné
            if (selectedBeamJoint == bj) {
                selectedBeamJoint = null
            }
            physicsWorld.world.destroyJoint(bj.joint)
            physicsWorld.beamJoints.remove(bj)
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

    /** Bascule l'enregistrement télémétrie (start/stop). */
    fun toggleRecording() {
        if (telemetryLogger.isRecording) {
            telemetryLogger.stop()
        } else {
            telemetryLogger.start()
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

    /** Supprime tous les corps et joints du monde (hors groundBody). */
    fun clearScene() {
        selectedBeamJoint = null
        selectedBodyIndex = 0
        physicsWorld.clear()
        telemetryLogger.reset()
    }

    /** Change le mode d'outil et synchronise le MouseInteractionHandler. */
    fun setToolMode(mode: ToolMode) {
        currentTool = mode
        mouseHandler.toolMode = mode
    }

    /** Instancie une boîte dynamique 1×1 à la position donnée (ou au centre caméra par défaut). */
    fun spawnBox(position: Vector2 = Vector2(camera.position.x, camera.position.y)) {
        BodyFactory.createBox(
            physicsWorld, 1f, 1f,
            BodyConfig(position = position, density = 1f)
        )
    }

    // ----------------------------------------------------------------------------------
    // Création de poutre interactive
    // ----------------------------------------------------------------------------------

    /**
     * Détecte le premier corps (hors groundBody) présent au point [worldPos]
     * via un QueryAABB dans un petit rayon.
     */
    private fun findBodyAt(worldPos: Vector2): Body? {
        val radius = 0.15f
        var found: Body? = null
        physicsWorld.world.QueryAABB(
            { fixture ->
                if (fixture.body != physicsWorld.groundBody) {
                    if (fixture.testPoint(worldPos.x, worldPos.y)) {
                        found = fixture.body
                        return@QueryAABB false // stop
                    }
                }
                true // continue
            },
            worldPos.x - radius, worldPos.y - radius,
            worldPos.x + radius, worldPos.y + radius
        )
        return found
    }

    /**
     * Ouvre un [BeamPropertiesDialog] sur le Stage VisUI pour configurer
     * la poutre avant création. Détecte les murs aux extrémités via QueryAABB.
     */
    private fun showBeamPropertiesDialog(start: Vector2, end: Vector2) {
        val wallAtA = findBodyAt(start)
        val wallAtB = findBodyAt(end)

        BeamPropertiesDialog(start, end, wallAtA, wallAtB) { params ->
            createBeam(start, end, params)
        }.showOn(editorUi.stage)
    }

    /**
     * Crée une poutre dans le monde physique selon les [params] choisis par l'utilisateur.
     *
     * - [BeamAnchorMode.FREE]     : poutre dynamique segmentée (comportement par défaut).
     * - [BeamAnchorMode.STATIC]   : rectangle statique unique.
     * - [BeamAnchorMode.ANCHORED] : poutre dynamique segmentée + WeldJoint aux extrémités.
     */
    private fun createBeam(start: Vector2, end: Vector2, params: BeamCreationParams) {
        when (params.mode) {
            BeamAnchorMode.FREE -> {
                val bodies = BodyFactory.createSegmentedBeam(
                    physicsWorld, start, end, params.segments, params.thickness, params.material
                )
                JointFactory.weldBeamSegments(physicsWorld, bodies, params.material, params.thickness)
            }

            BeamAnchorMode.STATIC -> {
                val dir = Vector2(end).sub(start)
                val length = dir.len()
                val angle = dir.angleRad()
                val center = Vector2(start).add(end).scl(0.5f)
                BodyFactory.createBox(
                    physicsWorld, length, params.thickness,
                    BodyConfig(
                        position = center,
                        angle = angle,
                        isStatic = true,
                        friction = 0.5f
                    )
                )
            }

            BeamAnchorMode.ANCHORED -> {
                val bodies = BodyFactory.createSegmentedBeam(
                    physicsWorld, start, end, params.segments, params.thickness, params.material
                )
                JointFactory.weldBeamSegments(physicsWorld, bodies, params.material, params.thickness)

                // Ancrage extrémité A
                anchorEndpoint(params.anchorA, bodies.first(), start, params.wallBodyA)
                // Ancrage extrémité B
                anchorEndpoint(params.anchorB, bodies.last(), end, params.wallBodyB)
            }
        }
    }

    /**
     * Soude un segment de poutre à un corps d'ancrage selon le choix utilisateur.
     */
    private fun anchorEndpoint(anchor: EndpointAnchor, segment: Body, point: Vector2, wallBody: Body?) {
        when (anchor) {
            EndpointAnchor.NONE -> { /* libre, rien à faire */ }
            EndpointAnchor.GROUND -> {
                JointFactory.createWeld(physicsWorld, physicsWorld.groundBody, segment, point)
            }
            EndpointAnchor.WALL -> {
                val target = wallBody ?: return
                JointFactory.createWeld(physicsWorld, target, segment, point)
            }
        }
    }

    // ----------------------------------------------------------------------------------
    // Création de grille destructible (Réseau cristallin 2D)
    // ----------------------------------------------------------------------------------

    /**
     * Ouvre un [GridPropertiesDialog] sur le Stage VisUI pour configurer
     * la grille avant création (résolution, matériau).
     */
    private fun showGridPropertiesDialog(start: Vector2, end: Vector2) {
        GridPropertiesDialog(start, end) { params ->
            createGrid(start, end, params.cols, params.rows, params.material)
        }.showOn(editorUi.stage)
    }

    /**
     * Crée une grille destructible 2D entre [start] et [end].
     * La grille est une matrice de corps dynamiques soudés
     * avec des [BeamJoint] (Euler-Bernoulli).
     *
     * Le groupIndex négatif partagé empêche les collisions internes
     * entre tous les segments de la même grille.
     */
    private fun createGrid(
        start: Vector2,
        end: Vector2,
        cols: Int,
        rows: Int,
        material: MaterialProperties
    ) {
        val grid = BodyFactory.createSegmentedGrid(
            physicsWorld, start, end, cols, rows, material
        )

        // Calculer les dimensions des segments pour le calcul d'Euler-Bernoulli
        val totalWidth  = kotlin.math.abs(end.x - start.x)
        val totalHeight = kotlin.math.abs(end.y - start.y)
        val segWidth  = totalWidth  / cols
        val segHeight = totalHeight / rows

        JointFactory.weldGrid(physicsWorld, grid, material, segWidth, segHeight)
    }

    // ----------------------------------------------------------------------------------
    // Contrôle de la caméra (pan + zoom)
    // ----------------------------------------------------------------------------------

    /**
     * Pan  : maintenir le **clic droit** ou le **bouton central** et glisser.
     * Sélection joint : **clic droit simple** (sans drag).
     * Zoom : **molette** (géré via [scrollAdapter]).
     * Reset: **double-clic droit** recentre la caméra à l'origine.
     */
    private fun handleCameraInput() {
        val mx = Gdx.input.x
        val my = Gdx.input.y

        val rightPressed = Gdx.input.isButtonPressed(Input.Buttons.RIGHT)
        val middlePressed = Gdx.input.isButtonPressed(Input.Buttons.MIDDLE)
        val panning = rightPressed || middlePressed

        // Détection du début du clic droit
        if (rightPressed && !isPanning) {
            rightClickStartX = mx
            rightClickStartY = my
            isRightClickDragging = false
        }

        if (panning) {
            if (isPanning) {
                // Conversion du delta écran → delta monde
                val dx = (mx - lastMouseX).toFloat()
                val dy = (my - lastMouseY).toFloat()
                
                // Détection du drag (seuil de 5 pixels)
                if (rightPressed) {
                    val totalDx = kotlin.math.abs(mx - rightClickStartX)
                    val totalDy = kotlin.math.abs(my - rightClickStartY)
                    if (totalDx > 5 || totalDy > 5) {
                        isRightClickDragging = true
                    }
                }
                
                // Pan caméra (toujours pour bouton central, seulement si drag pour clic droit)
                if (middlePressed || isRightClickDragging) {
                    // Écran Y croît vers le bas, monde Y vers le haut → inverser dy
                    val worldPerPixelX = camera.zoom * camera.viewportWidth  / Gdx.graphics.width
                    val worldPerPixelY = camera.zoom * camera.viewportHeight / Gdx.graphics.height
                    camera.translate(-dx * worldPerPixelX, dy * worldPerPixelY)
                }
            }
            isPanning = true
        } else {
            // Relâchement du clic droit : sélection de joint si pas de drag
            if (isPanning && !isRightClickDragging && !middlePressed) {
                selectBeamJointAtMouse(mx, my)
            }
            isPanning = false
            isRightClickDragging = false
        }

        lastMouseX = mx
        lastMouseY = my
    }

    /**
     * Sélectionne le BeamJoint le plus proche de la position de la souris.
     * Utilise un rayon maximal de 0.5 mètre pour la sélection.
     */
    private fun selectBeamJointAtMouse(screenX: Int, screenY: Int) {
        // Conversion coordonnées écran → monde
        val worldPos3 = camera.unproject(com.badlogic.gdx.math.Vector3(screenX.toFloat(), screenY.toFloat(), 0f))
        val worldPos = Vector2(worldPos3.x, worldPos3.y)
        
        var closestJoint: io.github.some_example_name.sim.BeamJoint? = null
        var minDistSq = 0.5f * 0.5f  // Rayon maximal au carré (0.5m)
        
        for (bj in physicsWorld.beamJoints) {
            if (bj.markedForDestruction) continue
            
            val anchorA = bj.joint.anchorA
            val distSq = worldPos.dst2(anchorA)
            
            if (distSq < minDistSq) {
                minDistSq = distSq
                closestJoint = bj
            }
        }
        
        selectedBeamJoint = closestJoint
    }

    // ----------------------------------------------------------------------------------
    // Input clavier
    // ----------------------------------------------------------------------------------

    private fun handleInput() {
        if (Gdx.input.isKeyJustPressed(Input.Keys.ESCAPE)) Gdx.app.exit()
        if (Gdx.input.isKeyJustPressed(Input.Keys.SPACE)) togglePause()
        if (Gdx.input.isKeyJustPressed(Input.Keys.RIGHT)) stepOnce()

        // Raccourci clavier : touche B pour basculer le mode poutre
        if (Gdx.input.isKeyJustPressed(Input.Keys.B)) {
            setToolMode(if (currentTool == ToolMode.DRAW_BEAM) ToolMode.DRAG_BODY else ToolMode.DRAW_BEAM)
        }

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
        // Le Stage VisUI intercepte les clics sur les boutons en priorité.
        // mouseHandler en second : consomme les clics gauche sur les objets physiques.
        // scrollAdapter en dernier : gère la molette pour le zoom.
        // Le pan caméra (clic droit) reste géré par polling dans handleCameraInput().
        Gdx.input.inputProcessor = InputMultiplexer(editorUi.stage, mouseHandler, scrollAdapter)
    }

    override fun hide() {
        Gdx.input.inputProcessor = null
    }

    override fun resize(width: Int, height: Int) {
        viewport.update(width, height, true)
        editorUi.resize(width, height)
    }

    override fun dispose() {
        editorUi.dispose()
        renderer.disposeSafely()
        physicsWorld.disposeSafely()
        hud.disposeSafely()
        telemetryLogger.disposeSafely()
    }

    // ----------------------------------------------------------------------------------
    // Scène de démonstration
    // ----------------------------------------------------------------------------------

    private fun setupDemoScene() {
        // Plancher statique quasi-infini : 1000 m de large, 1 m de haut.
        BodyFactory.createBox(
            physicsWorld, 1000f, 1f,
            BodyConfig(position = Vector2(0f, -5.5f), isStatic = true, friction = 0.5f)
        )

        // Piliers statiques soutenant la poutre
        BodyFactory.createBox(
            physicsWorld, 0.3f, 3f,
            BodyConfig(position = Vector2(-5f, -3.5f), isStatic = true)
        )
        BodyFactory.createBox(
            physicsWorld, 0.3f, 3f,
            BodyConfig(position = Vector2(5f, -3.5f), isStatic = true)
        )

        // Poutre en acier (8 segments) posée sur les piliers
        val beamMaterial  = MaterialProperties.Steel
        val beamThickness = 0.2f
        val beamSegments  = BodyFactory.createSegmentedBeam(
            physicsWorld,
            start     = Vector2(-5f, -2f),
            end       = Vector2(5f, -2f),
            segments  = 8,
            thickness = beamThickness,
            material  = beamMaterial
        )
        JointFactory.weldBeamSegments(physicsWorld, beamSegments, beamMaterial, beamThickness)

        // Grosse masse lâchée sur la poutre pour tester plasticité / rupture
        BodyFactory.createBox(
            physicsWorld, 1.2f, 1.2f,
            BodyConfig(position = Vector2(0f, 2f), density = 50f)
        )

        // Objets légers supplémentaires
        BodyFactory.createCircle(
            physicsWorld, 0.5f,
            BodyConfig(position = Vector2(3f, 3f), restitution = 0.4f)
        )
    }
}
