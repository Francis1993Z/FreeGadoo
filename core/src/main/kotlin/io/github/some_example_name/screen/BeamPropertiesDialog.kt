package io.github.some_example_name.screen

import com.badlogic.gdx.math.Vector2
import com.badlogic.gdx.physics.box2d.Body
import com.badlogic.gdx.scenes.scene2d.Stage
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener
import com.kotcrab.vis.ui.widget.VisDialog
import com.kotcrab.vis.ui.widget.VisLabel
import com.kotcrab.vis.ui.widget.VisSelectBox
import com.kotcrab.vis.ui.widget.VisSlider
import com.kotcrab.vis.ui.widget.VisTable
import com.kotcrab.vis.ui.widget.VisTextButton
import io.github.some_example_name.sim.MaterialProperties

/** Mode global de création de la poutre. */
enum class BeamAnchorMode(val label: String) {
    FREE("Libre"),
    STATIC("Statique (fixe)"),
    ANCHORED("Ancrée (vivante)");
    override fun toString(): String = label
}

/** Ancrage choisi pour une extrémité individuelle (A ou B). */
enum class EndpointAnchor(val label: String) {
    NONE("Libre"),
    GROUND("GroundBody (magique)"),
    WALL("Mur détecté");
    override fun toString(): String = label
}

/**
 * Résultat complet de la configuration utilisateur.
 */
data class BeamCreationParams(
    val mode: BeamAnchorMode,
    val material: MaterialProperties,
    val thickness: Float,
    val segments: Int,
    val anchorA: EndpointAnchor,
    val anchorB: EndpointAnchor,
    val wallBodyA: Body?,
    val wallBodyB: Body?
)

/**
 * Fenêtre modale VisUI pour configurer les propriétés d'une poutre
 * avant sa création dans le monde physique.
 *
 * @param start     Point de départ de la poutre (coordonnées monde).
 * @param end       Point d'arrivée de la poutre (coordonnées monde).
 * @param wallAtA   Corps détecté au point A par QueryAABB, ou `null` si vide.
 * @param wallAtB   Corps détecté au point B par QueryAABB, ou `null` si vide.
 * @param onConfirm Callback avec les paramètres complets choisis par l'utilisateur.
 */
class BeamPropertiesDialog(
    private val start: Vector2,
    private val end: Vector2,
    private val wallAtA: Body?,
    private val wallAtB: Body?,
    private val onConfirm: (BeamCreationParams) -> Unit
) : VisDialog("Propriétés de la Poutre") {

    private data class MaterialEntry(val name: String, val material: MaterialProperties) {
        override fun toString(): String = name
    }

    private val modeSelect: VisSelectBox<BeamAnchorMode>
    private val materialSelect: VisSelectBox<MaterialEntry>
    private val thicknessSlider: VisSlider
    private val thicknessLabel: VisLabel
    private val segmentsSlider: VisSlider
    private val segmentsLabel: VisLabel

    // Rangées dynamiques (masquées en mode STATIC)
    private val matRow: VisTable
    private val segRow: VisTable

    // Ancrage par extrémité (visibles en mode ANCHORED)
    private val anchorASelect: VisSelectBox<EndpointAnchor>
    private val anchorBSelect: VisSelectBox<EndpointAnchor>
    private val anchorARow: VisTable
    private val anchorBRow: VisTable

    init {
        isModal = true
        isMovable = true
        isResizable = false

        // ---- Infos de la poutre tracée ----
        val length = start.dst(end)
        val angleDeg = Vector2(end).sub(start).angleDeg()

        val infoTable = VisTable(true)
        infoTable.add(VisLabel("Longueur : ${"%.2f".format(length)} m")).left().row()
        infoTable.add(VisLabel("Angle : ${"%.1f".format(angleDeg)}°")).left().row()
        contentTable.add(infoTable).expandX().fillX().padBottom(8f).row()

        // ---- Mode d'ancrage ----
        modeSelect = VisSelectBox<BeamAnchorMode>()
        modeSelect.setItems(*BeamAnchorMode.values())
        modeSelect.selected = BeamAnchorMode.FREE

        val modeRow = VisTable(true)
        modeRow.add(VisLabel("Mode :")).left().padRight(8f)
        modeRow.add(modeSelect).expandX().fillX()
        contentTable.add(modeRow).expandX().fillX().padBottom(4f).row()

        // ---- Matériau ----
        val matEntries = arrayOf(
            MaterialEntry("Acier (A36)", MaterialProperties.Steel),
            MaterialEntry("Aluminium (6061-T6)", MaterialProperties.Aluminum),
            MaterialEntry("Bois (Chêne)", MaterialProperties.Wood)
        )
        materialSelect = VisSelectBox<MaterialEntry>()
        materialSelect.setItems(*matEntries)
        materialSelect.selected = matEntries[0]

        matRow = VisTable(true)
        matRow.add(VisLabel("Matériau :")).left().padRight(8f)
        matRow.add(materialSelect).expandX().fillX()
        contentTable.add(matRow).expandX().fillX().padBottom(4f).row()

        // ---- Épaisseur ----
        thicknessSlider = VisSlider(0.05f, 0.5f, 0.05f, false)
        thicknessSlider.value = 0.2f
        thicknessLabel = VisLabel("0.20 m")

        thicknessSlider.addListener(object : ChangeListener() {
            override fun changed(event: ChangeEvent?, actor: com.badlogic.gdx.scenes.scene2d.Actor?) {
                thicknessLabel.setText("${"%.2f".format(thicknessSlider.value)} m")
            }
        })

        val thickRow = VisTable(true)
        thickRow.add(VisLabel("Épaisseur :")).left().padRight(8f)
        thickRow.add(thicknessSlider).expandX().fillX().padRight(4f)
        thickRow.add(thicknessLabel).width(50f)
        contentTable.add(thickRow).expandX().fillX().padBottom(4f).row()

        // ---- Nombre de segments ----
        segmentsSlider = VisSlider(2f, 20f, 1f, false)
        segmentsSlider.value = 8f
        segmentsLabel = VisLabel("8")

        segmentsSlider.addListener(object : ChangeListener() {
            override fun changed(event: ChangeEvent?, actor: com.badlogic.gdx.scenes.scene2d.Actor?) {
                segmentsLabel.setText("${segmentsSlider.value.toInt()}")
            }
        })

        segRow = VisTable(true)
        segRow.add(VisLabel("Segments :")).left().padRight(8f)
        segRow.add(segmentsSlider).expandX().fillX().padRight(4f)
        segRow.add(segmentsLabel).width(30f)
        contentTable.add(segRow).expandX().fillX().padBottom(4f).row()

        // ---- Ancrage extrémité A ----
        val anchorAOptions = mutableListOf(EndpointAnchor.NONE, EndpointAnchor.GROUND)
        if (wallAtA != null) anchorAOptions.add(EndpointAnchor.WALL)
        anchorASelect = VisSelectBox<EndpointAnchor>()
        anchorASelect.setItems(*anchorAOptions.toTypedArray())
        anchorASelect.selected = EndpointAnchor.NONE

        val statusA = if (wallAtA != null) "Mur détecté" else "Vide"
        anchorARow = VisTable(true)
        anchorARow.add(VisLabel("Point A ($statusA) :")).left().padRight(8f)
        anchorARow.add(anchorASelect).expandX().fillX()
        contentTable.add(anchorARow).expandX().fillX().padBottom(4f).row()

        // ---- Ancrage extrémité B ----
        val anchorBOptions = mutableListOf(EndpointAnchor.NONE, EndpointAnchor.GROUND)
        if (wallAtB != null) anchorBOptions.add(EndpointAnchor.WALL)
        anchorBSelect = VisSelectBox<EndpointAnchor>()
        anchorBSelect.setItems(*anchorBOptions.toTypedArray())
        anchorBSelect.selected = EndpointAnchor.NONE

        val statusB = if (wallAtB != null) "Mur détecté" else "Vide"
        anchorBRow = VisTable(true)
        anchorBRow.add(VisLabel("Point B ($statusB) :")).left().padRight(8f)
        anchorBRow.add(anchorBSelect).expandX().fillX()
        contentTable.add(anchorBRow).expandX().fillX().padBottom(8f).row()

        // ---- Listener mode : masquer/afficher les champs selon le mode ----
        modeSelect.addListener(object : ChangeListener() {
            override fun changed(event: ChangeEvent?, actor: com.badlogic.gdx.scenes.scene2d.Actor?) {
                updateFieldVisibility()
                pack()
                centerWindow()
            }
        })
        updateFieldVisibility()

        // ---- Boutons ----
        val createBtn = VisTextButton("Créer")
        createBtn.addListener(object : com.badlogic.gdx.scenes.scene2d.utils.ClickListener() {
            override fun clicked(event: com.badlogic.gdx.scenes.scene2d.InputEvent?, x: Float, y: Float) {
                onConfirm(BeamCreationParams(
                    mode = modeSelect.selected,
                    material = materialSelect.selected.material,
                    thickness = thicknessSlider.value,
                    segments = segmentsSlider.value.toInt(),
                    anchorA = anchorASelect.selected,
                    anchorB = anchorBSelect.selected,
                    wallBodyA = wallAtA,
                    wallBodyB = wallAtB
                ))
                hide()
            }
        })

        val cancelBtn = VisTextButton("Annuler")
        cancelBtn.addListener(object : com.badlogic.gdx.scenes.scene2d.utils.ClickListener() {
            override fun clicked(event: com.badlogic.gdx.scenes.scene2d.InputEvent?, x: Float, y: Float) {
                hide()
            }
        })

        buttonsTable.add(createBtn).padRight(8f)
        buttonsTable.add(cancelBtn)

        pack()
        centerWindow()
    }

    /** Masque/affiche les champs selon le mode sélectionné. */
    private fun updateFieldVisibility() {
        val mode = modeSelect.selected
        val isDynamic = mode != BeamAnchorMode.STATIC
        val isAnchored = mode == BeamAnchorMode.ANCHORED

        matRow.isVisible = isDynamic
        segRow.isVisible = isDynamic
        anchorARow.isVisible = isAnchored
        anchorBRow.isVisible = isAnchored
    }

    /**
     * Affiche le dialog sur le [Stage] donné, centré à l'écran.
     */
    fun showOn(stage: Stage) {
        show(stage)
        setPosition(
            (stage.width - width) / 2f,
            (stage.height - height) / 2f
        )
    }
}
