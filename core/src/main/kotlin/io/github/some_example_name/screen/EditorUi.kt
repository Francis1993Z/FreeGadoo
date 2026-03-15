package io.github.some_example_name.screen

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.scenes.scene2d.Stage
import com.badlogic.gdx.utils.Align
import com.badlogic.gdx.utils.Disposable
import com.badlogic.gdx.utils.viewport.ScreenViewport
import com.kotcrab.vis.ui.VisUI
import com.kotcrab.vis.ui.widget.VisTable
import com.kotcrab.vis.ui.widget.VisTextButton
import io.github.some_example_name.sim.SimulationState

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
    private val toolModeProvider: () -> ToolMode = { ToolMode.DRAG_BODY }
) : Disposable {

    val stage: Stage

    private val playPauseButton: VisTextButton
    private val beamToolButton: VisTextButton
    private val spawnBoxButton: VisTextButton
    private val gridToolButton: VisTextButton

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
                add(btn).padRight(8f)
            }
        }

        // Placer la toolbar en haut de l'écran
        val root = VisTable()
        root.setFillParent(true)
        root.top()
        root.add(toolbar).expandX().fillX()
        stage.addActor(root)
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
