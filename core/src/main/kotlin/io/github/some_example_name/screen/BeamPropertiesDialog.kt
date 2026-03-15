package io.github.some_example_name.screen

import com.badlogic.gdx.math.Vector2
import com.badlogic.gdx.scenes.scene2d.Stage
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener
import com.badlogic.gdx.utils.Align
import com.kotcrab.vis.ui.widget.VisDialog
import com.kotcrab.vis.ui.widget.VisLabel
import com.kotcrab.vis.ui.widget.VisSelectBox
import com.kotcrab.vis.ui.widget.VisSlider
import com.kotcrab.vis.ui.widget.VisTable
import com.kotcrab.vis.ui.widget.VisTextButton
import io.github.some_example_name.sim.MaterialProperties

/**
 * Fenêtre modale VisUI pour configurer les propriétés d'une poutre
 * avant sa création dans le monde physique.
 *
 * Affichée après un tracé clic & glisse en mode [ToolMode.DRAW_BEAM].
 *
 * @param start Point de départ de la poutre (coordonnées monde).
 * @param end   Point d'arrivée de la poutre (coordonnées monde).
 * @param onConfirm Callback avec les paramètres choisis par l'utilisateur.
 */
class BeamPropertiesDialog(
    private val start: Vector2,
    private val end: Vector2,
    private val onConfirm: (material: MaterialProperties, thickness: Float, segments: Int) -> Unit
) : VisDialog("Propriétés de la Poutre") {

    /** Noms affichés dans le sélecteur de matériau. */
    private data class MaterialEntry(val name: String, val material: MaterialProperties) {
        override fun toString(): String = name
    }

    private val materialSelect: VisSelectBox<MaterialEntry>
    private val thicknessSlider: VisSlider
    private val thicknessLabel: VisLabel
    private val segmentsSlider: VisSlider
    private val segmentsLabel: VisLabel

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

        // ---- Matériau ----
        val matEntries = arrayOf(
            MaterialEntry("Acier (A36)", MaterialProperties.Steel),
            MaterialEntry("Aluminium (6061-T6)", MaterialProperties.Aluminum),
            MaterialEntry("Bois (Chêne)", MaterialProperties.Wood)
        )
        materialSelect = VisSelectBox<MaterialEntry>()
        materialSelect.setItems(*matEntries)
        materialSelect.selected = matEntries[0] // Acier par défaut

        val matRow = VisTable(true)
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

        val segRow = VisTable(true)
        segRow.add(VisLabel("Segments :")).left().padRight(8f)
        segRow.add(segmentsSlider).expandX().fillX().padRight(4f)
        segRow.add(segmentsLabel).width(30f)
        contentTable.add(segRow).expandX().fillX().padBottom(8f).row()

        // ---- Boutons ----
        val createBtn = VisTextButton("Créer")
        createBtn.addListener(object : com.badlogic.gdx.scenes.scene2d.utils.ClickListener() {
            override fun clicked(event: com.badlogic.gdx.scenes.scene2d.InputEvent?, x: Float, y: Float) {
                onConfirm(
                    materialSelect.selected.material,
                    thicknessSlider.value,
                    segmentsSlider.value.toInt()
                )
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

    /**
     * Affiche le dialog sur le [Stage] donné, centré à l'écran.
     */
    fun showOn(stage: Stage) {
        show(stage)
        // Recentrer après show() pour tenir compte de la taille réelle
        setPosition(
            (stage.width - width) / 2f,
            (stage.height - height) / 2f
        )
    }
}
