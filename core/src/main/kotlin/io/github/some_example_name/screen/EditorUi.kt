package io.github.some_example_name.screen

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.scenes.scene2d.Stage
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener
import com.badlogic.gdx.utils.Align
import com.badlogic.gdx.utils.Disposable
import com.badlogic.gdx.utils.viewport.ScreenViewport
import com.kotcrab.vis.ui.VisUI
import com.kotcrab.vis.ui.widget.VisCheckBox
import com.kotcrab.vis.ui.widget.VisLabel
import com.kotcrab.vis.ui.widget.VisTable
import com.kotcrab.vis.ui.widget.VisTextButton
import io.github.some_example_name.render.DebugDrawFlags
import io.github.some_example_name.sim.SimulationState
import io.github.some_example_name.telemetry.TelemetryLogger

/**
 * Interface utilisateur de l'éditeur Bac à Sable.
 *
 * Possède un [Stage] Scene2D avec un thème VisUI sombre.
 * Le [Stage] doit être le premier [com.badlogic.gdx.InputProcessor] dans
 * l'[com.badlogic.gdx.InputMultiplexer] pour intercepter les clics sur les boutons
 * avant qu'ils n'atteignent le monde physique ou la caméra.
 *
 * @param onTogglePause Callback déclenché par le bouton Play/Pause.
 * @param onStepOnce    Callback déclenché par le bouton Step.
 * @param onClear       Callback déclenché par le bouton Clear.
 * @param onToolModeChanged Callback déclenché par les boutons de mode (Poutre, Spawn Box).
 */
class EditorUi(
    private val onTogglePause: () -> Unit,
    private val onStepOnce: () -> Unit,
    private val onClear: () -> Unit,
    private val stateProvider: () -> SimulationState,
    private val onToolModeChanged: (ToolMode) -> Unit = {},
    private val toolModeProvider: () -> ToolMode = { ToolMode.DRAG_BODY },
    private val onToggleRecording: () -> Unit = {},
    private val telemetryProvider: () -> TelemetryLogger? = { null }
) : Disposable {

    val stage: Stage

    /** Drapeaux de debug partagés avec les renderers. */
    val debugFlags = DebugDrawFlags()

    private val playPauseButton: VisTextButton
    private val beamToolButton: VisTextButton
    private val spawnBoxButton: VisTextButton
    private val gridToolButton: VisTextButton
    private val deleteToolButton: VisTextButton
    private val recordButton: VisTextButton
    private val debugPanelTable: VisTable
    private val debugToggleButton: VisTextButton

    init {
        if (!VisUI.isLoaded()) {
            VisUI.load(VisUI.SkinScale.X1)
        }

        stage = Stage(ScreenViewport())

        // ---- Toolbar (barre supérieure) ----
        val toolbar = VisTable(true).apply {
            setBackground("window-bg")

            playPauseButton = VisTextButton("⏸ Pause").also { btn ->
                btn.addListener(object : com.badlogic.gdx.scenes.scene2d.utils.ClickListener() {
                    override fun clicked(event: com.badlogic.gdx.scenes.scene2d.InputEvent?, x: Float, y: Float) {
                        onTogglePause()
                    }
                })
                add(btn).padLeft(8f).padRight(4f)
            }

            val stepBtn = VisTextButton("⏭ Step").also { btn ->
                btn.addListener(object : com.badlogic.gdx.scenes.scene2d.utils.ClickListener() {
                    override fun clicked(event: com.badlogic.gdx.scenes.scene2d.InputEvent?, x: Float, y: Float) {
                        onStepOnce()
                    }
                })
                add(btn).padRight(4f)
            }

            // Séparateur visuel
            add().width(16f)

            val clearBtn = VisTextButton("🗑 Clear").also { btn ->
                btn.addListener(object : com.badlogic.gdx.scenes.scene2d.utils.ClickListener() {
                    override fun clicked(event: com.badlogic.gdx.scenes.scene2d.InputEvent?, x: Float, y: Float) {
                        onClear()
                    }
                })
                add(btn).padRight(4f)
            }

            spawnBoxButton = VisTextButton("📦 Spawn Box").also { btn ->
                btn.addListener(object : com.badlogic.gdx.scenes.scene2d.utils.ClickListener() {
                    override fun clicked(event: com.badlogic.gdx.scenes.scene2d.InputEvent?, x: Float, y: Float) {
                        val newMode = if (toolModeProvider() == ToolMode.SPAWN_BOX)
                            ToolMode.DRAG_BODY else ToolMode.SPAWN_BOX
                        onToolModeChanged(newMode)
                    }
                })
                add(btn).padRight(4f)
            }

            // Séparateur visuel
            add().width(16f)

            beamToolButton = VisTextButton("📐 Dessiner Poutre").also { btn ->
                btn.addListener(object : com.badlogic.gdx.scenes.scene2d.utils.ClickListener() {
                    override fun clicked(event: com.badlogic.gdx.scenes.scene2d.InputEvent?, x: Float, y: Float) {
                        val newMode = if (toolModeProvider() == ToolMode.DRAW_BEAM)
                            ToolMode.DRAG_BODY else ToolMode.DRAW_BEAM
                        onToolModeChanged(newMode)
                    }
                })
                add(btn).padRight(4f)
            }

            gridToolButton = VisTextButton("🔲 Dessiner Grille").also { btn ->
                btn.addListener(object : com.badlogic.gdx.scenes.scene2d.utils.ClickListener() {
                    override fun clicked(event: com.badlogic.gdx.scenes.scene2d.InputEvent?, x: Float, y: Float) {
                        val newMode = if (toolModeProvider() == ToolMode.DRAW_GRID)
                            ToolMode.DRAG_BODY else ToolMode.DRAW_GRID
                        onToolModeChanged(newMode)
                    }
                })
                add(btn).padRight(4f)
            }

            // Séparateur visuel
            add().width(16f)

            deleteToolButton = VisTextButton("🗑 Supprimer Zone").also { btn ->
                btn.addListener(object : com.badlogic.gdx.scenes.scene2d.utils.ClickListener() {
                    override fun clicked(event: com.badlogic.gdx.scenes.scene2d.InputEvent?, x: Float, y: Float) {
                        val newMode = if (toolModeProvider() == ToolMode.DELETE_AREA)
                            ToolMode.DRAG_BODY else ToolMode.DELETE_AREA
                        onToolModeChanged(newMode)
                    }
                })
                add(btn).padRight(4f)
            }

            // Séparateur visuel
            add().width(16f)

            recordButton = VisTextButton("📊 Logger Données").also { btn ->
                btn.addListener(object : com.badlogic.gdx.scenes.scene2d.utils.ClickListener() {
                    override fun clicked(event: com.badlogic.gdx.scenes.scene2d.InputEvent?, x: Float, y: Float) {
                        onToggleRecording()
                    }
                })
                add(btn).padRight(8f)
            }
        }

        // ---- Panneau Debug (côté droit, dépliable) ----
        debugPanelTable = VisTable(true).apply {
            setBackground("window-bg")
            defaults().left().padLeft(6f).padRight(6f)

            add(VisLabel("── Box2D ──")).colspan(1).padTop(4f).row()
            addFlag("Bodies", debugFlags.drawBodies) { debugFlags.drawBodies = it }
            addFlag("Joints", debugFlags.drawJoints) { debugFlags.drawJoints = it }
            addFlag("AABBs", debugFlags.drawAABBs) { debugFlags.drawAABBs = it }
            addFlag("Inactifs", debugFlags.drawInactiveBodies) { debugFlags.drawInactiveBodies = it }
            addFlag("Vélocités (B2D)", debugFlags.drawVelocities) { debugFlags.drawVelocities = it }
            addFlag("Contacts", debugFlags.drawContacts) { debugFlags.drawContacts = it }

            add(VisLabel("── Vecteurs ──")).colspan(1).padTop(8f).row()
            addFlag("Flèches Vitesse", debugFlags.showVelocityVectors) { debugFlags.showVelocityVectors = it }
            addFlag("Flèches Gravité", debugFlags.showGravityVectors) { debugFlags.showGravityVectors = it }

            add(VisLabel("── Overlay ──")).colspan(1).padTop(8f).row()
            addFlag("Texte HUD", debugFlags.showOverlay) { debugFlags.showOverlay = it }
            addFlag("Analyse RDM", debugFlags.showBeamJointAnalysis) { debugFlags.showBeamJointAnalysis = it }
        }
        debugPanelTable.isVisible = false

        debugToggleButton = VisTextButton("🔧 Debug").also { btn ->
            btn.addListener(object : com.badlogic.gdx.scenes.scene2d.utils.ClickListener() {
                override fun clicked(event: com.badlogic.gdx.scenes.scene2d.InputEvent?, x: Float, y: Float) {
                    debugPanelTable.isVisible = !debugPanelTable.isVisible
                }
            })
        }

        // Ajouter le bouton debug à la toolbar
        toolbar.add().width(16f)
        toolbar.add(debugToggleButton).padRight(8f)

        // Placer la toolbar en haut et le panneau debug à droite
        val root = VisTable()
        root.setFillParent(true)
        root.top()
        root.add(toolbar).expandX().fillX().colspan(2).row()

        // Ligne du contenu : espace vide à gauche, panneau debug à droite
        root.add().expand().fill()  // espace central
        root.add(debugPanelTable).top().right().padTop(4f).padRight(4f)

        stage.addActor(root)
    }

    /**
     * Helper pour ajouter une checkbox au panneau debug.
     */
    private fun VisTable.addFlag(label: String, initial: Boolean, onChanged: (Boolean) -> Unit) {
        val cb = VisCheckBox(label)
        cb.isChecked = initial
        cb.addListener(object : ChangeListener() {
            override fun changed(event: ChangeEvent?, actor: com.badlogic.gdx.scenes.scene2d.Actor?) {
                onChanged(cb.isChecked)
            }
        })
        add(cb).row()
    }

    /**
     * Met à jour le libellé du bouton Play/Pause selon l'état courant.
     */
    fun updateState() {
        val label = when (stateProvider()) {
            SimulationState.Running      -> "⏸ Pause"
            SimulationState.Paused       -> "▶ Play"
            SimulationState.SteppingOnce -> "⏸ Pause"
        }
        playPauseButton.setText(label)

        val beamLabel = if (toolModeProvider() == ToolMode.DRAW_BEAM)
            "✏ [Poutre ON]" else "📐 Dessiner Poutre"
        beamToolButton.setText(beamLabel)

        val boxLabel = if (toolModeProvider() == ToolMode.SPAWN_BOX)
            "✏ [Box ON]" else "📦 Spawn Box"
        spawnBoxButton.setText(boxLabel)

        val gridLabel = if (toolModeProvider() == ToolMode.DRAW_GRID)
            "✏ [Grille ON]" else "🔲 Dessiner Grille"
        gridToolButton.setText(gridLabel)

        val deleteLabel = if (toolModeProvider() == ToolMode.DELETE_AREA)
            "✏ [Suppr ON]" else "🗑 Supprimer Zone"
        deleteToolButton.setText(deleteLabel)

        val tl = telemetryProvider()
        val recLabel = if (tl?.isRecording == true) "⏺ [LOGGING]" else "📊 Logger Données"
        recordButton.setText(recLabel)
    }

    fun act(delta: Float) {
        updateState()
        stage.act(delta)
    }

    fun draw() {
        stage.draw()
    }

    fun resize(width: Int, height: Int) {
        stage.viewport.update(width, height, true)
    }

    override fun dispose() {
        stage.dispose()
        if (VisUI.isLoaded()) {
            VisUI.dispose()
        }
    }
}
